package com.futbolrag.api;

import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * El diario de intentos: una fila por intento, bueno o malo. {@code liga} es null en TheSportsDB, en
 * las fichas de Highlightly y en Wikipedia.
 */
@Repository
public class Importaciones {

	public static final String FOOTBALL_DATA = "football-data";

	public static final String THESPORTSDB = "thesportsdb";

	public static final String HIGHLIGHTLY = "highlightly";

	public static final String WIKIPEDIA = "wikipedia";

	public enum Resultado {

		OK, RECHAZADA, ERROR

	}

	public record Intento(Resultado resultado, Instant terminada) {
	}

	private final JdbcClient jdbc;

	Importaciones(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public void registrar(String fuente, String temporada, String liga, Instant empezada, Instant terminada,
			Resultado resultado, String motivo, int leidos, int nuevos, int actualizados) {
		jdbc.sql("""
				INSERT INTO importacion (fuente, temporada, liga, empezada, terminada, resultado, motivo,
				                         leidos, nuevos, actualizados)
				VALUES (:fuente, :temporada, :liga, :empezada, :terminada, :resultado, :motivo,
				        :leidos, :nuevos, :actualizados)
				""")
			.param("fuente", fuente)
			.param("temporada", temporada)
			.param("liga", liga)
			.param("empezada", empezada.atOffset(ZoneOffset.UTC))
			.param("terminada", terminada.atOffset(ZoneOffset.UTC))
			.param("resultado", resultado.name())
			.param("motivo", motivo)
			.param("leidos", leidos)
			.param("nuevos", nuevos)
			.param("actualizados", actualizados)
			.update();
	}

	public Optional<Intento> ultimo(String fuente, String temporada, String liga) {
		return buscar(fuente, temporada, liga, false);
	}

	public Optional<Intento> ultimoCorrecto(String fuente, String temporada, String liga) {
		return buscar(fuente, temporada, liga, true);
	}

	private Optional<Intento> buscar(String fuente, String temporada, String liga, boolean soloCorrectos) {
		return jdbc.sql("""
				SELECT resultado, terminada FROM importacion
				WHERE fuente = :fuente AND temporada = :temporada AND liga IS NOT DISTINCT FROM :liga
				  AND (resultado = 'OK' OR NOT :soloCorrectos)
				ORDER BY id DESC LIMIT 1
				""")
			.param("fuente", fuente)
			.param("temporada", temporada)
			.param("liga", liga, Types.VARCHAR)
			.param("soloCorrectos", soloCorrectos)
			.query((rs, n) -> new Intento(Resultado.valueOf(rs.getString("resultado")),
					rs.getObject("terminada", OffsetDateTime.class).toInstant()))
			.optional();
	}

}
