package com.futbolrag.api.importar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Highlightly falso, con equipos, partidos y jugadores inventados. */
@SpringBootTest(properties = { "futbol.temporada=2097-98", "futbol.seguidos=hl-s07" })
@AutoConfigureMockMvc
@Import(ImportacionTest.RelojConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HighlightlyTest {

	private static final String TEMPORADA = "2097-98";

	private static final String CLAVE = "clave-inventada-123";

	private static final Instant INICIO = Instant.parse("2097-12-01T10:00:00Z");

	private static final String LISTA = "/matches?leagueId=120775&season=2097&limit=100&offset=";

	private record Respuesta(int estado, String cuerpo) {
	}

	private static final List<String> PEDIDAS = new CopyOnWriteArrayList<>();

	private static final List<String> CABECERAS = new CopyOnWriteArrayList<>();

	private static final Map<String, Respuesta> RESPUESTAS = new ConcurrentHashMap<>();

	/** Lo que contesta a una ruta sin preparar. */
	private static volatile Function<String, Respuesta> porDefecto;

	/** Valor de la cabecera de consultas restantes; null = no se manda. */
	private static volatile String quedan;

	private static final HttpServer SERVIDOR = servidor();

	private static HttpServer servidor() {
		try {
			HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			servidor.createContext("/", intercambio -> {
				String ruta = intercambio.getRequestURI().toString();
				PEDIDAS.add(ruta);
				CABECERAS.add(intercambio.getRequestHeaders().getFirst("x-rapidapi-key") + " | "
						+ intercambio.getRequestHeaders().getFirst("User-Agent"));
				Respuesta respuesta = RESPUESTAS.containsKey(ruta) ? RESPUESTAS.get(ruta) : porDefecto.apply(ruta);
				if (quedan != null) {
					intercambio.getResponseHeaders().add("x-ratelimit-requests-remaining", quedan);
				}
				if (respuesta.estado() == 302) {
					intercambio.getResponseHeaders().add("Location", respuesta.cuerpo());
				}
				byte[] cuerpo = respuesta.cuerpo().getBytes(StandardCharsets.UTF_8);
				intercambio.sendResponseHeaders(respuesta.estado(), cuerpo.length);
				intercambio.getResponseBody().write(cuerpo);
				intercambio.close();
			});
			servidor.start();
			return servidor;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	@DynamicPropertySource
	static void fuentes(DynamicPropertyRegistry registro) {
		registro.add("futbol.highlightly.url", () -> "http://127.0.0.1:" + SERVIDOR.getAddress().getPort());
		registro.add("futbol.highlightly.api-key", () -> CLAVE);
	}

	@Autowired
	private Importador importador;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private ImportacionTest.RelojDePrueba reloj;

	@Autowired
	private MockMvc mvc;

	/** Id de Highlightly de un partido -> ids de local y visitante. */
	private final Map<Long, long[]> partidos = new ConcurrentHashMap<>();

	@BeforeAll
	void crearEquiposInventados() {
		for (int i = 1; i <= 12; i++) {
			String id = "hl-s%02d".formatted(i);
			jdbc.sql("""
					INSERT INTO equipo (id, nombre, nombre_fd, sportsdb_id, highlightly_id) VALUES (?, ?, ?, ?, ?)
					ON CONFLICT DO NOTHING
					""").params(id, "Ficticio " + id, "Ficticio " + id, 910_000 + i, hl(i)).update();
			jdbc.sql("INSERT INTO equipo_temporada (temporada, liga, equipo_id) VALUES (?, 'segunda', ?) ON CONFLICT DO NOTHING")
				.params(TEMPORADA, id)
				.update();
		}
	}

	@BeforeEach
	void limpiar() {
		borrarDatos();
		reloj.ahora = INICIO;
		PEDIDAS.clear();
		CABECERAS.clear();
		RESPUESTAS.clear();
		partidos.clear();
		quedan = null;
		porDefecto = this::buena;
	}

	@AfterAll
	void borrarTodo() {
		borrarDatos();
		jdbc.sql("DELETE FROM equipo_temporada WHERE temporada = ?").params(TEMPORADA).update();
		jdbc.sql("DELETE FROM equipo WHERE id LIKE 'hl-%'").update();
		SERVIDOR.stop(0);
	}

	private void borrarDatos() {
		for (String tabla : List.of("partido_highlightly", "partido", "importacion")) {
			jdbc.sql("DELETE FROM " + tabla + " WHERE temporada = ?").params(TEMPORADA).update();
		}
	}

	@Test
	void pideLaListaPorPaginasIgnoraElPlayoffYNoLaRepite() {
		jugado(1, 2, "2097-11-20T17:00:00Z", 0, 0);
		partidos.put(501L, new long[] { hl(1), hl(2) });
		RESPUESTAS.put(LISTA + 0, ok(lista(101, enLista(501, "Regular Season - 3", 1, 2),
				enLista(502, "Promotion - Play-offs", 2, 1), enLista(503, "Regular Season - 9", 1, 99))));
		RESPUESTAS.put(LISTA + 100, ok(lista(101, enLista(504, "Regular Season - 4", 3, 4))));

		importar();

		assertThat(PEDIDAS).containsExactly(LISTA + 0, LISTA + 100, "/events/501", "/lineups/501");
		assertThat(CABECERAS).containsOnly(CLAVE + " | futbol-rag/0.1 (uso personal)");
		assertThat(jdbc.sql("SELECT id || ':' || jornada FROM partido_highlightly WHERE temporada = ? ORDER BY id")
			.params(TEMPORADA)
			.query(String.class)
			.list()).containsExactly("501:3", "504:4");
		// Un partido futuro de la lista no se crea en `partido`.
		assertThat(jdbc.sql("SELECT count(*) FROM partido WHERE temporada = ?").params(TEMPORADA).query(Integer.class).single())
			.isEqualTo(1);
		assertThat(ultimo("segunda")).isEqualTo("OK 2/2/0 -");
		assertThat(ultimo(null)).isEqualTo("OK 1/1/0 -");

		PEDIDAS.clear();
		reloj.ahora = INICIO.plus(Duration.ofDays(2));
		importar();
		assertThat(PEDIDAS).isEmpty();

		// Si falta otro partido se vuelve a pedir: cambia la jornada y lo guardado se conserva.
		jugado(2, 1, "2097-11-21T17:00:00Z", 0, 0);
		RESPUESTAS.put(LISTA + 0, ok(lista(2, enLista(501, "Regular Season - 5", 1, 2),
				enLista(505, "Regular Season - 6", 2, 1))));
		partidos.put(505L, new long[] { hl(2), hl(1) });
		importar();
		assertThat(PEDIDAS).containsExactly(LISTA + 0, "/events/505", "/lineups/505");
		assertThat(jdbc.sql("SELECT jornada || ':' || intentos || ':' || (eventos IS NOT NULL) FROM partido_highlightly WHERE id = 501")
			.query(String.class)
			.single()).isEqualTo("5:1:true");
	}

	@Test
	void unFalloEnLaListaSeAnotaSinLaClaveYLasFichasSiguen() {
		jugado(1, 2, "2097-11-20T17:00:00Z", 0, 0);
		conId(601, 3, 4, "2097-11-20T17:00:00Z");
		RESPUESTAS.put(LISTA + 0, new Respuesta(500, "roto"));

		importar();

		assertThat(ultimo("segunda")).startsWith("ERROR").contains("HTTP 500").doesNotContain(CLAVE);
		assertThat(PEDIDAS).containsExactly(LISTA + 0, "/events/601", "/lineups/601");
	}

	@Test
	void primeroLosSeguidosYLuegoDelMasReciente() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 7, 3, "2097-11-20T17:00:00Z");
		conId(603, 4, 5, "2097-11-25T17:00:00Z");
		// Empezado hace menos de 3 horas: aún no se pide.
		conId(604, 8, 9, "2097-12-01T08:00:00Z");

		importar();

		assertThat(PEDIDAS).filteredOn(r -> r.startsWith("/events"))
			.containsExactly("/events/602", "/events/603", "/events/601");
	}

	@Test
	void conVeinteConsultasRestantesSePara() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 3, 4, "2097-11-21T17:00:00Z");
		quedan = "20";

		importar();

		assertThat(PEDIDAS).containsExactly("/events/601");
		assertThat(ultimo(null)).isEqualTo("OK 1/0/0 Margen diario: quedan 20");
		// Se guarda lo recibido sin gastar el intento, y luego solo falta la alineación.
		assertThat(intentos(601)).isZero();
		PEDIDAS.clear();
		quedan = "90";
		reloj.ahora = INICIO.plus(Duration.ofHours(13));
		importar();
		assertThat(PEDIDAS).containsExactly("/lineups/601", "/events/602", "/lineups/602");
	}

	@Test
	void sinLaCabeceraSeCuentaUnaPorPeticion() {
		int id = 700;
		for (int local = 1; local <= 12 && id < 745; local++) {
			for (int visitante = 1; visitante <= 12 && id < 745; visitante++) {
				if (local != visitante) {
					conId(id++, local, visitante, "2097-11-20T17:00:00Z");
				}
			}
		}

		importar();

		assertThat(PEDIDAS).hasSize(80);
		assertThat(ultimo(null)).isEqualTo("OK 40/40/0 Margen diario: quedan 20");
	}

	@Test
	void unLimiteOUnaClaveRechazadaNoGastanIntento() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 3, 4, "2097-11-21T17:00:00Z");
		porDefecto = ruta -> new Respuesta(429, "despacio");

		importar();

		assertThat(PEDIDAS).containsExactly("/events/601");
		assertThat(ultimo(null)).startsWith("ERROR 1/0/0").contains("429").doesNotContain(CLAVE);
		assertThat(intentos(601)).isZero();
		// Sin respuesta guardada, tampoco cambia la fecha de consulta.
		assertThat(consultado(601)).isNull();

		// Ni en un reintento: la espera sigue contando desde el intento anterior.
		porDefecto = ruta -> new Respuesta(404, "no");
		reloj.ahora = INICIO.plus(Duration.ofHours(4));
		importar();
		porDefecto = ruta -> new Respuesta(429, "despacio");
		reloj.ahora = INICIO.plus(Duration.ofDays(2));
		importar();
		assertThat(consultado(601)).isEqualTo(INICIO.plus(Duration.ofHours(4)));
	}

	@Test
	void apagarAMitadDeUnaFichaNoGastaIntentoYConservaLaInterrupcion() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 3, 4, "2097-11-21T17:00:00Z");
		Thread hilo = Thread.currentThread();
		porDefecto = ruta -> {
			if (ruta.startsWith("/events/")) {
				return buena(ruta);
			}
			// Se interrumpe mientras espera la alineación.
			hilo.interrupt();
			try {
				Thread.sleep(500);
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
			return buena(ruta);
		};

		importar();

		assertThat(Thread.interrupted()).isTrue();
		assertThat(PEDIDAS).containsExactly("/events/601", "/lineups/601");
		assertThat(intentos(601)).isZero();
		assertThat(jdbc.sql("SELECT eventos IS NOT NULL FROM partido_highlightly WHERE id = 601")
			.query(Boolean.class)
			.single()).isTrue();
	}

	@Test
	void unIdQuePasaAOtroCruceNoRompeLaListaNiArrastraSusDatos() throws Exception {
		conId(601, 1, 2, "2097-11-20T17:00:00Z");
		conId(602, 3, 4, "2097-11-20T17:00:00Z");
		importar();

		jugado(2, 1, "2097-11-21T17:00:00Z", 0, 0);
		partidos.put(601L, new long[] { hl(2), hl(1) });
		RESPUESTAS.put(LISTA + 0, ok(lista(2, enLista(601, "Regular Season - 7", 2, 1),
				enLista(602, "Regular Season - 2", 3, 4))));
		PEDIDAS.clear();
		reloj.ahora = INICIO.plus(Duration.ofHours(13));
		importar();

		assertThat(ultimo("segunda")).startsWith("OK");
		// El cruce nuevo se pide entero; el antiguo conserva lo suyo y no se vuelve a pedir.
		assertThat(PEDIDAS).containsExactly(LISTA + 0, "/events/601", "/lineups/601");
		assertThat(jdbc.sql("""
				SELECT local_id || ' ' || (id > 0) || ' ' || (eventos IS NOT NULL) || ' ' || intentos
				FROM partido_highlightly WHERE temporada = ? ORDER BY local_id
				""").params(TEMPORADA).query(String.class).list())
			.containsExactly("hl-s01 false true 1", "hl-s02 true true 1", "hl-s03 true true 1");
		mvc.perform(get("/api/partidos/hl-s02/hl-s01"))
			.andExpect(jsonPath("$.jornada").value(7))
			.andExpect(jsonPath("$.detalle.cronologia.eventos[0].lado").value("local"));
	}

	@Test
	void unFalloDelServidorOUnaRedireccionGastanElIntentoYParan() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 3, 4, "2097-11-21T17:00:00Z");
		porDefecto = ruta -> new Respuesta(500, "roto");

		importar();

		assertThat(PEDIDAS).containsExactly("/events/601");
		assertThat(intentos(601)).isEqualTo(1);
		assertThat(intentos(602)).isZero();
		assertThat(ultimo(null)).startsWith("ERROR");

		PEDIDAS.clear();
		porDefecto = ruta -> new Respuesta(302, "/otro-sitio");
		reloj.ahora = INICIO.plus(Duration.ofHours(4));
		importar();
		// La redirección no se sigue: la clave no va a otra parte.
		assertThat(PEDIDAS).containsExactly("/events/602");
		assertThat(intentos(602)).isEqualTo(1);
	}

	@Test
	void unNoEncontradoGastaElIntentoYSigueConElResto() {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		conId(602, 3, 4, "2097-11-21T17:00:00Z");
		RESPUESTAS.put("/events/601", new Respuesta(404, "no"));
		RESPUESTAS.put("/lineups/601", ok("esto no es JSON"));

		importar();

		assertThat(PEDIDAS).containsExactly("/events/601", "/lineups/601", "/events/602", "/lineups/602");
		assertThat(intentos(601)).isEqualTo(1);
		assertThat(ultimo(null)).isEqualTo("OK 2/1/0 -");
	}

	@Test
	void unaAlineacionVaciaSeRepiteSolaAlosUnoTresYSieteDiasYNuncaUnQuintoIntento() throws Exception {
		conId(601, 1, 2, "2097-11-22T17:00:00Z");
		RESPUESTAS.put("/lineups/601", ok("{\"homeTeam\":{},\"awayTeam\":{}}"));
		importar();
		assertThat(PEDIDAS).containsExactly("/events/601", "/lineups/601");

		Instant ultimo = INICIO;
		int hechos = 1;
		for (int dias : new int[] { 1, 3, 7 }) {
			PEDIDAS.clear();
			reloj.ahora = ultimo.plus(Duration.ofDays(dias)).minusSeconds(60);
			importar();
			assertThat(PEDIDAS).as("antes de %d días", dias).isEmpty();
			reloj.ahora = ultimo = ultimo.plus(Duration.ofDays(dias));
			importar();
			assertThat(PEDIDAS).containsExactly("/lineups/601");
			assertThat(intentos(601)).isEqualTo(++hechos);
		}

		PEDIDAS.clear();
		reloj.ahora = ultimo.plus(Duration.ofDays(60));
		importar();
		assertThat(PEDIDAS).isEmpty();
		mvc.perform(get("/api/partidos/hl-s01/hl-s02"))
			.andExpect(jsonPath("$.detalle.cronologia.estado").value("disponible"))
			.andExpect(jsonPath("$.detalle.alineaciones.estado").value("no-disponible"))
			.andExpect(jsonPath("$.detalle.alineaciones.local").isEmpty());
	}

	@Test
	void golesQueNoSumanNoSeEnvianYSeVuelvenAPedir() throws Exception {
		jugado(1, 2, "2097-11-22T17:00:00Z", 1, 0);
		fila(601, 1, 2);

		importar();

		mvc.perform(get("/api/partidos/hl-s01/hl-s02"))
			.andExpect(jsonPath("$.detalle.cronologia.estado").value("pendiente"))
			.andExpect(jsonPath("$.detalle.cronologia.eventos").isEmpty())
			.andExpect(jsonPath("$.detalle.consultado").value("2097-12-01T10:00:00Z"));
		PEDIDAS.clear();
		reloj.ahora = INICIO.plus(Duration.ofDays(1));
		importar();
		assertThat(PEDIDAS).containsExactly("/events/601");
	}

	@Test
	void fichaYListasConPosicionesMediaYPartidosSinDatos() throws Exception {
		jugado(1, 2, "2097-09-01T17:00:00Z", 2, 0);
		jugado(3, 1, "2097-09-08T17:00:00Z", 1, 0);
		fila(601, 3, 1);
		// El primer partido no tiene xG: la media sale solo de los que sí.
		jdbc.sql("UPDATE partido SET xg_local = NULL, tiros_local = 10 WHERE temporada = ? AND local_id = 'hl-s01'")
			.params(TEMPORADA)
			.update();
		jdbc.sql("UPDATE partido SET xg_visitante = 0.75, tiros_visitante = 7 WHERE temporada = ? AND local_id = 'hl-s03'")
			.params(TEMPORADA)
			.update();

		mvc.perform(get("/api/partidos/hl-s01/hl-s02"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.liga").value("segunda"))
			.andExpect(jsonPath("$.jornada").isEmpty())
			.andExpect(jsonPath("$.local.posicionAntes").isEmpty())
			.andExpect(jsonPath("$.local.posicionDespues").value(1))
			.andExpect(jsonPath("$.local.media.xg").value(0.75))
			.andExpect(jsonPath("$.local.media.tiros").value(8.5))
			.andExpect(jsonPath("$.local.media.corners").isEmpty())
			.andExpect(jsonPath("$.detalle.fuente").value("Highlightly"))
			.andExpect(jsonPath("$.detalle.consultado").isEmpty())
			.andExpect(jsonPath("$.detalle.cronologia.estado").value("pendiente"));
		// El 1 era primero tras ganar; después de perder, el 3 le alcanza.
		mvc.perform(get("/api/partidos/hl-s03/hl-s01"))
			.andExpect(jsonPath("$.jornada").value(2))
			.andExpect(jsonPath("$.visitante.posicionAntes").value(1))
			.andExpect(jsonPath("$.local.posicionAntes").isEmpty());

		mvc.perform(get("/api/equipos/hl-s01/partidos"))
			.andExpect(jsonPath("$.partidos.length()").value(2))
			.andExpect(jsonPath("$.partidos[0].jornada").isEmpty())
			.andExpect(jsonPath("$.partidos[1].jornada").value(2))
			.andExpect(jsonPath("$.partidos[1].local.equipo.id").value("hl-s03"));
		mvc.perform(get("/api/clasificacion/segunda/partidos")).andExpect(jsonPath("$.partidos.length()").value(2));
		mvc.perform(get("/api/equipos/hl-s09/partidos")).andExpect(jsonPath("$.partidos").isEmpty());

		jdbc.sql("INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio) VALUES (?, 'segunda', 'hl-s04', 'hl-s05', '2098-01-01T12:00:00Z')")
			.params(TEMPORADA)
			.update();
		mvc.perform(get("/api/partidos/hl-s04/hl-s05")).andExpect(status().isNotFound());
		mvc.perform(get("/api/partidos/hl-s02/hl-s01")).andExpect(status().isNotFound());
		mvc.perform(get("/api/partidos/no-existe/hl-s01")).andExpect(status().isNotFound());
		mvc.perform(get("/api/equipos/no-existe/partidos")).andExpect(status().isNotFound());
		mvc.perform(get("/api/clasificacion/tercera/partidos")).andExpect(status().isNotFound());
	}

	private void importar() {
		importador.importarLoQueToque();
	}

	private static long hl(int equipo) {
		return 5_000_100L + equipo;
	}

	private void jugado(int local, int visitante, String inicio, int golesLocal, int golesVisitante) {
		jdbc.sql("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio, goles_local, goles_visitante)
				VALUES (?, 'segunda', ?, ?, cast(? AS timestamptz), ?, ?)
				""")
			.params(TEMPORADA, "hl-s%02d".formatted(local), "hl-s%02d".formatted(visitante), inicio, golesLocal,
					golesVisitante)
			.update();
	}

	private void fila(long id, int local, int visitante) {
		partidos.put(id, new long[] { hl(local), hl(visitante) });
		jdbc.sql("""
				INSERT INTO partido_highlightly (id, temporada, liga, local_id, visitante_id, jornada)
				VALUES (?, ?, 'segunda', ?, ?, 2)
				""").params(id, TEMPORADA, "hl-s%02d".formatted(local), "hl-s%02d".formatted(visitante)).update();
	}

	/** Un 0-0 jugado y con su id ya conocido: no hace falta pedir la lista. */
	private void conId(long id, int local, int visitante, String inicio) {
		jugado(local, visitante, inicio, 0, 0);
		fila(id, local, visitante);
	}

	/** Respuestas que cuadran con un 0-0. */
	private Respuesta buena(String ruta) {
		if (ruta.startsWith("/events/")) {
			long[] equipos = partidos.get(Long.parseLong(ruta.substring("/events/".length())));
			return ok("[{\"team\":{\"id\":%d},\"time\":\"10\",\"type\":\"Yellow Card\",\"player\":\"Jugador\"}]"
				.formatted(equipos[0]));
		}
		if (ruta.startsWith("/lineups/")) {
			long[] equipos = partidos.get(Long.parseLong(ruta.substring("/lineups/".length())));
			return ok("{\"homeTeam\":%s,\"awayTeam\":%s}".formatted(once(equipos[0]), once(equipos[1])));
		}
		return ok(lista(0));
	}

	private static String once(long equipo) {
		List<String> jugadores = new ArrayList<>();
		for (int i = 1; i <= 11; i++) {
			jugadores.add("{\"id\":%d,\"name\":\"Jugador %d\",\"number\":%d}".formatted(equipo * 100 + i, i, i));
		}
		return "{\"id\":%d,\"initialLineup\":[[%s]],\"substitutes\":[]}".formatted(equipo,
				String.join(",", jugadores));
	}

	private static String lista(int total, String... partidos) {
		return "{\"data\":[%s],\"pagination\":{\"totalCount\":%d}}".formatted(String.join(",", partidos), total);
	}

	private static String enLista(long id, String ronda, int local, int visitante) {
		return """
				{"id":%d,"round":"%s","league":{"id":120775,"season":2097},"homeTeam":{"id":%d},"awayTeam":{"id":%d}}
				""".formatted(id, ronda, hl(local), hl(visitante));
	}

	private static Respuesta ok(String cuerpo) {
		return new Respuesta(200, cuerpo);
	}

	private Instant consultado(long id) {
		var fecha = jdbc.sql("SELECT ultimo_intento FROM partido_highlightly WHERE id = ?")
			.params(id)
			.query((rs, n) -> java.util.Optional.ofNullable(rs.getObject(1, java.time.OffsetDateTime.class)))
			.single();
		return fecha.map(java.time.OffsetDateTime::toInstant).orElse(null);
	}

	private int intentos(long id) {
		return jdbc.sql("SELECT intentos FROM partido_highlightly WHERE id = ?").params(id).query(Integer.class).single();
	}

	/** «RESULTADO leídos/nuevos/actualizados motivo» del último intento. */
	private String ultimo(String liga) {
		return jdbc.sql("""
				SELECT resultado || ' ' || leidos || '/' || nuevos || '/' || actualizados || ' ' || coalesce(motivo, '-')
				FROM importacion
				WHERE temporada = ? AND fuente = 'highlightly' AND liga IS NOT DISTINCT FROM cast(? AS text)
				ORDER BY id DESC LIMIT 1
				""").params(TEMPORADA, liga).query(String.class).single();
	}

}
