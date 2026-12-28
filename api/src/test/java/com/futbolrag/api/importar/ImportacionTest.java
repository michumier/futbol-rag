package com.futbolrag.api.importar;

import static com.futbolrag.api.importar.CsvInventado.CABECERA;
import static com.futbolrag.api.importar.CsvInventado.csv;
import static com.futbolrag.api.importar.CsvInventado.fila;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.futbolrag.api.Articulo;
import com.futbolrag.api.futbol.ConsultasFutbol;
import com.futbolrag.api.futbol.NoEncontrado;
import com.futbolrag.api.futbol.Respuestas.PuntoEvolucion;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Contra un Postgres real y fuentes falsas, en una temporada y con equipos inventados para no tocar
 * nada más.
 */
@SpringBootTest(properties = { "futbol.temporada=2098-99", "futbol.seguidos=inv-s01,inv-p01" })
@AutoConfigureMockMvc
@Import(ImportacionTest.RelojConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ImportacionTest {

	private static final String TEMPORADA = "2098-99";

	private static final String SP1 = "/fd/mmz4281/9899/SP1.csv";

	private static final String SP2 = "/fd/mmz4281/9899/SP2.csv";

	private static final Instant INICIO = Instant.parse("2098-12-01T10:00:00Z");

	private record Respuesta(int estado, String cuerpo) {
	}

	private static final Map<String, Respuesta> RESPUESTAS = new ConcurrentHashMap<>();

	private static final List<String> PEDIDAS = new CopyOnWriteArrayList<>();

	private static final List<String> AGENTES = new CopyOnWriteArrayList<>();

	private static final HttpServer SERVIDOR = servidor();

	private static HttpServer servidor() {
		try {
			HttpServer servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			servidor.createContext("/", intercambio -> {
				String ruta = intercambio.getRequestURI().toString();
				PEDIDAS.add(ruta);
				AGENTES.add(intercambio.getRequestHeaders().getFirst("User-Agent"));
				// Una jornada que el test no prepara viene vacía.
				Respuesta porDefecto = ruta.startsWith("/tsdb/eventsround")
						? new Respuesta(200, "{\"events\":null}") : new Respuesta(404, "no");
				Respuesta respuesta = RESPUESTAS.getOrDefault(ruta, porDefecto);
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
		String base = "http://127.0.0.1:" + SERVIDOR.getAddress().getPort();
		registro.add("futbol.football-data-url", () -> base + "/fd");
		registro.add("futbol.thesportsdb-url", () -> base + "/tsdb");
		registro.add("futbol.textos.wikipedia-url", () -> base + "/wiki");
		// Una clave en blanco es como no tenerla: aquí no debe llegar ninguna petición.
		registro.add("futbol.highlightly.url", () -> base + "/hl");
		registro.add("futbol.highlightly.api-key", () -> "   ");
	}

	static final class RelojDePrueba extends Clock {

		Instant ahora = INICIO;

		@Override
		public Instant instant() {
			return ahora;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zona) {
			return this;
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class RelojConfig {

		@Bean
		@Primary
		RelojDePrueba relojDePrueba() {
			return new RelojDePrueba();
		}

	}

	@Autowired
	private Importador importador;

	@Autowired
	private ConsultasFutbol consultas;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private RelojDePrueba reloj;

	@Autowired
	private MockMvc mvc;

	@BeforeAll
	void crearEquiposInventados() {
		for (int i = 1; i <= 20; i++) {
			crearEquipo("p", "P", "primera", i, 900_000 + i);
		}
		for (int i = 1; i <= 22; i++) {
			crearEquipo("s", "S", "segunda", i, 900_100 + i);
		}
	}

	private void crearEquipo(String letra, String mayuscula, String liga, int i, int sportsDb) {
		String id = "inv-%s%02d".formatted(letra, i);
		String nombre = "Inventado %s%02d".formatted(mayuscula, i);
		jdbc.sql("""
				INSERT INTO equipo (id, nombre, nombre_fd, sportsdb_id, highlightly_id) VALUES (?, ?, ?, ?, ?)
				ON CONFLICT DO NOTHING
				""")
			.params(id, nombre, nombre, sportsDb, sportsDb)
			.update();
		jdbc.sql("INSERT INTO equipo_temporada (temporada, liga, equipo_id) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
			.params(TEMPORADA, liga, id)
			.update();
	}

	@BeforeEach
	void limpiar() {
		borrarDatos();
		reloj.ahora = INICIO;
		RESPUESTAS.clear();
		PEDIDAS.clear();
		AGENTES.clear();
		ok(SP1, csv());
		ok(SP2, csv());
		ok("/tsdb/eventsnext.php?id=900101", "{\"events\":null}");
		ok("/tsdb/eventsnext.php?id=900001", "{\"events\":null}");
		ok("/tsdb/lookupteam.php?id=900101", "{\"teams\":null}");
		ok("/tsdb/lookupteam.php?id=900001", "{\"teams\":null}");
	}

	@AfterAll
	void borrarTodo() {
		borrarDatos();
		jdbc.sql("DELETE FROM equipo_temporada WHERE temporada = ?").params(TEMPORADA).update();
		jdbc.sql("DELETE FROM equipo WHERE id LIKE 'inv-%'").update();
		SERVIDOR.stop(0);
	}

	private void borrarDatos() {
		jdbc.sql("DELETE FROM partido WHERE temporada = ?").params(TEMPORADA).update();
		jdbc.sql("DELETE FROM importacion WHERE temporada = ?").params(TEMPORADA).update();
		jdbc.sql("UPDATE equipo SET escudo_url = NULL, estadio = NULL WHERE id LIKE 'inv-%'").update();
	}

	@Test
	void lasMigracionesCarganLaTemporadaCompleta() {
		assertThat(jdbc.sql("""
				SELECT liga || ' ' || count(*) FROM equipo_temporada WHERE temporada = '2026-27'
				GROUP BY liga ORDER BY liga
				""").query(String.class).list()).containsExactly("primera 20", "segunda 22");
	}

	@Test
	void importaSiguiendoRedireccionesYRepetirNoCambiaNada() {
		ok("/fd/otro.csv", csv(p("01/09/2098", 1, 2, 2, 1), p("02/09/2098", 3, 4, 0, 0)));
		RESPUESTAS.put(SP1, new Respuesta(302, "/fd/otro.csv"));
		importar();
		assertThat(ultimo("primera")).isEqualTo("OK 2/2/0");
		assertThat(AGENTES).containsOnly("futbol-rag/0.1 (uso personal)");

		importar();
		assertThat(ultimo("primera")).isEqualTo("OK 2/0/0");
		assertThat(partidos()).hasSize(2);
	}

	@Test
	void unaCorreccionActualizaYUnHuecoNoBorra() {
		String original = p("01/09/2098", 1, 2, 2, 1);
		ok(SP1, csv(original));
		importar();

		// Cambia el xG local y llega vacío el número de tiros local.
		ok(SP1, csv(original.replace(",1.50,0.80,10,", ",1.75,0.80,,")));
		importar();

		assertThat(ultimo("primera")).isEqualTo("OK 1/0/1");
		Map<String, Object> partido = partidos().getFirst();
		assertThat((BigDecimal) partido.get("xg_local")).isEqualByComparingTo("1.75");
		assertThat(((Number) partido.get("tiros_local")).intValue()).isEqualTo(10);
	}

	@Test
	void unFicheroMaloNoTocaNadaYDejaElMotivo() {
		String a = p("01/09/2098", 1, 2, 2, 1);
		String b = p("02/09/2098", 3, 4, 0, 0);
		ok(SP1, csv(a, b));
		importar();
		var antes = partidos();

		String nueva = p("03/09/2098", 5, 6, 1, 0);
		Map<String, String> malos = new LinkedHashMap<>();
		malos.put("<!DOCTYPE html><html></html>", "cabecera");
		malos.put(csv(a, b).replace("HxG", "Otra"), "HxG");
		malos.put(csv(a, b, "SP1,03/09/2098,18:00,Inventado P05"), "fila cortada");
		malos.put(csv(a, b, nueva.replace("SP1", "SP2")), "liga equivocada");
		malos.put(csv(a, b, nueva.replace("Inventado P05", "Inventado S05")), "«Inventado S05»");
		malos.put(csv(a, b, nueva.replace("03/09/2098", "31/02/2098")), "ilegible");
		malos.put(csv(a, b, nueva.replace("18:00", "tarde")), "ilegible");
		malos.put(csv(a, b, nueva.replace("03/09/2098", "03/09/2099")), "futuro");
		malos.put(csv(a, b, nueva.replace(",1,0,H,", ",,0,H,")), "goles vacíos");
		malos.put(csv(a, b, nueva.replace(",1,0,H,", ",-1,0,A,")), "FTHG");
		malos.put(csv(a, b, nueva.replace(",1,0,H,", ",1,0,A,")), "FTR");
		malos.put(csv(a, b, nueva, nueva), "repetido");
		malos.put(csv(a, nueva), "ya tenían resultado");

		malos.forEach((fichero, motivo) -> {
			ok(SP1, fichero);
			importar();
			assertThat(ultimo("primera")).as(motivo).startsWith("RECHAZADA");
			assertThat(motivo("primera")).contains(motivo);
			assertThat(partidos()).as(motivo).isEqualTo(antes);
		});
		assertThat(consultas.clasificacion("primera").datos().aviso()).isNotNull();
		assertThat(consultas.clasificacion("primera").datos().datosHasta()).isEqualTo(LocalDate.of(2098, 9, 2));
	}

	@Test
	void conLaFuenteCaidaSeVeLoUltimoGuardado() {
		ok(SP1, csv(p("01/09/2098", 1, 2, 2, 1)));
		importar();
		Instant comprobado = reloj.ahora;

		RESPUESTAS.put(SP1, new Respuesta(403, "prohibido"));
		importar();

		assertThat(ultimo("primera")).startsWith("ERROR");
		assertThat(motivo("primera")).contains("HTTP 403");
		var tabla = consultas.clasificacion("primera");
		assertThat(tabla.equipos().getFirst().puntos()).isEqualTo(3);
		assertThat(tabla.datos().aviso()).isNotNull();
		assertThat(tabla.datos().ultimaComprobacion()).isEqualTo(comprobado);
		assertThat(tabla.datos().antiguo()).isFalse();

		reloj.ahora = comprobado.plus(Duration.ofHours(37));
		assertThat(consultas.clasificacion("primera").datos().antiguo()).isTrue();
	}

	@Test
	void tocaCadaDoceHorasYTrasUnFalloALasTres() {
		assertThat(importador.toca("football-data", "primera")).isTrue();
		importador.importarLoQueToque();
		assertThat(toca(Duration.ofHours(11))).isFalse();
		assertThat(toca(Duration.ofHours(12))).isTrue();

		RESPUESTAS.remove(SP1);
		reloj.ahora = INICIO.plus(Duration.ofHours(12));
		importador.importarLoQueToque();
		Instant fallo = reloj.ahora;
		reloj.ahora = fallo.plus(Duration.ofHours(2));
		assertThat(importador.toca("football-data", "primera")).isFalse();
		reloj.ahora = fallo.plus(Duration.ofHours(3));
		assertThat(importador.toca("football-data", "primera")).isTrue();
	}

	private boolean toca(Duration despues) {
		reloj.ahora = INICIO.plus(despues);
		return importador.toca("football-data", "primera");
	}

	@Test
	void theSportsDbGuardaEscudosEstadioYProximoSinSalirseDeLaLiga() {
		String proximo = evento("1", "4400", 900101, 900102, "2099-01-03T16:00:00");
		ok("/tsdb/eventsnext.php?id=900101", eventos(proximo));
		ok("/tsdb/eventsnext.php?id=900001",
				eventos(evento("2", "4335", 900001, 900002, "2099-01-03T15:15:00+00:00")));
		ok("/tsdb/eventsround.php?id=4400&r=20&s=2098-2099",
				eventos(proximo, evento("3", "4400", 900103, 900104, "2098-11-30T12:00:00"),
						// otra competición, equipo desconocido y sin hora: se ignoran
						evento("4", "4483", 900105, 900106, "2099-01-04T12:00:00"),
						evento("5", "4400", 900105, 123, "2099-01-04T12:00:00"),
						evento("6", "4400", 900107, 900108, "")));
		ok("/tsdb/eventsround.php?id=4335&r=20&s=2098-2099", "{\"events\":[]}");
		ok("/tsdb/lookupteam.php?id=900101", "{\"teams\":[{\"idTeam\":\"900101\",\"strStadium\":\"Campo Inventado\"}]}");

		importar();

		assertThat(ultimoSportsDb()).startsWith("OK");
		assertThat(PEDIDAS).filteredOn(r -> r.startsWith("/tsdb")).hasSize(6);
		assertThat(partidos()).hasSize(3);
		var ficha = consultas.equipo("inv-s01");
		assertThat(ficha.estadio()).isEqualTo("Campo Inventado");
		assertThat(ficha.equipo().escudo()).isEqualTo("https://ejemplo.test/900101.png");
		assertThat(ficha.posicion()).isNull();
		assertThat(ficha.calendario().proximo().inicio()).isEqualTo(Instant.parse("2099-01-03T16:00:00Z"));
		assertThat(consultas.equipo("inv-s03").calendario().sinResultado()).hasSize(1);
		// El visitante trae un escudo sin https: no se guarda.
		assertThat(consultas.equipo("inv-s02").equipo().escudo()).isNull();
	}

	@Test
	void elCsvCompletaElPartidoAnunciadoYTheSportsDbNoTocaUnoJugado() {
		ok("/tsdb/eventsnext.php?id=900001", eventos(evento("1", "4335", 900001, 900002, "2098-11-30T12:00:00")));
		ok("/tsdb/eventsround.php?id=4335&r=20&s=2098-2099", "{\"events\":null}");
		importar();
		assertThat(partidos()).singleElement().extracting(p -> p.get("goles_local")).isNull();

		ok(SP1, csv(p("30/11/2098", 1, 2, 2, 1)));
		importar();
		assertThat(ultimo("primera")).isEqualTo("OK 1/0/1");
		var jugado = partidos();
		assertThat(jugado).hasSize(1);

		ok("/tsdb/eventsnext.php?id=900001", eventos(evento("1", "4335", 900001, 900002, "2099-03-01T12:00:00")));
		importar();
		assertThat(partidos()).isEqualTo(jugado);
	}

	@Test
	void unLimiteDePeticionesParaLaPasadaSinPararLosResultados() {
		ok(SP1, csv(p("01/09/2098", 1, 2, 2, 1)));
		RESPUESTAS.put("/tsdb/eventsnext.php?id=900101", new Respuesta(429, "error code: 1015"));

		importar();

		assertThat(ultimoSportsDb()).startsWith("ERROR");
		assertThat(PEDIDAS).filteredOn(r -> r.startsWith("/tsdb")).hasSize(1);
		assertThat(ultimo("primera")).isEqualTo("OK 1/1/0");
		assertThat(consultas.equipo("inv-p01").calendario().aviso()).isNotNull();
	}

	@Test
	void textoQueNoEsJsonParaLaPasada() {
		ok("/tsdb/eventsnext.php?id=900101", "error code: 1015");
		importar();
		assertThat(ultimoSportsDb()).startsWith("ERROR");
		assertThat(PEDIDAS).filteredOn(r -> r.startsWith("/tsdb")).hasSize(1);
	}

	@Test
	void sinTodosLosEquiposNoSeImporta() {
		jdbc.sql("DELETE FROM equipo_temporada WHERE temporada = ? AND equipo_id = 'inv-p20'").params(TEMPORADA).update();
		try {
			importar();
			assertThat(ultimo("primera")).startsWith("RECHAZADA");
			assertThat(motivo("primera")).contains("19 equipos");
			assertThat(PEDIDAS).filteredOn(r -> !r.startsWith("/wiki")).isEmpty();
		}
		finally {
			crearEquipo("p", "P", "primera", 20, 900_020);
		}
	}

	@Test
	void fichaYEvolucionConUnPartidoAdelantado() throws Exception {
		// El partido del 12 aparece al final del fichero pero cuenta en su fecha.
		ok(SP1, csv(p("10/09/2098", 1, 2, 2, 0), p("20/09/2098", 3, 1, 1, 1), p("17/09/2098", 4, 3, 0, 1),
				p("12/09/2098", 2, 5, 3, 0)));
		importar();

		// Días intermedios, con un equipo que cambia de puesto: el 10 es último, el 12 segundo.
		assertThat(consultas.evolucion("inv-p02").puntos()).containsExactly(
				new PuntoEvolucion(LocalDate.of(2098, 9, 10), 20, 1, 0),
				new PuntoEvolucion(LocalDate.of(2098, 9, 12), 2, 2, 3),
				new PuntoEvolucion(LocalDate.of(2098, 9, 17), 2, 2, 3),
				new PuntoEvolucion(LocalDate.of(2098, 9, 20), 3, 2, 3));

		var evolucion = consultas.evolucion("inv-p01");
		assertThat(evolucion.puntos()).extracting(PuntoEvolucion::fecha)
			.containsExactly(LocalDate.of(2098, 9, 10), LocalDate.of(2098, 9, 12), LocalDate.of(2098, 9, 17),
					LocalDate.of(2098, 9, 20));
		var fila = consultas.clasificacion("primera")
			.equipos()
			.stream()
			.filter(f -> f.equipo().id().equals("inv-p01"))
			.findFirst()
			.orElseThrow();
		assertThat(evolucion.puntos().getLast().posicion()).isEqualTo(fila.posicion());
		assertThat(evolucion.puntos().getLast().puntos()).isEqualTo(fila.puntos()).isEqualTo(4);

		var ficha = consultas.equipo("inv-p01");
		assertThat(ficha.total().jugados()).isEqualTo(2);
		assertThat(ficha.total().xgFavor()).isEqualByComparingTo("2.30");
		assertThat(ficha.casa().jugados()).isEqualTo(1);
		assertThat(ficha.fuera().empatados()).isEqualTo(1);
		assertThat(ficha.media().xg()).isEqualByComparingTo("1.15");

		assertThatThrownBy(() -> consultas.equipo("inv-z")).isInstanceOf(NoEncontrado.class);
		mvc.perform(get("/api/equipos/inv-p01"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.ultimosPartidos").doesNotExist())
			.andExpect(jsonPath("$.media.tiros").value(9))
			.andExpect(jsonPath("$.datos.datosHasta").value("2098-09-20"))
			.andExpect(jsonPath("$.calendario.proximo").isEmpty());
		mvc.perform(get("/api/equipos/inv-z"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.title").value("No encontrado"));
		mvc.perform(get("/api/equipos/inv-z/evolucion")).andExpect(status().isNotFound());
		mvc.perform(get("/api/clasificacion/tercera")).andExpect(status().isNotFound());
	}

	@Test
	void sinClaveDeHighlightlyNoSePideNiSeAnotaNada() {
		ok(SP1, csv(p("01/09/2098", 1, 2, 2, 1)));
		importar();

		assertThat(PEDIDAS).noneMatch(ruta -> ruta.startsWith("/hl"));
		assertThat(jdbc.sql("SELECT count(*) FROM importacion WHERE temporada = ? AND fuente = 'highlightly'")
			.params(TEMPORADA)
			.query(Integer.class)
			.single()).isZero();
	}

	@Test
	void unFalloAMitadDeLaEscrituraNoDejaNingunPartido() {
		// El xG de la segunda fila pasa la revisión pero no cabe en numeric(4,2).
		ok(SP1, csv(p("01/09/2098", 1, 2, 2, 1), p("02/09/2098", 3, 4, 0, 0).replace(",1.50,", ",99.999,")));

		importar();

		assertThat(partidos()).isEmpty();
		assertThat(ultimo("primera")).isEqualTo("ERROR 2/0/0");
	}

	@Test
	void unaFechaDeAntesDeLaTemporadaSeRechaza() {
		ok(SP1, csv(p("30/06/2098", 1, 2, 2, 1)));
		importar();
		assertThat(ultimo("primera")).startsWith("RECHAZADA");
		assertThat(motivo("primera")).contains("anterior al inicio");

		ok(SP1, csv(p("01/07/2098", 1, 2, 2, 1)));
		importar();
		assertThat(ultimo("primera")).isEqualTo("OK 1/1/0");
	}

	@Test
	void theSportsDbCambiaLaFechaDeUnPartidoSinResultado() {
		String jornada = "/tsdb/eventsround.php?id=4400&r=1&s=2098-2099";
		ok(jornada, eventos(evento("1", "4400", 900103, 900104, "2099-01-03T16:00:00")));
		importar();
		ok(jornada, eventos(evento("1", "4400", 900103, 900104, "2099-01-05T19:00:00")));
		importar();

		assertThat(ultimoSportsDb()).startsWith("OK");
		assertThat(consultas.equipo("inv-s03").calendario().proximo().inicio())
			.isEqualTo(Instant.parse("2099-01-05T19:00:00Z"));
		assertThat(partidos()).hasSize(1);
	}

	@Test
	void unPartidoAplazadoDejaDeSerElProximo() {
		String jornada = "/tsdb/eventsround.php?id=4400&r=1&s=2098-2099";
		String aplazado = evento("1", "4400", 900101, 900102, "2099-01-03T16:00:00");
		ok(jornada, eventos(aplazado,
				// uno ya pasado, otro de otros equipos y otro posterior a lo siguiente: no se tocan
				evento("2", "4400", 900103, 900101, "2098-11-01T12:00:00"),
				evento("3", "4400", 900105, 900106, "2099-01-03T16:00:00"),
				evento("4", "4400", 900101, 900107, "2099-02-01T16:00:00")));
		importar();
		assertThat(partidos()).hasSize(4);

		// Una lista vacía no borra nada.
		ok("/tsdb/eventsnext.php?id=900101", "{\"events\":[]}");
		ok(jornada, "{\"events\":[]}");
		importar();
		assertThat(partidos()).hasSize(4);

		// Lo siguiente es de copa y más tarde; la jornada sigue dando la fecha antigua.
		ok("/tsdb/eventsnext.php?id=900101", eventos(evento("9", "4483", 900101, 555, "2099-01-10T20:00:00")));
		ok(jornada, eventos(aplazado));
		importar();
		assertThat(partidos()).hasSize(3);
		assertThat(consultas.equipo("inv-s01").calendario().proximo().inicio())
			.isEqualTo(Instant.parse("2099-02-01T16:00:00Z"));
		assertThat(consultas.equipo("inv-s02").calendario().proximo()).isNull();

		// Con fecha nueva vuelve a entrar.
		ok(jornada, eventos(evento("1", "4400", 900101, 900102, "2099-01-20T16:00:00")));
		importar();
		assertThat(consultas.equipo("inv-s01").calendario().proximo().inicio())
			.isEqualTo(Instant.parse("2099-01-20T16:00:00Z"));
	}

	@Test
	void sinPartidoDeLigaALaVistaSePideLaJornadaSiguienteALasJugadas() {
		ok(SP1, csv(p("01/09/2098", 1, 2, 2, 1)));
		ok("/tsdb/eventsnext.php?id=900001", eventos(evento("9", "4481", 900001, 555, "2099-01-10T20:00:00")));

		importar();

		assertThat(PEDIDAS).contains("/tsdb/eventsround.php?id=4335&r=2&s=2098-2099",
				"/tsdb/eventsround.php?id=4400&r=1&s=2098-2099");
	}

	@Test
	void laJornadaPedidaNoPasaDeLaUltima() {
		for (int rival = 2; rival <= 20; rival++) {
			String otro = "inv-p%02d".formatted(rival);
			insertarJugado("inv-p01", otro);
			insertarJugado(otro, "inv-p01");
		}

		importar();

		assertThat(PEDIDAS).contains("/tsdb/eventsround.php?id=4335&r=38&s=2098-2099");
	}

	private void insertarJugado(String local, String visitante) {
		jdbc.sql("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio, goles_local, goles_visitante)
				VALUES (?, 'primera', ?, ?, '2098-09-01T12:00:00Z', 0, 0)
				""").params(TEMPORADA, local, visitante).update();
	}

	@Test
	void unJsonSinLaClaveEsperadaParaLaPasada() {
		ok("/tsdb/eventsnext.php?id=900101", "{\"message\":\"algo ha fallado\"}");
		importar();
		assertThat(ultimoSportsDb()).startsWith("ERROR");
		assertThat(PEDIDAS).filteredOn(r -> r.startsWith("/tsdb")).hasSize(1);

		ok("/tsdb/eventsnext.php?id=900101", "{\"events\":null}");
		ok("/tsdb/lookupteam.php?id=900101", "{}");
		importar();
		assertThat(ultimoSportsDb()).startsWith("ERROR");
	}

	private static String rutaDe(Articulo articulo) {
		return "/wiki/w/api.php?action=query&prop=extracts%7Cinfo&explaintext=1&format=json&formatversion=2&titles="
				+ URLEncoder.encode(articulo.titulo(), StandardCharsets.UTF_8);
	}

	private static String pagina(String titulo, long revision, String texto) {
		return "{\"query\":{\"pages\":[{\"title\":\"%s\",\"lastrevid\":%d,\"extract\":\"%s\"}]}}".formatted(titulo,
				revision, texto);
	}

	private List<String> articulos() {
		return jdbc.sql("SELECT id || ' ' || revision FROM articulo ORDER BY id").query(String.class).list();
	}

	@Test
	void losTextosSeGuardanSoloEnterosYCadaSieteDias() {
		jdbc.sql("DELETE FROM articulo").update();
		String largo = "Frase inventada\u200B de prueba. ".repeat(100);
		for (Articulo articulo : Articulo.values()) {
			ok(rutaDe(articulo), pagina(articulo.titulo(), 7, largo));
		}
		importar();
		assertThat(articulos()).hasSize(Articulo.values().length).allMatch(a -> a.endsWith(" 7"));
		assertThat(jdbc.sql("SELECT texto FROM articulo LIMIT 1").query(String.class).single()).doesNotContain("\u200B");
		assertThat(importador.toca("wikipedia", null)).isFalse();
		reloj.ahora = reloj.ahora.plus(Duration.ofDays(6));
		assertThat(importador.toca("wikipedia", null)).isFalse();

		// Vaciado en Wikipedia: se queda el que había, y los de antes sí se actualizan.
		ok(rutaDe(Articulo.OVIEDO), pagina(Articulo.OVIEDO.titulo(), 8, largo));
		ok(rutaDe(Articulo.TARTIERE), pagina(Articulo.TARTIERE.titulo(), 8, "Nada."));
		reloj.ahora = reloj.ahora.plus(Duration.ofDays(1));
		importador.importarLoQueToque();
		assertThat(articulos()).contains("OVIEDO 8", "TARTIERE 7");
		assertThat(jdbc.sql("SELECT resultado FROM importacion WHERE fuente = 'wikipedia' ORDER BY id DESC LIMIT 1")
			.query(String.class)
			.single()).isEqualTo("RECHAZADA");
		jdbc.sql("DELETE FROM articulo").update();
	}

	private void importar() {
		reloj.ahora = reloj.ahora.plus(Duration.ofHours(13));
		importador.importarLoQueToque();
	}

	private static String p(String fecha, int local, int visitante, int gl, int gv) {
		return fila("SP1", fecha, "18:00", "Inventado P%02d".formatted(local), "Inventado P%02d".formatted(visitante),
				gl, gv);
	}

	private static void ok(String ruta, String cuerpo) {
		RESPUESTAS.put(ruta, new Respuesta(200, cuerpo));
	}

	private static String eventos(String... eventos) {
		return "{\"events\":[" + String.join(",", eventos) + "]}";
	}

	private static String evento(String id, String liga, int local, int visitante, String hora) {
		return """
				{"idEvent":"%s","idLeague":"%s","intRound":"20","idHomeTeam":"%d","idAwayTeam":"%d",
				 "strTimestamp":"%s","strHomeTeamBadge":"https://ejemplo.test/%d.png",
				 "strAwayTeamBadge":"http://ejemplo.test/sin-https.png","intHomeScore":"9"}
				""".formatted(id, liga, local, visitante, hora, local);
	}

	private List<Map<String, Object>> partidos() {
		return new ArrayList<>(jdbc.sql("SELECT * FROM partido WHERE temporada = ? ORDER BY id")
			.params(TEMPORADA)
			.query()
			.listOfRows());
	}

	/** «RESULTADO leídos/nuevos/actualizados» del último intento. */
	private String ultimo(String liga) {
		return jdbc.sql("""
				SELECT resultado || ' ' || leidos || '/' || nuevos || '/' || actualizados FROM importacion
				WHERE temporada = ? AND liga = ? ORDER BY id DESC LIMIT 1
				""").params(TEMPORADA, liga).query(String.class).single();
	}

	private String motivo(String liga) {
		return jdbc.sql("SELECT motivo FROM importacion WHERE temporada = ? AND liga = ? ORDER BY id DESC LIMIT 1")
			.params(TEMPORADA, liga)
			.query(String.class)
			.single();
	}

	private String ultimoSportsDb() {
		return jdbc.sql("""
				SELECT resultado FROM importacion WHERE temporada = ? AND fuente = 'thesportsdb' ORDER BY id DESC LIMIT 1
				""").params(TEMPORADA).query(String.class).single();
	}

}
