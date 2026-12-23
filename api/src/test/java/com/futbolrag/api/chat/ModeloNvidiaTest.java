package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.futbolrag.api.Ajustes;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** La librería contra un servidor local que imita a NVIDIA: aquí se ve qué sale y cómo falla. */
class ModeloNvidiaTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final List<Modelo.Herramienta> HERRAMIENTAS = List.of(new Modelo.Herramienta("clasificacion",
			"La tabla", "{\"type\":\"object\",\"properties\":{\"liga\":{\"type\":\"string\"}}}"));

	private final List<String> rutas = new CopyOnWriteArrayList<>();

	private final List<String> claves = new CopyOnWriteArrayList<>();

	private final List<JsonNode> cuerpos = new CopyOnWriteArrayList<>();

	private HttpServer servidor;

	private HttpHandler responder;

	@BeforeEach
	void arrancar() throws IOException {
		servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
		servidor.createContext("/", intercambio -> {
			rutas.add(intercambio.getRequestURI().getPath());
			claves.add(intercambio.getRequestHeaders().getFirst("Authorization"));
			cuerpos.add(JSON.readTree(intercambio.getRequestBody().readAllBytes()));
			responder.handle(intercambio);
		});
		servidor.start();
	}

	@AfterEach
	void parar() {
		servidor.stop(0);
	}

	private ModeloNvidia modelo(String clave) {
		var chat = new Ajustes.Chat(clave, "http://127.0.0.1:" + servidor.getAddress().getPort() + "/v1", "uno", "dos",
				"", "", Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(5), Duration.ofSeconds(1), List.of());
		return new ModeloNvidia(new Ajustes("2026-27", List.of(), null, null, null, null, null, chat));
	}

	private static Modelo.Entrada entrada(Duration espera) {
		return new Modelo.Entrada("otro/modelo", Chat.extra(""), "instrucciones", "pregunta", espera, 0.0);
	}

	private static Modelo.Entrada entrada() {
		return entrada(Duration.ofSeconds(5));
	}

	private void json(int estado, String cuerpo) {
		responder = intercambio -> {
			byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
			intercambio.getResponseHeaders().add("Content-Type", "application/json");
			intercambio.sendResponseHeaders(estado, bytes.length);
			intercambio.getResponseBody().write(bytes);
			intercambio.close();
		};
	}

	private static String respuesta(String mensaje) {
		return "{\"id\":\"1\",\"object\":\"chat.completion\",\"created\":0,\"model\":\"m\",\"choices\":[{\"index\":0,"
				+ "\"finish_reason\":\"tool_calls\",\"message\":" + mensaje + "}]}";
	}

	private static void trozo(OutputStream salida, String delta) throws IOException {
		salida.write(("data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":0,\"model\":\"m\","
				+ "\"choices\":[{\"index\":0,\"delta\":" + delta + "}]}\n\n")
			.getBytes(StandardCharsets.UTF_8));
		salida.flush();
	}

	private static void empezarFlujo(HttpExchange intercambio) throws IOException {
		intercambio.getResponseHeaders().add("Content-Type", "text/event-stream");
		intercambio.sendResponseHeaders(200, 0);
	}

	@Test
	void pideHerramientasYNoLasEjecuta() {
		json(200, respuesta("{\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"a\",\"type\":"
				+ "\"function\",\"function\":{\"name\":\"clasificacion\",\"arguments\":\"{\\\"liga\\\":\\\"segunda\\\"}\"}}]}"));

		var pedidas = modelo(" falsa ").elegir(entrada(), HERRAMIENTAS).block();

		assertThat(pedidas).containsExactly(new Modelo.Pedida("clasificacion", "{\"liga\":\"segunda\"}"));
		// La dirección acaba en /v1: la librería añade el resto.
		assertThat(rutas).containsExactly("/v1/chat/completions");
		assertThat(claves).containsExactly("Bearer falsa");
		JsonNode cuerpo = cuerpos.get(0);
		assertThat(cuerpo.path("model").stringValue()).isEqualTo("otro/modelo");
		assertThat(cuerpo.path("temperature").asDouble()).isZero();
		assertThat(cuerpo.path("max_tokens").asInt()).isEqualTo(300);
		assertThat(cuerpo.path("chat_template_kwargs").path("enable_thinking").asBoolean(true)).isFalse();
		assertThat(cuerpo.path("tools").get(0).path("function").path("name").stringValue()).isEqualTo("clasificacion");
		assertThat(cuerpo.path("messages").get(0).path("content").stringValue()).isEqualTo("instrucciones");
		assertThat(cuerpo.path("messages").get(1).path("content").stringValue()).isEqualTo("pregunta");
		assertThat(cuerpo.has("stream")).isFalse();
	}

	@Test
	void sinHerramientaNoDevuelveNada() {
		json(200, respuesta("{\"role\":\"assistant\",\"content\":\"texto que no se usa\"}"));

		assertThat(modelo("falsa").elegir(entrada(), HERRAMIENTAS).block()).isEmpty();
	}

	@Test
	void redactaPocoAPocoYSinElRazonamiento() {
		responder = intercambio -> {
			empezarFlujo(intercambio);
			var salida = intercambio.getResponseBody();
			trozo(salida, "{\"role\":\"assistant\",\"reasoning_content\":\"pienso 99\"}");
			trozo(salida, "{\"content\":\"Hola \"}");
			trozo(salida, "{\"content\":\"mundo.\"}");
			salida.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
			intercambio.close();
		};

		var trozos = modelo("falsa").redactar(entrada()).collectList().block();

		assertThat(trozos).containsExactly("Hola ", "mundo.");
		assertThat(cuerpos.get(0).path("stream").asBoolean()).isTrue();
		assertThat(cuerpos.get(0).has("tools")).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "401,clave-rechazada", "429,cuota", "403,modelo-no-disponible", "404,modelo-no-disponible",
			"410,modelo-no-disponible", "500,modelo-no-disponible", "503,modelo-no-disponible" })
	void cadaCodigoHttpTieneSuMotivoYNoSeReintenta(int estado, String codigo) {
		json(estado, "{\"error\":{\"message\":\"no\"}}");

		assertThatThrownBy(() -> modelo("falsa").elegir(entrada(), HERRAMIENTAS).block())
			.isInstanceOfSatisfying(FalloModelo.class, f -> assertThat(f.codigo()).isEqualTo(codigo));
		assertThat(rutas).hasSize(1);
		assertThatThrownBy(() -> modelo("falsa").redactar(entrada()).blockLast())
			.isInstanceOfSatisfying(FalloModelo.class, f -> assertThat(f.codigo()).isEqualTo(codigo));
		assertThat(rutas).hasSize(2);
	}

	@Test
	void unaRespuestaIlegibleNoSeDaPorBuena() {
		json(200, "<html>no</html>");

		assertThatThrownBy(() -> modelo("falsa").elegir(entrada(), HERRAMIENTAS).block())
			.isInstanceOfSatisfying(FalloModelo.class, f -> assertThat(f.codigo()).isEqualTo("modelo-no-disponible"));
	}

	@Test
	void siTardaDemasiadoEsPorTiempo() {
		responder = intercambio -> {
			try {
				Thread.sleep(3000);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			intercambio.close();
		};

		assertThatThrownBy(() -> modelo("falsa").elegir(entrada(Duration.ofMillis(300)), HERRAMIENTAS).block())
			.isInstanceOfSatisfying(FalloModelo.class, f -> assertThat(f.codigo()).isEqualTo("tiempo"));
		assertThat(rutas).hasSize(1);
	}

	@Test
	void alCancelarSeCierraLaConexion() throws InterruptedException {
		AtomicBoolean cerrada = new AtomicBoolean();
		responder = intercambio -> {
			empezarFlujo(intercambio);
			try {
				for (int i = 0; i < 300; i++) {
					trozo(intercambio.getResponseBody(), "{\"content\":\"a\"}");
					Thread.sleep(10);
				}
			}
			catch (IOException ex) {
				cerrada.set(true);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		};

		assertThat(modelo("falsa").redactar(entrada()).take(2).collectList().block()).hasSize(2);

		for (int i = 0; i < 200 && !cerrada.get(); i++) {
			Thread.sleep(10);
		}
		assertThat(cerrada).isTrue();
	}

	@Test
	void sinClaveNoSeLlama() {
		json(200, "{}");

		assertThatThrownBy(() -> modelo("   ").elegir(entrada(), HERRAMIENTAS).block())
			.isInstanceOfSatisfying(FalloModelo.class, f -> assertThat(f.codigo()).isEqualTo("sin-clave"));
		assertThat(rutas).isEmpty();
	}

	@Test
	void losExtrasSeConfiguran() {
		assertThat(Chat.extra(null)).containsKey("chat_template_kwargs");
		assertThat(Chat.extra("{}")).isEmpty();
		assertThat(Chat.extra("{\"reasoning_effort\":\"low\"}")).isEqualTo(Map.of("reasoning_effort", "low"));
	}


	/** Con un socket a pelo: así se ve cuándo cierra el otro lado mientras espera la respuesta. */
	@Test
	void alCancelarUnaEleccionSeCierraLaConexion() throws Exception {
		try (ServerSocket escucha = new ServerSocket(0)) {
			CountDownLatch recibida = new CountDownLatch(1);
			CountDownLatch cerrada = new CountDownLatch(1);
			Thread.ofVirtual().start(() -> {
				try (Socket cliente = escucha.accept()) {
					var entrada = cliente.getInputStream();
					byte[] trozo = new byte[4096];
					entrada.read(trozo);
					recibida.countDown();
					try {
						while (entrada.read(trozo) >= 0) {
							// el resto de la petición
						}
					}
					catch (IOException ex) {
						// cerrada de golpe
					}
					cerrada.countDown();
				}
				catch (IOException ex) {
					throw new UncheckedIOException(ex);
				}
			});
			var chat = new Ajustes.Chat("falsa", "http://127.0.0.1:" + escucha.getLocalPort() + "/v1", "uno", "dos", "",
					"", Duration.ofSeconds(20), Duration.ofSeconds(20), Duration.ofSeconds(20), Duration.ofSeconds(1),
					List.of());
			var modelo = new ModeloNvidia(new Ajustes("2026-27", List.of(), null, null, null, null, null, chat));

			var peticion = modelo.elegir(entrada(Duration.ofSeconds(20)), HERRAMIENTAS).subscribe();
			assertThat(recibida.await(5, TimeUnit.SECONDS)).isTrue();
			peticion.dispose();

			assertThat(cerrada.await(3, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	void alLlegarAlTopeDeTokensAvisa() {
		responder = intercambio -> {
			empezarFlujo(intercambio);
			var salida = intercambio.getResponseBody();
			trozo(salida, "{\"role\":\"assistant\",\"content\":\"Va bien. Y ad\"}");
			salida.write(("data: {\"id\":\"1\",\"object\":\"chat.completion.chunk\",\"created\":0,\"model\":\"m\","
					+ "\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"length\"}]}\n\ndata: [DONE]\n\n")
				.getBytes(StandardCharsets.UTF_8));
			intercambio.close();
		};
		List<String> trozos = new CopyOnWriteArrayList<>();

		assertThatThrownBy(() -> modelo("falsa").redactar(entrada()).doOnNext(trozos::add).blockLast())
			.isInstanceOf(RespuestaCortada.class);
		assertThat(trozos).containsExactly("Va bien. Y ad");
	}

}
