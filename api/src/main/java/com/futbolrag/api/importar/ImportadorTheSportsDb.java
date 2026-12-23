package com.futbolrag.api.importar;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Resultado;
import com.futbolrag.api.Liga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Escudos, estadios y próximos partidos. Cada respuesta buena se guarda; ante la primera mala se
 * para la pasada. Nunca escribe goles ni toca un partido que ya tiene resultado.
 */
@Component
class ImportadorTheSportsDb {

	private static final Logger log = LoggerFactory.getLogger(ImportadorTheSportsDb.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private record Seguido(String id, int sportsDbId, Liga liga) {
	}

	private record Participante(String id, Liga liga) {
	}

	private record Ronda(Liga liga, int numero) {
	}

	private static final class Cuenta {

		int llamadas;

		int leidos;

		int nuevos;

		int actualizados;

		/** Equipo seguido -> inicio de su siguiente partido, de la competición que sea. */
		final Map<String, Instant> siguientes = new HashMap<>();

	}

	private final Ajustes ajustes;

	private final Descarga descarga;

	private final JdbcClient jdbc;

	private final Importaciones importaciones;

	private final Plantilla plantilla;

	private final Clock reloj;

	ImportadorTheSportsDb(Ajustes ajustes, Descarga descarga, JdbcClient jdbc, Importaciones importaciones,
			Plantilla plantilla, Clock reloj) {
		this.ajustes = ajustes;
		this.descarga = descarga;
		this.jdbc = jdbc;
		this.importaciones = importaciones;
		this.plantilla = plantilla;
		this.reloj = reloj;
	}

	void importar() throws InterruptedException {
		Instant empezada = reloj.instant();
		Cuenta cuenta = new Cuenta();
		Resultado resultado = Resultado.OK;
		String motivo = null;
		try {
			plantilla.comprobar();
			pasada(cuenta);
			log.info("TheSportsDB: {} partidos leídos, {} nuevos, {} movidos", cuenta.leidos, cuenta.nuevos,
					cuenta.actualizados);
		}
		catch (FicheroRechazado ex) {
			log.warn("TheSportsDB: no se importa. {}", ex.getMessage());
			resultado = Resultado.RECHAZADA;
			motivo = ex.getMessage();
		}
		catch (IOException | RuntimeException ex) {
			log.error("TheSportsDB: se para la pasada", ex);
			resultado = Resultado.ERROR;
			motivo = ex.toString();
		}
		importaciones.registrar(Importaciones.THESPORTSDB, ajustes.temporada(), null, empezada, reloj.instant(),
				resultado, motivo, cuenta.leidos, cuenta.nuevos, cuenta.actualizados);
	}

	private void pasada(Cuenta cuenta) throws IOException, InterruptedException {
		Set<Ronda> rondas = new LinkedHashSet<>();
		for (String id : ajustes.seguidos()) {
			Optional<Seguido> seguido = seguido(id);
			if (seguido.isEmpty()) {
				log.warn("TheSportsDB: «{}» no está en la temporada {}", id, ajustes.temporada());
				continue;
			}
			rondas.add(siguientePartido(cuenta, seguido.get()));
		}
		for (Ronda ronda : rondas) {
			String ruta = "/eventsround.php?id=%s&r=%d&s=%s".formatted(ronda.liga().idSportsDb(), ronda.numero(),
					ajustes.temporadaSportsDb());
			for (JsonNode evento : pedir(cuenta, ruta, "events")) {
				guardar(cuenta, evento, ronda.liga());
			}
		}
		for (String id : ajustes.seguidos()) {
			Optional<Seguido> seguido = seguido(id);
			if (seguido.isPresent()) {
				guardarEstadio(cuenta, seguido.get());
			}
		}
	}

	/**
	 * Guarda el próximo partido del equipo y devuelve la ronda que hay que pedir: la suya si es de
	 * liga; si es de otra competición o no hay, la siguiente a las ya jugadas.
	 */
	private Ronda siguientePartido(Cuenta cuenta, Seguido equipo) throws IOException, InterruptedException {
		Liga liga = equipo.liga();
		String sportsDbId = String.valueOf(equipo.sportsDbId());
		Integer ronda = null;
		Instant siguiente = null;
		for (JsonNode evento : pedir(cuenta, "/eventsnext.php?id=" + sportsDbId, "events")) {
			if (!sportsDbId.equals(texto(evento, "idHomeTeam")) && !sportsDbId.equals(texto(evento, "idAwayTeam"))) {
				log.warn("TheSportsDB: se ignora un próximo partido que no es de {}", equipo.id());
				continue;
			}
			Instant inicio = hora(texto(evento, "strTimestamp"));
			if (inicio != null && (siguiente == null || inicio.isBefore(siguiente))) {
				siguiente = inicio;
			}
			if (liga.idSportsDb().equals(texto(evento, "idLeague"))) {
				guardar(cuenta, evento, liga);
				String numero = texto(evento, "intRound");
				if (numero != null && numero.matches("[1-9][0-9]?")) {
					ronda = Integer.valueOf(numero);
				}
			}
		}
		if (siguiente != null) {
			cuenta.siguientes.put(equipo.id(), siguiente);
			borrarAplazados(equipo.id(), siguiente);
		}
		return new Ronda(liga, ronda != null ? ronda : Math.min(jugados(equipo.id()) + 1, liga.jornadas()));
	}

	/**
	 * Si lo siguiente que juega un equipo es más tarde, lo que se tenía anunciado antes se ha
	 * aplazado: se quita. Cuando tenga fecha nueva volverá a entrar.
	 */
	private void borrarAplazados(String equipoId, Instant siguiente) {
		int borrados = jdbc.sql("""
				DELETE FROM partido
				WHERE temporada = :temporada AND goles_local IS NULL AND :equipo IN (local_id, visitante_id)
				  AND inicio >= :ahora AND inicio < :siguiente
				""")
			.param("temporada", ajustes.temporada())
			.param("equipo", equipoId)
			.param("ahora", reloj.instant().atOffset(ZoneOffset.UTC))
			.param("siguiente", siguiente.atOffset(ZoneOffset.UTC))
			.update();
		if (borrados > 0) {
			log.info("TheSportsDB: {} partidos aplazados de {} quitados del calendario", borrados, equipoId);
		}
	}

	private int jugados(String equipoId) {
		return jdbc.sql("""
				SELECT count(*) FROM partido
				WHERE temporada = :temporada AND goles_local IS NOT NULL AND :equipo IN (local_id, visitante_id)
				""")
			.param("temporada", ajustes.temporada())
			.param("equipo", equipoId)
			.query(Integer.class)
			.single();
	}

	/** Devuelve lo que hay en {@code clave}: null o una lista. Sin la clave, la respuesta no vale. */
	private JsonNode pedir(Cuenta cuenta, String ruta, String clave) throws IOException, InterruptedException {
		if (cuenta.llamadas++ > 0) {
			Thread.sleep(ajustes.pausaSportsdb());
		}
		String cuerpo = descarga.texto(ajustes.thesportsdbUrl() + ruta);
		JsonNode valor;
		try {
			valor = JSON.readTree(cuerpo).get(clave);
		}
		catch (JacksonException ex) {
			throw new IOException("La respuesta de " + ruta + " no es JSON", ex);
		}
		if (valor == null || !(valor.isNull() || valor.isArray())) {
			throw new IOException("La respuesta de " + ruta + " no trae «" + clave + "»");
		}
		return valor;
	}

	private Optional<Seguido> seguido(String id) {
		return jdbc.sql("""
				SELECT e.sportsdb_id, t.liga FROM equipo e JOIN equipo_temporada t ON t.equipo_id = e.id
				WHERE e.id = :id AND t.temporada = :temporada
				""")
			.param("id", id)
			.param("temporada", ajustes.temporada())
			.query((rs, n) -> new Seguido(id, rs.getInt("sportsdb_id"), Liga.de(rs.getString("liga")).orElseThrow()))
			.optional();
	}

	private Optional<Participante> participante(String sportsDbId) {
		if (sportsDbId == null || !sportsDbId.matches("\\d{1,9}")) {
			return Optional.empty();
		}
		return jdbc.sql("""
				SELECT e.id, t.liga FROM equipo e JOIN equipo_temporada t ON t.equipo_id = e.id
				WHERE e.sportsdb_id = :sportsdb AND t.temporada = :temporada
				""")
			.param("sportsdb", Integer.parseInt(sportsDbId))
			.param("temporada", ajustes.temporada())
			.query((rs, n) -> new Participante(rs.getString("id"), Liga.de(rs.getString("liga")).orElseThrow()))
			.optional();
	}

	/** Solo partidos de esa liga: un cruce de copa entre dos equipos de la liga no cuenta. */
	private void guardar(Cuenta cuenta, JsonNode evento, Liga liga) {
		Optional<Participante> local = participante(texto(evento, "idHomeTeam"))
			.filter(equipo -> equipo.liga() == liga);
		Optional<Participante> visitante = participante(texto(evento, "idAwayTeam"))
			.filter(equipo -> equipo.liga() == liga);
		Instant inicio = hora(texto(evento, "strTimestamp"));
		if (!liga.idSportsDb().equals(texto(evento, "idLeague")) || local.isEmpty() || visitante.isEmpty()
				|| local.get().id().equals(visitante.get().id()) || inicio == null) {
			log.warn("TheSportsDB: se ignora el partido {} (otra competición, equipo desconocido o sin hora)",
					texto(evento, "idEvent"));
			return;
		}
		if (aplazado(cuenta, local.get().id(), inicio) || aplazado(cuenta, visitante.get().id(), inicio)) {
			return;
		}
		cuenta.leidos++;
		guardarEscudo(texto(evento, "idHomeTeam"), texto(evento, "strHomeTeamBadge"));
		guardarEscudo(texto(evento, "idAwayTeam"), texto(evento, "strAwayTeamBadge"));
		jdbc.sql("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio)
				VALUES (:temporada, :liga, :local, :visitante, :inicio)
				ON CONFLICT (temporada, local_id, visitante_id) DO UPDATE SET inicio = excluded.inicio
				WHERE partido.goles_local IS NULL AND partido.inicio IS DISTINCT FROM excluded.inicio
				RETURNING (xmax = 0)
				""")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.param("local", local.get().id())
			.param("visitante", visitante.get().id())
			.param("inicio", inicio.atOffset(ZoneOffset.UTC))
			.query(Boolean.class)
			.optional()
			.ifPresent(nuevo -> {
				if (nuevo) {
					cuenta.nuevos++;
				}
				else {
					cuenta.actualizados++;
				}
			});
	}

	/** La jornada puede seguir dando la fecha antigua de un partido aplazado. */
	private boolean aplazado(Cuenta cuenta, String equipoId, Instant inicio) {
		Instant siguiente = cuenta.siguientes.get(equipoId);
		return siguiente != null && !inicio.isBefore(reloj.instant()) && inicio.isBefore(siguiente);
	}

	private void guardarEscudo(String sportsDbId, String url) {
		if (url == null || url.isBlank()) {
			return;
		}
		if (!url.startsWith("https://")) {
			log.warn("TheSportsDB: se ignora un escudo que no es https (equipo {})", sportsDbId);
			return;
		}
		jdbc.sql("UPDATE equipo SET escudo_url = :url WHERE sportsdb_id = :id")
			.param("url", url)
			.param("id", Integer.parseInt(sportsDbId))
			.update();
	}

	private void guardarEstadio(Cuenta cuenta, Seguido seguido) throws IOException, InterruptedException {
		for (JsonNode equipo : pedir(cuenta, "/lookupteam.php?id=" + seguido.sportsDbId(), "teams")) {
			if (!String.valueOf(seguido.sportsDbId()).equals(texto(equipo, "idTeam"))) {
				log.warn("TheSportsDB: se ignora la ficha de otro equipo al pedir {}", seguido.id());
				continue;
			}
			String estadio = texto(equipo, "strStadium");
			if (estadio != null && !estadio.isBlank()) {
				jdbc.sql("UPDATE equipo SET estadio = :estadio WHERE id = :id")
					.param("estadio", estadio)
					.param("id", seguido.id())
					.update();
			}
			guardarEscudo(String.valueOf(seguido.sportsDbId()), texto(equipo, "strBadge"));
		}
	}

	private static String texto(JsonNode nodo, String campo) {
		JsonNode valor = nodo.get(campo);
		return valor == null || valor.isNull() ? null : valor.asString();
	}

	/** {@code strTimestamp} va en UTC, con o sin desfase escrito. */
	private static Instant hora(String texto) {
		if (texto == null) {
			return null;
		}
		try {
			return texto.length() > 19 ? OffsetDateTime.parse(texto).toInstant()
					: LocalDateTime.parse(texto).toInstant(ZoneOffset.UTC);
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

}
