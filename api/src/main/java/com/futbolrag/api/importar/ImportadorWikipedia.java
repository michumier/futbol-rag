package com.futbolrag.api.importar;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.AjustesTextos;
import com.futbolrag.api.Articulo;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Resultado;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Los textos para el chat. Cada artículo bueno se guarda; ante el primero malo se para la pasada. */
@Component
class ImportadorWikipedia {

	private static final Logger log = LoggerFactory.getLogger(ImportadorWikipedia.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Menos es una página vaciada o que solo desambigua. */
	private static final int CARACTERES_MINIMO = 2000;

	private final Ajustes ajustes;

	private final AjustesTextos textos;

	private final Descarga descarga;

	private final JdbcClient jdbc;

	private final Importaciones importaciones;

	private final Clock reloj;

	ImportadorWikipedia(Ajustes ajustes, AjustesTextos textos, Descarga descarga, JdbcClient jdbc,
			Importaciones importaciones, Clock reloj) {
		this.ajustes = ajustes;
		this.textos = textos;
		this.descarga = descarga;
		this.jdbc = jdbc;
		this.importaciones = importaciones;
		this.reloj = reloj;
	}

	void importar() throws InterruptedException {
		Instant empezada = reloj.instant();
		Resultado resultado = Resultado.OK;
		String motivo = null;
		int leidos = 0;
		try {
			for (Articulo articulo : Articulo.values()) {
				guardar(articulo);
				leidos++;
			}
			log.info("Wikipedia: {} artículos leídos", leidos);
		}
		catch (FicheroRechazado ex) {
			log.warn("Wikipedia: se para la pasada. {}", ex.getMessage());
			resultado = Resultado.RECHAZADA;
			motivo = ex.getMessage();
		}
		catch (IOException | RuntimeException ex) {
			log.error("Wikipedia: se para la pasada", ex);
			resultado = Resultado.ERROR;
			motivo = ex.toString();
		}
		importaciones.registrar(Importaciones.WIKIPEDIA, ajustes.temporada(), null, empezada, reloj.instant(),
				resultado, motivo, leidos, 0, leidos);
	}

	private void guardar(Articulo articulo) throws IOException, InterruptedException {
		JsonNode pagina;
		try {
			pagina = JSON.readTree(descarga.texto(textos.wikipediaUrl()
					+ "/w/api.php?action=query&prop=extracts%7Cinfo&explaintext=1&format=json&formatversion=2&titles="
					+ URLEncoder.encode(articulo.titulo(), StandardCharsets.UTF_8)))
				.path("query")
				.path("pages")
				.path(0);
		}
		catch (JacksonException ex) {
			throw new IOException("La respuesta de «" + articulo.titulo() + "» no es JSON", ex);
		}
		String texto = pagina.path("extract").asString("");
		long revision = pagina.path("lastrevid").asLong(0);
		if (!articulo.titulo().equals(pagina.path("title").asString("")) || revision <= 0
				|| texto.length() < CARACTERES_MINIMO) {
			throw new FicheroRechazado("«" + articulo.titulo() + "» no llega entero o ha cambiado de nombre");
		}
		jdbc.sql("""
				INSERT INTO articulo (id, titulo, revision, texto, descargado)
				VALUES (:id, :titulo, :revision, :texto, :descargado)
				ON CONFLICT (id) DO UPDATE SET titulo = excluded.titulo, revision = excluded.revision,
				    texto = excluded.texto, descargado = excluded.descargado
				""")
			.param("id", articulo.name())
			.param("titulo", articulo.titulo())
			.param("revision", revision)
			// Espacios de ancho cero que deja Wikipedia donde había una nota.
			.param("texto", texto.replaceAll("[\\u200B\\u200C\\u200D\\uFEFF\\u0000]", ""))
			.param("descargado", reloj.instant().atOffset(ZoneOffset.UTC))
			.update();
	}

}
