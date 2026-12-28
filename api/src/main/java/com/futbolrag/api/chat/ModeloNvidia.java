package com.futbolrag.api.chat;

import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.TimeoutException;

import com.futbolrag.api.Ajustes;
import com.openai.errors.OpenAIServiceException;

import okhttp3.Call;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** La única clase que conoce Spring AI. Sirve para cualquier API compatible con la de OpenAI. */
@Component
class ModeloNvidia implements Modelo {

	/** La conexión de una llamada a {@code elegir}, para poder cerrarla si se cancela. */
	private static final class Conexion {

		private Call llamada;

		volatile boolean cancelada;

		synchronized void usar(Call nueva) {
			llamada = nueva;
			if (cancelada) {
				nueva.cancel();
			}
		}

		synchronized void cancelar() {
			cancelada = true;
			if (llamada != null) {
				llamada.cancel();
			}
		}

	}

	/** La llamada de este hilo. */
	private static final ThreadLocal<Conexion> EN_CURSO = new ThreadLocal<>();

	private final String url;

	private final String clave;

	private final String modelo;

	private OpenAiChatModel cliente;

	@Autowired
	ModeloNvidia(Ajustes ajustes) {
		this(ajustes.chat().url(), ajustes.chat().conClave() ? ajustes.chat().apiKey().strip() : null,
				ajustes.chat().modelo());
	}

	ModeloNvidia(String url, String clave, String modelo) {
		this.url = url;
		this.clave = clave;
		this.modelo = modelo;
	}

	@Override
	public Mono<List<Pedida>> elegir(Entrada entrada, List<Herramienta> herramientas) {
		return Mono.defer(() -> {
			Conexion conexion = new Conexion();
			return Mono.fromCallable(() -> {
				EN_CURSO.set(conexion);
				try {
					return pedidas(cliente().call(prompt(entrada, herramientas)));
				}
				catch (RuntimeException ex) {
					if (conexion.cancelada) {
						return null; // ya no la espera nadie
					}
					throw ex;
				}
				finally {
					EN_CURSO.remove();
				}
			}).subscribeOn(Schedulers.boundedElastic()).doOnCancel(conexion::cancelar);
		}).onErrorMap(ModeloNvidia::fallo);
	}

	@Override
	public Flux<String> redactar(Entrada entrada) {
		return Flux.defer(() -> cliente().stream(prompt(entrada, List.of())))
			.concatMap(respuesta -> {
				var resultado = respuesta.getResult();
				if (resultado == null) {
					return Flux.<String>empty();
				}
				String texto = resultado.getOutput().getText();
				Flux<String> trozo = texto == null || texto.isEmpty() ? Flux.empty() : Flux.just(texto);
				return "length".equalsIgnoreCase(resultado.getMetadata().getFinishReason())
						? trozo.concatWith(Flux.error(new RespuestaCortada())) : trozo;
			})
			.onErrorMap(ModeloNvidia::fallo);
	}

	/** Se crea la primera vez que hace falta: sin clave la API arranca igual. */
	private synchronized OpenAiChatModel cliente() {
		if (clave == null) {
			// Nunca null: la librería buscaría OPENAI_API_KEY en el entorno.
			throw new FalloModelo(FalloModelo.SIN_CLAVE, "sin clave");
		}
		if (cliente == null) {
			cliente = OpenAiChatModel.builder()
				.options(OpenAiChatOptions.builder()
					.baseUrl(url) // acaba en /v1: detrás se añade /chat/completions
					.apiKey(clave)
					.model(modelo)
					.maxRetries(0) // del reintento se encarga Chat, con la reserva
					.build())
				// La llamada que no llega a trozos solo se puede cortar desde aquí.
				.httpClientBuilderCustomizer(http -> http.interceptor(cadena -> {
					Conexion conexion = EN_CURSO.get();
					if (conexion != null) {
						conexion.usar(cadena.call());
					}
					return cadena.proceed(cadena.request());
				}))
				.build();
		}
		return cliente;
	}

	private static Prompt prompt(Entrada entrada, List<Herramienta> herramientas) {
		var opciones = OpenAiChatOptions.builder()
			.model(entrada.modelo())
			.temperature(entrada.temperatura())
			.maxTokens(300)
			.timeout(entrada.espera())
			.extraBody(entrada.extra());
		if (!herramientas.isEmpty()) {
			opciones.toolCallbacks(herramientas.stream().map(ModeloNvidia::declaracion).toList());
		}
		return new Prompt(List.of(new SystemMessage(entrada.sistema()), new UserMessage(entrada.usuario())),
				opciones.build());
	}

	/** Solo se declara: la consulta la hacemos nosotros. */
	private static ToolCallback declaracion(Herramienta herramienta) {
		ToolDefinition definicion = ToolDefinition.builder()
			.name(herramienta.nombre())
			.description(herramienta.descripcion())
			.inputSchema(herramienta.parametros())
			.build();
		return new ToolCallback() {

			@Override
			public ToolDefinition getToolDefinition() {
				return definicion;
			}

			@Override
			public String call(String entrada) {
				throw new UnsupportedOperationException("Las consultas no las ejecuta Spring AI");
			}

		};
	}

	private static List<Pedida> pedidas(ChatResponse respuesta) {
		if (respuesta.getResults().isEmpty()) {
			throw new FalloModelo(FalloModelo.NO_DISPONIBLE, "respuesta sin contenido");
		}
		return respuesta.getResults()
			.stream()
			.flatMap(r -> r.getOutput().getToolCalls().stream())
			.map(t -> new Pedida(t.name(), t.arguments()))
			.toList();
	}

	/** El código HTTP viene en {@link OpenAIServiceException}; lo demás se mira en las causas. */
	private static Throwable fallo(Throwable error) {
		if (error instanceof FalloModelo) {
			return error;
		}
		for (Throwable causa = error; causa != null; causa = causa.getCause()) {
			if (causa instanceof FalloModelo) {
				return causa;
			}
			if (causa instanceof OpenAIServiceException http) {
				String codigo = switch (http.statusCode()) {
					case 401 -> FalloModelo.CLAVE_RECHAZADA;
					case 429 -> FalloModelo.CUOTA;
					default -> FalloModelo.NO_DISPONIBLE;
				};
				return new FalloModelo(codigo, "HTTP " + http.statusCode());
			}
			if (causa instanceof InterruptedIOException || causa instanceof TimeoutException) {
				return new FalloModelo(FalloModelo.TIEMPO, "tiempo agotado");
			}
		}
		// Sin el mensaje: podría repetir lo enviado.
		return new FalloModelo(FalloModelo.NO_DISPONIBLE, error.getClass().getSimpleName());
	}

}
