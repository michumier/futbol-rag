package com.futbolrag.api.importar;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Cifras;
import com.futbolrag.api.DetallePartido;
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
 * Jornadas, goles y alineaciones. Hay 100 consultas al día: cada respuesta se guarda tal cual llega,
 * y una que cuadra no se vuelve a pedir.
 */
@Component
class ImportadorHighlightly {

	private static final Logger log = LoggerFactory.getLogger(ImportadorHighlightly.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Pattern RONDA_DE_LIGA = Pattern.compile("Regular Season - ([1-9][0-9]?)");

	private static final int POR_PAGINA = 100;

	private static final int PAGINAS = 6;

	/** Con tantas consultas o menos sin gastar, se para. */
	private static final int RESERVA = 20;

	/** Desde que empieza un partido hasta que se piden sus datos. */
	private static final Duration TRAS_EL_INICIO = Duration.ofHours(3);

	/** Lo que se espera tras el primer, segundo y tercer intento. Tras el cuarto no hay más. */
	private static final List<Duration> ESPERAS = List.of(Duration.ofDays(1), Duration.ofDays(3), Duration.ofDays(7));

	/** Lo que comparten las listas y las fichas de una pasada de la hora. */
	static final class Pasada {

		private int quedan = 100;

		private int llamadas;

		private boolean parada;

		private boolean hayMargen() {
			return quedan > RESERVA;
		}

		private String motivoMargen() {
			return "Margen diario: quedan " + quedan;
		}

	}

	/** La respuesta obliga a no pedir nada más en esta pasada: clave rechazada o límite. */
	private static final class Rechazo extends IOException {

		Rechazo(String mensaje) {
			super(mensaje);
		}

	}

	private static final class Cuenta {

		int leidos;

		int nuevos;

		int actualizados;

		String motivo;

	}

	private interface Trabajo {

		void hacer(Cuenta cuenta) throws IOException, InterruptedException;

	}

	/** Un partido jugado con lo que ya se tiene de él. */
	private record Ficha(long id, String localId, String visitanteId, Instant inicio, long localHl, long visitanteHl,
			Cifras local, Cifras visitante, String eventos, String alineacion, int intentos, Instant ultimoIntento) {

		DetallePartido detalle(String nuevosEventos, String nuevaAlineacion) {
			return DetallePartido.de(nuevosEventos, nuevaAlineacion, localHl, visitanteHl, local, visitante, intentos);
		}

	}

	private final Ajustes ajustes;

	private final ClienteHighlightly cliente;

	private final JdbcClient jdbc;

	private final Importaciones importaciones;

	private final Clock reloj;

	ImportadorHighlightly(Ajustes ajustes, ClienteHighlightly cliente, JdbcClient jdbc, Importaciones importaciones,
			Clock reloj) {
		this.ajustes = ajustes;
		this.cliente = cliente;
		this.jdbc = jdbc;
		this.importaciones = importaciones;
		this.reloj = reloj;
		if (!activo()) {
			log.info("Highlightly: sin clave, no se piden goles ni alineaciones");
		}
	}

	boolean activo() {
		return ajustes.highlightly().conClave();
	}

	/** La lista de la liga solo se pide si hay algún partido jugado del que no se sabe el id. */
	void importarLista(Pasada pasada, Liga liga) throws InterruptedException {
		if (!pasada.parada && faltaAlguno(liga)) {
			anotando(pasada, liga.id(), cuenta -> lista(pasada, liga, cuenta));
		}
	}

	void importarFichas(Pasada pasada) throws InterruptedException {
		if (pasada.parada) {
			return;
		}
		List<Ficha> candidatos = candidatos();
		if (candidatos.isEmpty()) {
			return;
		}
		anotando(pasada, null, cuenta -> {
			for (Ficha ficha : candidatos) {
				if (!pasada.hayMargen()) {
					cuenta.motivo = pasada.motivoMargen();
					return;
				}
				pedirFicha(pasada, ficha, cuenta);
			}
		});
	}

	private void anotando(Pasada pasada, String liga, Trabajo trabajo) throws InterruptedException {
		Instant empezada = reloj.instant();
		Cuenta cuenta = new Cuenta();
		Resultado resultado = Resultado.OK;
		String que = liga == null ? "fichas" : "lista de " + liga;
		try {
			trabajo.hacer(cuenta);
			log.info("Highlightly, {}: {} leídos, {} nuevos, {} actualizados. {}", que, cuenta.leidos, cuenta.nuevos,
					cuenta.actualizados, cuenta.motivo == null ? "" : cuenta.motivo);
		}
		catch (IOException | RuntimeException ex) {
			pasada.parada |= ex instanceof Rechazo;
			log.error("Highlightly, {}: se para", que, ex);
			resultado = Resultado.ERROR;
			cuenta.motivo = ex.toString();
		}
		importaciones.registrar(Importaciones.HIGHLIGHTLY, ajustes.temporada(), liga, empezada, reloj.instant(),
				resultado, cuenta.motivo, cuenta.leidos, cuenta.nuevos, cuenta.actualizados);
	}

	/** Una petición: pausa, cuenta del margen y rechazo de la clave. */
	private ClienteHighlightly.Respuesta pedir(Pasada pasada, String ruta) throws IOException, InterruptedException {
		if (pasada.llamadas++ > 0) {
			Thread.sleep(ajustes.highlightly().pausa());
		}
		int antes = pasada.quedan;
		pasada.quedan = antes - 1;
		ClienteHighlightly.Respuesta respuesta = cliente.pedir(ruta);
		pasada.quedan = respuesta.quedan().orElse(antes - 1);
		if (List.of(401, 403, 429).contains(respuesta.estado())) {
			throw new Rechazo("HTTP " + respuesta.estado() + " al pedir " + ruta);
		}
		return respuesta;
	}

	/** El JSON de la respuesta si es un 200 con la forma esperada. */
	private static Optional<JsonNode> json(ClienteHighlightly.Respuesta respuesta, Predicate<JsonNode> forma) {
		// jsonb no admite el carácter nulo.
		if (respuesta.estado() != 200 || respuesta.cuerpo().contains("\\u0000")) {
			return Optional.empty();
		}
		try {
			return Optional.of(JSON.readTree(respuesta.cuerpo())).filter(forma);
		}
		catch (JacksonException ex) {
			return Optional.empty();
		}
	}

	private boolean faltaAlguno(Liga liga) {
		return jdbc.sql("""
				SELECT EXISTS (
				  SELECT 1 FROM partido p
				  WHERE p.temporada = :temporada AND p.liga = :liga AND p.goles_local IS NOT NULL
				    AND NOT EXISTS (SELECT 1 FROM partido_highlightly h WHERE h.temporada = p.temporada
				                    AND h.local_id = p.local_id AND h.visitante_id = p.visitante_id))
				""")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query(Boolean.class)
			.single();
	}

	private void lista(Pasada pasada, Liga liga, Cuenta cuenta) throws IOException, InterruptedException {
		for (int pagina = 0; pagina < PAGINAS; pagina++) {
			if (!pasada.hayMargen()) {
				cuenta.motivo = pasada.motivoMargen();
				return;
			}
			int desde = pagina * POR_PAGINA;
			String ruta = "/matches?leagueId=%d&season=%d&limit=%d&offset=%d".formatted(liga.idHighlightly(),
					ajustes.anioInicial(), POR_PAGINA, desde);
			ClienteHighlightly.Respuesta respuesta = pedir(pasada, ruta);
			JsonNode cuerpo = json(respuesta,
					n -> n.path("data").isArray() && n.path("pagination").path("totalCount").isIntegralNumber())
				.orElseThrow(() -> new IOException(
						"Respuesta inesperada (HTTP " + respuesta.estado() + ") al pedir " + ruta));
			JsonNode partidos = cuerpo.path("data");
			for (JsonNode partido : partidos) {
				guardar(liga, partido, cuenta);
			}
			if (partidos.isEmpty() || desde + partidos.size() >= cuerpo.path("pagination").path("totalCount").asLong()) {
				return;
			}
		}
	}

	private void guardar(Liga liga, JsonNode partido, Cuenta cuenta) {
		JsonNode ronda = partido.path("round");
		Matcher jornada = RONDA_DE_LIGA.matcher(ronda.isString() ? ronda.stringValue() : "");
		if (!jornada.matches()) {
			// Un cruce de playoff repetiría local y visitante.
			log.debug("Highlightly: se ignora el partido {} de la ronda {}", partido.path("id"), ronda);
			return;
		}
		long id = numero(partido.path("id"));
		Optional<String> local = equipo(liga, numero(partido.path("homeTeam").path("id")));
		Optional<String> visitante = equipo(liga, numero(partido.path("awayTeam").path("id")));
		if (id <= 0 || numero(partido.path("league").path("id")) != liga.idHighlightly()
				|| numero(partido.path("league").path("season")) != ajustes.anioInicial() || local.isEmpty()
				|| visitante.isEmpty() || local.equals(visitante)) {
			log.warn("Highlightly: se ignora el partido {} (otra liga o temporada, o equipo desconocido)", id);
			return;
		}
		cuenta.leidos++;
		soltarId(id, local.get(), visitante.get());
		jdbc.sql("""
				INSERT INTO partido_highlightly (id, temporada, liga, local_id, visitante_id, jornada)
				VALUES (:id, :temporada, :liga, :local, :visitante, :jornada)
				ON CONFLICT (temporada, local_id, visitante_id) DO UPDATE SET id = excluded.id, jornada = excluded.jornada
				WHERE (partido_highlightly.id, partido_highlightly.jornada) IS DISTINCT FROM (excluded.id, excluded.jornada)
				RETURNING (xmax = 0)
				""")
			.param("id", id)
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.param("local", local.get())
			.param("visitante", visitante.get())
			.param("jornada", Integer.parseInt(jornada.group(1)))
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

	/**
	 * Si el id estaba en otro cruce, aquel se queda con un id negativo, que no se pide: conserva lo
	 * suyo hasta que la lista le dé otro, y el cruce nuevo empieza sin nada.
	 */
	private void soltarId(long id, String local, String visitante) {
		int sueltos = jdbc.sql("""
				UPDATE partido_highlightly SET id = (SELECT least(min(id), 0) - 1 FROM partido_highlightly)
				WHERE id = :id AND (temporada, local_id, visitante_id) <> (:temporada, :local, :visitante)
				""")
			.param("id", id)
			.param("temporada", ajustes.temporada())
			.param("local", local)
			.param("visitante", visitante)
			.update();
		if (sueltos > 0) {
			log.warn("Highlightly: el partido {} ahora es {} - {}", id, local, visitante);
		}
	}

	/** 0 si no es un número. */
	private static long numero(JsonNode valor) {
		return valor.isIntegralNumber() ? valor.asLong() : 0;
	}

	private Optional<String> equipo(Liga liga, long highlightlyId) {
		return jdbc.sql("""
				SELECT e.id FROM equipo e JOIN equipo_temporada t ON t.equipo_id = e.id
				WHERE e.highlightly_id = :highlightly AND t.temporada = :temporada AND t.liga = :liga
				""")
			.param("highlightly", highlightlyId)
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query(String.class)
			.optional();
	}

	/** Los partidos a los que les falta algo y ya les toca, en el orden en que se piden. */
	private List<Ficha> candidatos() {
		Instant ahora = reloj.instant();
		Comparator<Ficha> seguidosPrimero = Comparator.comparing(
				f -> !ajustes.seguidos().contains(f.localId()) && !ajustes.seguidos().contains(f.visitanteId()));
		return jdbc.sql("""
				SELECT p.*, h.id AS highlightly_partido, h.eventos::text AS eventos, h.alineacion::text AS alineacion,
				       h.intentos, h.ultimo_intento, l.highlightly_id AS local_hl, v.highlightly_id AS visitante_hl
				FROM partido_highlightly h
				JOIN partido p USING (temporada, local_id, visitante_id)
				JOIN equipo l ON l.id = p.local_id
				JOIN equipo v ON v.id = p.visitante_id
				WHERE h.temporada = :temporada AND h.id > 0 AND p.goles_local IS NOT NULL AND p.inicio <= :limite
				  AND h.intentos < :maximo
				""")
			.param("temporada", ajustes.temporada())
			.param("limite", ahora.minus(TRAS_EL_INICIO).atOffset(ZoneOffset.UTC))
			.param("maximo", DetallePartido.MAXIMO_INTENTOS)
			.query((rs, n) -> ficha(rs))
			.list()
			.stream()
			.filter(f -> f.intentos() == 0
					|| !ahora.isBefore(f.ultimoIntento().plus(ESPERAS.get(f.intentos() - 1))))
			.filter(f -> !f.detalle(f.eventos(), f.alineacion()).completo())
			.sorted(seguidosPrimero.thenComparing(Ficha::inicio, Comparator.reverseOrder()))
			.toList();
	}

	private static Ficha ficha(ResultSet rs) throws SQLException {
		OffsetDateTime ultimo = rs.getObject("ultimo_intento", OffsetDateTime.class);
		return new Ficha(rs.getLong("highlightly_partido"), rs.getString("local_id"), rs.getString("visitante_id"),
				rs.getObject("inicio", OffsetDateTime.class).toInstant(), rs.getLong("local_hl"),
				rs.getLong("visitante_hl"), Cifras.de(rs, "local"), Cifras.de(rs, "visitante"),
				rs.getString("eventos"), rs.getString("alineacion"), rs.getInt("intentos"),
				ultimo == null ? null : ultimo.toInstant());
	}

	/**
	 * Un intento: pide solo lo que falte y guarda lo que llegue. Si se corta por la clave, el límite,
	 * el margen o porque la API se apaga, se guarda lo recibido y no se gasta intento.
	 */
	private void pedirFicha(Pasada pasada, Ficha ficha, Cuenta cuenta) throws IOException, InterruptedException {
		DetallePartido antes = ficha.detalle(ficha.eventos(), ficha.alineacion());
		String eventos = null;
		String alineacion = null;
		boolean gastaIntento = true;
		cuenta.leidos++;
		try {
			if (!antes.cuadraCronologia()) {
				eventos = parte(pasada, "/events/" + ficha.id(), JsonNode::isArray);
			}
			if (!antes.cuadraAlineaciones()) {
				if (pasada.hayMargen()) {
					alineacion = parte(pasada, "/lineups/" + ficha.id(),
							n -> n.path("homeTeam").isObject() && n.path("awayTeam").isObject());
				}
				else {
					gastaIntento = false;
					cuenta.motivo = pasada.motivoMargen();
				}
			}
		}
		catch (Rechazo | InterruptedException ex) {
			gastaIntento = false;
			throw ex;
		}
		finally {
			// También si la pasada se corta: así un partido roto no atasca la cola.
			guardar(ficha, eventos, alineacion, gastaIntento);
		}
		if (ficha.detalle(eventos != null ? eventos : ficha.eventos(),
				alineacion != null ? alineacion : ficha.alineacion()).completo()) {
			cuenta.nuevos++;
		}
	}

	/**
	 * El cuerpo de la respuesta, o null si no vale y se puede seguir. Un fallo del servidor o una
	 * redirección paran la pasada.
	 */
	private String parte(Pasada pasada, String ruta, Predicate<JsonNode> forma)
			throws IOException, InterruptedException {
		ClienteHighlightly.Respuesta respuesta = pedir(pasada, ruta);
		int estado = respuesta.estado();
		if (estado >= 500 || (estado >= 300 && estado < 400)) {
			throw new IOException("HTTP " + estado + " al pedir " + ruta);
		}
		if (json(respuesta, forma).isEmpty()) {
			log.warn("Highlightly: no vale la respuesta de {} (HTTP {})", ruta, estado);
			return null;
		}
		return respuesta.cuerpo();
	}

	private void guardar(Ficha ficha, String eventos, String alineacion, boolean gastaIntento) {
		// Sin intento ni respuesta no se toca nada: la espera y la fecha de consulta siguen igual.
		if (!gastaIntento && eventos == null && alineacion == null) {
			return;
		}
		jdbc.sql("""
				UPDATE partido_highlightly
				SET eventos = coalesce(cast(:eventos AS jsonb), eventos),
				    alineacion = coalesce(cast(:alineacion AS jsonb), alineacion),
				    intentos = intentos + :gastados, ultimo_intento = :ahora
				WHERE id = :id
				""")
			.param("eventos", eventos, Types.VARCHAR)
			.param("alineacion", alineacion, Types.VARCHAR)
			.param("gastados", gastaIntento ? 1 : 0)
			.param("ahora", reloj.instant().atOffset(ZoneOffset.UTC))
			.param("id", ficha.id())
			.update();
	}

}
