package com.futbolrag.api.importar;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.futbolrag.api.Ajustes;

import org.springframework.stereotype.Component;

/**
 * GET a Highlightly con la clave. No sigue redirecciones, para no mandarla a otro sitio, y la clave
 * no aparece en ningún mensaje.
 */
@Component
class ClienteHighlightly {

	private static final Duration TOTAL = Duration.ofSeconds(30);

	/** {@code quedan} son las consultas del día, si la respuesta lo dice. */
	record Respuesta(int estado, String cuerpo, OptionalInt quedan) {
	}

	private final Ajustes ajustes;

	private final HttpClient cliente = HttpClient.newBuilder()
		.followRedirects(HttpClient.Redirect.NEVER)
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	ClienteHighlightly(Ajustes ajustes) {
		this.ajustes = ajustes;
	}

	Respuesta pedir(String ruta) throws IOException, InterruptedException {
		HttpRequest.Builder peticion = HttpRequest.newBuilder(URI.create(ajustes.highlightly().url() + ruta))
			.header("User-Agent", Descarga.AGENTE);
		try {
			peticion.header("x-rapidapi-key", ajustes.highlightly().apiKey().strip());
		}
		catch (IllegalArgumentException ex) {
			// Sin la causa: su mensaje repite el valor.
			throw new IOException("HIGHLIGHTLY_API_KEY tiene caracteres que no valen en una cabecera");
		}
		CompletableFuture<HttpResponse<String>> envio = cliente.sendAsync(peticion.build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		try {
			HttpResponse<String> respuesta = envio.get(TOTAL.toSeconds(), TimeUnit.SECONDS);
			return new Respuesta(respuesta.statusCode(), respuesta.body(),
					quedan(respuesta.headers().firstValue("x-ratelimit-requests-remaining").orElse("")));
		}
		catch (TimeoutException ex) {
			envio.cancel(true);
			throw new IOException("Tiempo agotado al pedir " + ruta, ex);
		}
		catch (ExecutionException ex) {
			throw new IOException("No se pudo pedir " + ruta + ": " + ex.getCause(), ex);
		}
	}

	private static OptionalInt quedan(String cabecera) {
		return cabecera.matches("\\d{1,9}") ? OptionalInt.of(Integer.parseInt(cabecera)) : OptionalInt.empty();
	}

}
