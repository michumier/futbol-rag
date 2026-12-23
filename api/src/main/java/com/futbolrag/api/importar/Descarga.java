package com.futbolrag.api.importar;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

/** Pide un texto a una fuente. Cualquier cosa que no sea un 200 completo es un error. */
@Component
class Descarga {

	/** Honesto y sin datos personales: si una fuente nos rechaza, se registra y no se esquiva. */
	static final String AGENTE = "futbol-rag/0.1 (uso personal)";

	private static final Duration TOTAL = Duration.ofSeconds(30);

	private final HttpClient cliente = HttpClient.newBuilder()
		.followRedirects(HttpClient.Redirect.NORMAL)
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	String texto(String url) throws IOException, InterruptedException {
		HttpRequest peticion = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", AGENTE).build();
		CompletableFuture<HttpResponse<String>> envio = cliente.sendAsync(peticion,
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		HttpResponse<String> respuesta;
		try {
			// El límite cubre también la descarga del cuerpo, no solo la espera de las cabeceras.
			respuesta = envio.get(TOTAL.toSeconds(), TimeUnit.SECONDS);
		}
		catch (TimeoutException ex) {
			envio.cancel(true);
			throw new IOException("Tiempo agotado al pedir " + url, ex);
		}
		catch (ExecutionException ex) {
			throw new IOException("No se pudo descargar " + url + ": " + ex.getCause(), ex);
		}
		if (respuesta.statusCode() != 200) {
			throw new IOException("HTTP " + respuesta.statusCode() + " al pedir " + url);
		}
		return respuesta.body();
	}

}
