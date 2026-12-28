package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.AjustesTextos;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.futbol.ConsultasFutbol;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * El chat entero contra un Postgres real y un modelo falso, en una temporada con equipos y partidos
 * inventados. Las cifras son raras a propósito: así se ve si alguna se le escapa al modelo.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		"futbol.temporada=2096-97", "futbol.chat.api-key=falsa", "futbol.chat.modelo=principal",
		"futbol.chat.reserva=reserva", "futbol.chat.espera-elegir=1s", "futbol.chat.espera-frase=1s",
		"futbol.chat.espera-total=3s", "futbol.chat.latido=200ms" })
@Import(ChatTest.Falso.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatTest {

	private static final String TEMPORADA = "2096-97";

	@TestConfiguration(proxyBeanMethods = false)
	static class Falso {

		@Bean
		@Primary
		ModeloFalso modeloFalso() {
			return new ModeloFalso();
		}

	}

	private record Evento(String nombre, JsonNode datos) {
	}

	private record Respuesta(int estado, String cuerpo, HttpResponse<String> http) {

		List<Evento> eventos() {
			List<Evento> eventos = new ArrayList<>();
			for (String bloque : cuerpo.split("\n\n")) {
				String nombre = null;
				JsonNode datos = null;
				for (String linea : bloque.split("\n")) {
					if (linea.startsWith("event:")) {
						nombre = linea.substring(6).strip();
					}
					else if (linea.startsWith("data:")) {
						datos = JSON.readTree(linea.substring(5));
					}
				}
				if (nombre != null) {
					eventos.add(new Evento(nombre, datos));
				}
			}
			return eventos;
		}

		List<String> nombres() {
			return eventos().stream().map(Evento::nombre).toList();
		}

		JsonNode evento(String nombre) {
			return eventos().stream().filter(e -> e.nombre().equals(nombre)).findFirst().orElseThrow().datos();
		}

		String texto() {
			return String.join(" ",
					eventos().stream()
						.filter(e -> e.nombre().equals("texto"))
						.map(e -> e.datos().path("texto").stringValue())
						.toList());
		}

		String resultado() {
			return evento("fin").path("resultado").stringValue();
		}

		String codigo() {
			return evento("error").path("codigo").stringValue();
		}

	}

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@LocalServerPort
	private int puerto;

	@Autowired
	private ModeloFalso modelo;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private Ajustes ajustes;

	@Autowired
	private Herramientas herramientas;

	@Autowired
	private Textos textos;

	@Autowired
	private ModeloLocal modeloLocal;

	@Autowired
	private AjustesTextos ajustesTextos;

	@MockitoSpyBean
	private ConsultasFutbol consultas;

	private final HttpClient http = HttpClient.newHttpClient();

	@BeforeAll
	void crearDatosInventados() {
		for (String tabla : List.of("partido_highlightly", "partido", "equipo_temporada")) {
			jdbc.sql("DELETE FROM " + tabla + " WHERE temporada = ?").params(TEMPORADA).update();
		}
		equipo("ch-alfa", "Real Alfa", "segunda", 9_300_001);
		equipo("ch-beta", "Real Beta", "segunda", 9_300_002);
		equipo("ch-gamma", "Gamma Deportiva", "primera", 9_300_003);
		equipo("ch-delta", "Delta", "primera", 9_300_004);
		jdbc.sql("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio, goles_local, goles_visitante,
				    goles_descanso_local, goles_descanso_visitante, xg_local, xg_visitante, tiros_local, tiros_visitante,
				    tiros_puerta_local, tiros_puerta_visitante, faltas_local, faltas_visitante, corners_local,
				    corners_visitante, amarillas_local, amarillas_visitante, rojas_local, rojas_visitante)
				VALUES (?, 'segunda', 'ch-alfa', 'ch-beta', '2096-09-13T16:00:00Z', 7, 4, 5, 3, 6.31, 2.87, 29, 23, 17, 13,
				    31, 37, 19, 11, 8, 9, 6, 5)
				""").params(TEMPORADA).update();
		jdbc.sql("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio)
				VALUES (?, 'segunda', 'ch-beta', 'ch-alfa', '2097-03-21T18:45:00Z')
				""").params(TEMPORADA).update();
		jdbc.sql("""
				INSERT INTO partido_highlightly (id, temporada, liga, local_id, visitante_id, jornada, eventos, alineacion)
				VALUES (9100001, ?, 'segunda', 'ch-alfa', 'ch-beta', 2, cast(? AS jsonb), cast(? AS jsonb))
				""").params(TEMPORADA, eventos(), alineaciones()).update();
	}

	private void equipo(String id, String nombre, String liga, int numero) {
		jdbc.sql("""
				INSERT INTO equipo (id, nombre, nombre_fd, sportsdb_id, highlightly_id) VALUES (?, ?, ?, ?, ?)
				ON CONFLICT DO NOTHING
				""").params(id, nombre, nombre, numero, numero).update();
		jdbc.sql("INSERT INTO equipo_temporada (temporada, liga, equipo_id) VALUES (?, ?, ?)")
			.params(TEMPORADA, liga, id)
			.update();
	}

	private static String eventos() {
		List<String> goles = new ArrayList<>();
		for (int i = 0; i < 11; i++) {
			goles.add("{\"team\":{\"id\":%d},\"time\":\"%d\",\"type\":\"Goal\",\"player\":\"Zutanito Goleador\"}"
				.formatted(i < 7 ? 9_300_001 : 9_300_002, 41 + i));
		}
		return "[" + String.join(",", goles) + "]";
	}

	private static String alineaciones() {
		return "{\"homeTeam\":%s,\"awayTeam\":%s}".formatted(once(9_300_001), once(9_300_002));
	}

	private static String once(int equipo) {
		List<String> jugadores = new ArrayList<>();
		for (int i = 1; i <= 11; i++) {
			jugadores.add("{\"id\":%d,\"name\":\"Menganito Titular\",\"number\":%d}".formatted(equipo * 100 + i, i));
		}
		return "{\"id\":%d,\"initialLineup\":[[%s]],\"substitutes\":[{\"name\":\"Perengano Suplente\"}]}"
			.formatted(equipo, String.join(",", jugadores));
	}

	@BeforeEach
	void limpiar() {
		modelo.limpiar();
		reset(consultas);
	}

	// Ayudas

	private static Modelo.Pedida pedida(String herramienta, String... pares) {
		Map<String, String> parametros = new java.util.LinkedHashMap<>();
		for (int i = 0; i < pares.length; i += 2) {
			parametros.put(pares[i], pares[i + 1]);
		}
		return new Modelo.Pedida(herramienta, JSON.writeValueAsString(parametros));
	}

	private void elige(Modelo.Pedida... pedidas) {
		modelo.elecciones.add(Mono.just(List.of(pedidas)));
	}

	private void eligeGoles() {
		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "casa", "datos", "goles_favor"));
	}

	private static Mono<List<Modelo.Pedida>> falla(String codigo) {
		return Mono.error(new FalloModelo(codigo, "de prueba"));
	}

	private void redacta(String... trozos) {
		modelo.redacciones.add(e -> Flux.just(trozos));
	}

	private static String cuerpo(String pregunta, String equipo, Object historial) {
		Map<String, Object> peticion = new java.util.LinkedHashMap<>();
		peticion.put("pregunta", pregunta);
		peticion.put("equipo", equipo);
		peticion.put("historial", historial);
		return JSON.writeValueAsString(peticion);
	}

	private HttpRequest peticion(String cuerpo) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + "/api/chat"))
			.header("Content-Type", "application/json")
			.timeout(Duration.ofSeconds(20))
			.POST(HttpRequest.BodyPublishers.ofString(cuerpo))
			.build();
	}

	private Respuesta enviar(String cuerpo) {
		try {
			var respuesta = http.send(peticion(cuerpo), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			return new Respuesta(respuesta.statusCode(), respuesta.body(), respuesta);
		}
		catch (IOException | InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private Respuesta preguntar(String pregunta) {
		return enviar(cuerpo(pregunta, null, List.of()));
	}

	private Respuesta goles() {
		return preguntar("¿Cuántos goles lleva el Real Alfa en casa?");
	}

	// El camino normal

	@Test
	void respondeConLasCifrasPuestasPorNosotros() {
		eligeGoles();
		redacta("El Real Alfa lleva {ch-alfa.casa.gol", "es_favor} en casa. Muy bien.");

		Respuesta r = goles();

		assertThat(r.estado()).isEqualTo(200);
		assertThat(r.http().headers().firstValue("X-Accel-Buffering")).contains("no");
		assertThat(r.http().headers().firstValue("Content-Type")).hasValueSatisfying(
				t -> assertThat(t).startsWith("text/event-stream"));
		assertThat(r.nombres()).containsExactly("buscando", "fuentes", "texto", "texto", "fin");
		assertThat(r.evento("buscando").path("titulos").get(0).stringValue()).isEqualTo("Real Alfa · cifras en casa");
		JsonNode consulta = r.evento("fuentes").path("consultas").get(0);
		assertThat(consulta.path("parametros").path("equipo").stringValue()).isEqualTo("ch-alfa");
		assertThat(consulta.path("temporada").stringValue()).isEqualTo(TEMPORADA);
		assertThat(consulta.path("enlace").path("ruta").stringValue()).isEqualTo("/liga/segunda");
		assertThat(consulta.path("origenes").get(0).path("datosHasta").stringValue()).isEqualTo("2096-09-13");
		assertThat(r.texto()).isEqualTo("El Real Alfa lleva 7 goles en casa. Muy bien.");
		assertThat(r.resultado()).isEqualTo("respondida");
		assertThat(r.evento("fin").path("modelo").stringValue()).isEqualTo("principal");
		assertThat(modelo.declaradas).extracting(Modelo.Herramienta::nombre)
			.containsExactly("clasificacion", "cifras_equipo", "evolucion", "distancia", "racha", "goleadores",
					"partidos_equipo", "ficha_partido", "comparar", "conversar");
	}

	/** Lo más importante: en las seis herramientas, al modelo no le llega ninguna cifra, fecha ni jugador. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "clasificacion|liga|segunda|||", "cifras_equipo|equipo|Real Alfa|ambito|total|",
			"cifras_equipo|equipo|Real Alfa|ambito|casa_y_fuera|", "evolucion|equipo|Real Alfa|||",
			"distancia|equipo|Real Alfa|||", "distancia|equipo|Real Beta|respecto_a|lider|", "racha|equipo|Real Alfa|||",
			"racha|equipo|Real Alfa|que|sin_perder|", "goleadores|equipo|Real Alfa|||",
			"partidos_equipo|equipo|Real Alfa|cuales|ultimos|", "partidos_equipo|equipo|Real Alfa|cuales|proximo|",
			"ficha_partido|equipo|Real Alfa|detalle|resumen|", "ficha_partido|equipo|Real Alfa|detalle|goles|",
			"ficha_partido|equipo|Real Alfa|detalle|alineaciones|",
			"comparar|equipo_a|Real Alfa|equipo_b|Real Beta|", "comparar|equipo_a|Real Alfa|equipo_b|Gamma Deportiva|" })
	void alModeloNoLeLlegaNingunaCifraNiJugador(String herramienta, String k1, String v1, String k2, String v2) {
		// El calendario es de TheSportsDB: sin una comprobación guardada se marca como antiguo, y da igual.
		elige(k2 == null ? pedida(herramienta, k1, v1) : pedida(herramienta, k1, v1, k2, v2));

		Respuesta r = preguntar("comparar".equals(herramienta) ? "¿Qué tal el " + v1 + " contra el " + v2 + "?"
				: "¿Qué tal el " + v1 + "?");

		assertThat(r.resultado()).isEqualTo("respondida");
		if (herramienta.equals("goleadores")) {
			assertThat(modelo.redactadas).isEmpty();
			assertThat(r.texto()).startsWith("El máximo goleador del Real Alfa es Zutanito Goleador, con 7 goles.");
			return;
		}
		// Goleadores y alineaciones no llegan al modelo: la frase es nuestra.
		if ("goles".equals(v2) || "alineaciones".equals(v2)) {
			assertThat(modelo.redactadas).isEmpty();
			assertThat(r.texto()).startsWith("El Real Alfa y el Real Beta quedaron 7-4 el 13 de septiembre de 2096.");
			return;
		}
		assertThat(modelo.redactadas).hasSize(1);
		String enviado = modelo.redactadas.get(0).usuario();
		// Los huecos llevan el orden en la clave (puesto_1, partido_1), nunca el valor.
		String sinHuecos = enviado.replaceAll("\\{(ch-|ficha\\.|segunda\\.)[a-z0-9_.-]+\\}", "");
		assertThat(sinHuecos).doesNotContainPattern("\\d")
			.doesNotContain("{", "}", "Zutanito", "Menganito", "Perengano", "septiembre", "marzo");
		assertThat(modelo.elegidas.get(0).usuario()).doesNotContainPattern("\\d");
		assertThat(modelo.redactadas.get(0).sistema()).doesNotContain("Alfa", "Zutanito");

		// Y la persona sí los ve: la consulta no estaba vacía.
		String visto = r.evento("fuentes").toString() + r.texto();
		assertThat(Pattern.compile("\\d").matcher(r.evento("fuentes").path("consultas").get(0).path("datos").toString())
			.find() || visto.contains("Menganito")).isTrue();
		assertThat(r.texto()).doesNotContain("{");
	}

	@Test
	void losDatosDeCadaHerramientaVanParaLaPersona() {
		elige(pedida("ficha_partido", "equipo", "Real Alfa", "detalle", "goles"));
		Respuesta goles = preguntar("¿Quién marcó en el último del Real Alfa?");
		JsonNode consulta = goles.evento("fuentes").path("consultas").get(0);
		assertThat(consulta.path("titulo").stringValue()).isEqualTo("Real Alfa - Real Beta · 13 de septiembre de 2096");
		assertThat(consulta.path("abierta").asBoolean()).isTrue();
		assertThat(consulta.path("datos").toString()).contains("7-4", "Zutanito Goleador", "Minuto 41");
		assertThat(consulta.path("origenes")).hasSize(2);
		assertThat(consulta.path("enlace").path("ruta").stringValue())
			.isEqualTo("/liga/segunda/partido/ch-alfa/ch-beta");

		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total"));
		assertThat(preguntar("Cifras del Real Alfa").evento("fuentes").toString()).contains("\"1.º\"", "3 puntos",
				"7 goles", "4 goles", "1 partido", "6,31 goles esperados", "29,00 tiros", "19,00 córners");

		elige(pedida("partidos_equipo", "equipo", "Real Alfa", "cuales", "proximo"));
		assertThat(preguntar("Próximo del Real Alfa").evento("fuentes").toString())
			.contains("Fuera contra Real Beta", "21 de marzo de 2097 a las 19:45", "TheSportsDB");

		elige(pedida("comparar", "equipo_a", "Real Alfa", "equipo_b", "Gamma Deportiva"));
		assertThat(preguntar("Compara Real Alfa y Gamma Deportiva").evento("fuentes").toString())
			.contains("juegan en ligas distintas");
		assertThat(modelo.redactadas.getLast().usuario()).contains(".comparacion.puntos}").doesNotContain("más puntos");

		elige(pedida("clasificacion", "liga", "segunda"));
		assertThat(preguntar("¿Quién va líder en Segunda?").evento("fuentes").toString())
			.contains("1.º · 3 puntos · 1 partido · 7 goles a favor · 4 goles en contra · a 0 puntos del líder",
					"a 3 puntos del líder");
	}

	@Test
	void loQueNoHayNoSeInventa() {
		elige(pedida("ficha_partido", "equipo", "Real Alfa", "sede", "fuera", "detalle", "resumen"));

		Respuesta r = preguntar("¿Cómo quedó el Real Alfa fuera?");

		assertThat(r.nombres()).containsExactly("buscando", "texto", "fin");
		assertThat(r.texto()).isEqualTo(Chat.SIN_PARTIDO);
		assertThat(r.resultado()).isEqualTo("sin-datos");
		assertThat(modelo.redactadas).isEmpty();
	}

	@Test
	void sinHerramientaLaFraseEsNuestra() {
		Respuesta r = preguntar("Escribe un poema sobre el mar");

		assertThat(r.nombres()).containsExactly("texto", "fin");
		assertThat(r.texto()).isEqualTo(Chat.NO_LO_SE);
		assertThat(r.resultado()).isEqualTo("sin-datos");
		assertThat(modelo.redactadas).isEmpty();
	}

	// Nombres

	@Test
	void elModeloNoPuedeAdivinarCualEsElReal() {
		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total"));

		Respuesta r = preguntar("¿Cuántos puntos lleva el Real?");

		assertThat(r.nombres()).containsExactly("texto", "fin");
		assertThat(r.texto()).isEqualTo(Chat.VARIOS_EQUIPOS);
		assertThat(r.resultado()).isEqualTo("aclarar");
		assertThat(r.evento("fin").path("opciones").toString()).isEqualTo("[\"Real Alfa\",\"Real Beta\"]");
	}

	@Test
	void sinEquipoEnLaPreguntaHaceFaltaLaPaginaOElHistorial() {
		var total = pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total");
		elige(total);
		Respuesta sinNada = preguntar("¿Cuántos partidos ha ganado?");
		assertThat(sinNada.texto()).isEqualTo(Chat.QUE_EQUIPO);
		assertThat(sinNada.resultado()).isEqualTo("aclarar");

		elige(total);
		assertThat(enviar(cuerpo("¿Cuántos partidos ha ganado?", "ch-alfa", List.of())).resultado())
			.isEqualTo("respondida");

		elige(total);
		var historial = List.of(Map.of("pregunta", "¿Puntos del Real Alfa?", "consultas", List.of(
				Map.of("herramienta", "cifras_equipo", "parametros", Map.of("equipo", "ch-alfa", "ambito", "casa")))));
		assertThat(enviar(cuerpo("¿Y fuera?", null, historial)).resultado()).isEqualTo("respondida");
		assertThat(modelo.elegidas.getLast().usuario())
			.contains("«¿Puntos del Real Alfa?» → cifras_equipo(", "equipo=Real Alfa");

		elige(pedida("cifras_equipo", "ambito", "total"));
		assertThat(preguntar("¿Cuántos puntos?").texto()).isEqualTo(Chat.QUE_EQUIPO);

		elige(pedida("cifras_equipo", "equipo", "Manchester City", "ambito", "total"));
		Respuesta fuera = preguntar("Puntos del Manchester City");
		assertThat(fuera.texto()).isEqualTo(Chat.SIN_EQUIPO);
		assertThat(fuera.resultado()).isEqualTo("sin-datos");
	}

	// La reserva

	@ParameterizedTest
	@ValueSource(strings = { "cuota", "tiempo", "modelo-no-disponible" })
	void siElPrimeroFallaContestaLaReserva(String codigo) {
		modelo.elecciones.add(falla(codigo));
		eligeGoles();

		Respuesta r = goles();

		assertThat(r.resultado()).isEqualTo("respondida");
		assertThat(r.evento("fin").path("modelo").stringValue()).isEqualTo("reserva");
		assertThat(modelo.elegidas).extracting(Modelo.Entrada::modelo).containsExactly("principal", "reserva");
		assertThat(modelo.redactadas).extracting(Modelo.Entrada::modelo).containsExactly("reserva");
	}

	@ParameterizedTest
	@CsvSource({ "cuota,cuota,cuota", "tiempo,tiempo,tiempo", "modelo-no-disponible,modelo-no-disponible,modelo-no-disponible",
			"cuota,modelo-no-disponible,cuota", "modelo-no-disponible,cuota,cuota", "tiempo,modelo-no-disponible,tiempo",
			"tiempo,cuota,cuota" })
	void siFallanLosDosSeDiceElMotivo(String primero, String segundo, String codigo) {
		modelo.elecciones.add(falla(primero));
		modelo.elecciones.add(falla(segundo));

		Respuesta r = goles();

		assertThat(r.nombres()).containsExactly("error");
		assertThat(r.codigo()).isEqualTo(codigo);
		assertThat(r.evento("error").path("mensaje").stringValue()).isNotBlank();
	}

	@Test
	void conLaClaveRechazadaNoSePruebaLaReserva() {
		modelo.elecciones.add(falla("clave-rechazada"));

		Respuesta r = goles();

		assertThat(r.codigo()).isEqualTo("clave-rechazada");
		assertThat(modelo.elegidas).hasSize(1);
	}

	@Test
	void unModeloMudoSeCortaPorTiempo() {
		modelo.elecciones.add(Mono.never());
		modelo.elecciones.add(Mono.never());

		assertThat(goles().codigo()).isEqualTo("tiempo");
		assertThat(modelo.elegidas).hasSize(2);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "borrar_todo|{}", "cifras_equipo|{\"equipo\":\"Real Alfa\",\"ambito\":\"luna\"}",
			"cifras_equipo|{\"equipo\":\"Real Alfa\"}", "cifras_equipo|{\"equipo\":\"Real Alfa\",\"ambito\":\"casa\",\"sql\":\"x\"}",
			"clasificacion|no es json" })
	void unaPeticionQueNoValeNoSeEjecuta(String herramienta, String argumentos) {
		modelo.elecciones.add(Mono.just(List.of(new Modelo.Pedida(herramienta, argumentos))));
		modelo.elecciones.add(Mono.just(List.of(new Modelo.Pedida(herramienta, argumentos))));

		assertThat(goles().codigo()).isEqualTo("modelo-no-disponible");
		assertThat(modelo.elegidas).hasSize(2);
	}

	@Test
	void comoMuchoTresConsultas() {
		var liga = pedida("clasificacion", "liga", "segunda");
		elige(liga, pedida("clasificacion", "liga", "primera"), pedida("evolucion", "equipo", "Real Alfa"),
				new Modelo.Pedida("borrar_todo", "{}"));

		assertThat(preguntar("Todo sobre el Real Alfa").evento("fuentes").path("consultas")).hasSize(3);
	}

	@Test
	void unaPrimeraFraseConNumeroPasaALaReserva() {
		eligeGoles();
		redacta("Lleva 99 goles.");
		redacta("El Real Alfa lleva {ch-alfa.casa.goles_favor}.");

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("El Real Alfa lleva 7 goles.");
		assertThat(r.resultado()).isEqualTo("respondida");
		assertThat(modelo.redactadas).extracting(Modelo.Entrada::modelo).containsExactly("principal", "reserva");
		assertThat(r.cuerpo()).doesNotContain("99 goles");
	}

	@Test
	void siNingunoRedactaQuedanLosDatos() {
		eligeGoles();
		redacta("Lleva tres goles.");
		modelo.redacciones.add(e -> Flux.error(new FalloModelo("cuota", "de prueba")));

		Respuesta r = goles();

		assertThat(r.nombres()).containsExactly("buscando", "fuentes", "fin");
		assertThat(r.resultado()).isEqualTo("solo-datos");
	}

	@Test
	void conTextoYaEnseñadoSeCorta() {
		eligeGoles();
		redacta("El Real Alfa va bien. ", "Lleva 99 goles. ", "Y esto ya no sale.");

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("El Real Alfa va bien.");
		assertThat(r.resultado()).isEqualTo("cortada");
		assertThat(modelo.redactadas).hasSize(1);
	}

	@Test
	void conUnDatoYaEnseñadoLaFraseMalaSoloSeCalla() {
		eligeGoles();
		redacta("El Real Alfa lleva {ch-alfa.casa.goles_favor} en casa. ", "Lleva 99 más. ");

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("El Real Alfa lleva 7 goles en casa.");
		assertThat(r.resultado()).isEqualTo("respondida");
	}

	@Test
	void unFalloAMediasTambienCortaYNoUsaLaReserva() {
		eligeGoles();
		modelo.redacciones.add(e -> Flux.concat(Flux.just("Todo bien. "),
				Flux.error(new FalloModelo("modelo-no-disponible", "de prueba"))));

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("Todo bien.");
		assertThat(r.resultado()).isEqualTo("cortada");
		assertThat(modelo.redactadas).hasSize(1);
	}

	@Test
	void alRedactarLaClaveRechazadaNoEsUnError() {
		eligeGoles();
		modelo.redacciones.add(e -> Flux.error(new FalloModelo("clave-rechazada", "de prueba")));

		assertThat(goles().resultado()).isEqualTo("solo-datos");
		assertThat(modelo.redactadas).hasSize(1);
	}

	@Test
	void sinPrimeraFraseATiempoSeQuedaEnLosDatos() {
		eligeGoles();
		modelo.redacciones.add(e -> Flux.never());
		modelo.redacciones.add(e -> Flux.never());

		assertThat(goles().resultado()).isEqualTo("solo-datos");
		assertThat(modelo.redactadas).hasSize(2);
	}

	@Test
	void alAcabarElTiempoTotalLoEnseñadoSeQueda() {
		eligeGoles();
		modelo.redacciones.add(e -> Flux.concat(Flux.just("Todo bien. "), Flux.never()));

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("Todo bien.");
		assertThat(r.resultado()).isEqualTo("cortada");
	}

	@Test
	void comoMuchoCincoFrasesYSetecientosCaracteres() {
		eligeGoles();
		redacta("Sí. Sí. Sí. Sí. Sí. Sí. Sí.");
		Respuesta cinco = goles();
		assertThat(cinco.texto()).isEqualTo("Sí. Sí. Sí. Sí. Sí.");
		assertThat(cinco.resultado()).isEqualTo("respondida");

		eligeGoles();
		String larga = "A" + "a".repeat(398) + ". ";
		redacta(larga, larga);
		Respuesta cortada = goles();
		assertThat(cortada.texto()).hasSize(400);
		assertThat(cortada.resultado()).isEqualTo("respondida");
	}

	// Lo que no entra

	@Test
	void elHistorialYLosTextosSeComprueban() {
		var consulta = Map.of("herramienta", "cifras_equipo", "parametros", Map.of("equipo", "ch-alfa", "ambito", "casa"));
		for (Object mala : List.of(Map.of("herramienta", "borrar_todo", "parametros", Map.of()),
				Map.of("herramienta", "cifras_equipo", "parametros", Map.of("equipo", "no-existe", "ambito", "casa")),
				Map.of("herramienta", "cifras_equipo", "parametros", Map.of("ambito", "casa")),
				Map.of("herramienta", "clasificacion", "parametros", Map.of("liga", "tercera")))) {
			Respuesta r = enviar(cuerpo("¿Y?", null, List.of(Map.of("pregunta", "a", "consultas", List.of(mala)))));
			assertThat(r.estado()).isEqualTo(400);
			assertThat(r.cuerpo()).contains("\"title\":\"Pregunta no válida\"", "\"detail\"");
		}
		var turno = Map.of("pregunta", "a", "consultas", List.of(consulta));
		assertThat(enviar(cuerpo("a", null, List.of(turno, turno, turno, turno, turno))).estado()).isEqualTo(400);
		assertThat(enviar(cuerpo("a", "no-existe", List.of())).estado()).isEqualTo(400);
		assertThat(enviar(cuerpo("a".repeat(301), null, List.of())).estado()).isEqualTo(400);
		assertThat(enviar(cuerpo("   ", null, List.of())).estado()).isEqualTo(400);
		assertThat(enviar(cuerpo("a", null, null)).estado()).isEqualTo(400);
		assertThat(enviar(cuerpo("  " + "a".repeat(300) + "  ", null, List.of())).estado()).isEqualTo(200);
		// Las malas no gastan plaza: sigue habiendo sitio.
		assertThat(preguntar("a").estado()).isEqualTo(200);
	}

	@Test
	void soloAceptaJson() throws Exception {
		var peticion = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + "/api/chat"))
			.header("Content-Type", "text/plain")
			.POST(HttpRequest.BodyPublishers.ofString(cuerpo("a", null, List.of())))
			.build();

		assertThat(http.send(peticion, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(415);
		assertThat(modelo.elegidas).isEmpty();
	}

	@Test
	void laTerceraALaVezRecibeUn429() throws Exception {
		modelo.elecciones.add(Mono.never());
		modelo.elecciones.add(Mono.never());
		modelo.elecciones.add(Mono.never());
		modelo.elecciones.add(Mono.never());
		String cuerpo = cuerpo("a", null, List.of());
		List<CompletableFuture<HttpResponse<String>>> dos = List.of(
				http.sendAsync(peticion(cuerpo), HttpResponse.BodyHandlers.ofString()),
				http.sendAsync(peticion(cuerpo), HttpResponse.BodyHandlers.ofString()));
		esperar(() -> modelo.elegidas.size() == 2);

		Respuesta tercera = enviar(cuerpo);

		assertThat(tercera.estado()).isEqualTo(429);
		assertThat(tercera.cuerpo()).contains("Chat ocupado");
		for (var respuesta : dos) {
			assertThat(respuesta.get().body()).contains("event:error");
		}
		// Terminadas las dos, vuelve a haber sitio.
		modelo.elecciones.clear();
		assertThat(enviar(cuerpo).estado()).isEqualTo(200);
	}

	@Test
	void alCerrarElClienteSeCancelaElModeloYSeLiberaLaPlaza() throws Exception {
		CopyOnWriteArrayList<AtomicBoolean> canceladas = new CopyOnWriteArrayList<>();
		for (int i = 0; i < 2; i++) {
			AtomicBoolean cancelada = new AtomicBoolean();
			canceladas.add(cancelada);
			modelo.elecciones.add(Mono.<List<Modelo.Pedida>>never().doOnCancel(() -> cancelada.set(true)));
		}
		// Con más tiempo que la prueba: si se cancela es por el cierre, no por el límite de 1 s.
		long empezado = System.nanoTime();
		List<Socket> clientes = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			clientes.add(abrir(cuerpo("a", null, List.of())));
		}
		esperar(() -> modelo.elegidas.size() == 2);
		for (Socket cliente : clientes) {
			cliente.setSoLinger(true, 0);
			cliente.close();
		}

		esperar(() -> canceladas.stream().allMatch(AtomicBoolean::get));

		assertThat(Duration.ofNanos(System.nanoTime() - empezado)).isLessThan(Duration.ofMillis(900));
		assertThat(modelo.elegidas).hasSize(2); // ni siquiera se prueba la reserva
		assertThat(preguntar("a").estado()).isEqualTo(200);
	}

	/** Manda la pregunta y lee hasta la cabecera, para saber que está en marcha. */
	private Socket abrir(String cuerpo) throws IOException {
		Socket socket = new Socket("127.0.0.1", puerto);
		byte[] datos = cuerpo.getBytes(StandardCharsets.UTF_8);
		socket.getOutputStream()
			.write(("POST /api/chat HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nContent-Length: "
					+ datos.length + "\r\n\r\n")
				.getBytes(StandardCharsets.UTF_8));
		socket.getOutputStream().write(datos);
		BufferedReader lector = new BufferedReader(new InputStreamReader(socket.getInputStream()));
		assertThat(lector.readLine()).contains("200");
		return socket;
	}

	private static void esperar(java.util.function.BooleanSupplier condicion) throws InterruptedException {
		for (int i = 0; i < 200 && !condicion.getAsBoolean(); i++) {
			Thread.sleep(10);
		}
		assertThat(condicion.getAsBoolean()).isTrue();
	}

	// Sin clave y sin base de datos

	@Test
	void sinClaveAvisaSinLlamarAlModelo() {
		var sinClave = new Ajustes.Chat("  ", "http://127.0.0.1:9", "principal", "reserva", "", "",
				Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1), List.of());
		var chat = new Chat(new Ajustes(ajustes.temporada(), ajustes.seguidos(), ajustes.importar(),
				ajustes.footballDataUrl(), ajustes.thesportsdbUrl(), ajustes.pausaSportsdb(), ajustes.highlightly(),
				sinClave), modelo, herramientas, textos, modeloLocal, ajustesTextos);
		List<Object> enviado = new ArrayList<>();

		chat.responder(new Peticion("¿Goles?", null, List.of()), new Nombres(consultas.equipos()), new Chat.Salida() {

			@Override
			public void enviar(String evento, Object datos) {
				enviado.add(datos);
			}

			@Override
			public boolean cerrada() {
				return false;
			}

		});

		assertThat(enviado).singleElement()
			.isInstanceOfSatisfying(Contrato.Error.class, e -> assertThat(e.codigo()).isEqualTo("sin-clave"));
		assertThat(modelo.elegidas).isEmpty();
		assertThat(sinClave.toString()).contains("conClave=false");
	}

	@Test
	void conLaBaseDeDatosCaidaLoDice() {
		doThrow(new DataAccessResourceFailureException("caída")).when(consultas).equipos();
		Respuesta alEmpezar = goles();
		assertThat(alEmpezar.estado()).isEqualTo(200);
		assertThat(alEmpezar.codigo()).isEqualTo("base-de-datos");

		reset(consultas);
		doThrow(new DataAccessResourceFailureException("caída")).when(consultas).equipo("ch-alfa");
		eligeGoles();
		Respuesta alConsultar = goles();
		assertThat(alConsultar.nombres()).containsExactly("buscando", "error");
		assertThat(alConsultar.codigo()).isEqualTo("base-de-datos");
	}


	@Test
	void siSeNombraUnEquipoQueNoSeConsultaNoSeContestaDeOtro() {
		var deAlfa = pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total");
		var historial = List.of(Map.of("pregunta", "¿Puntos del Real Alfa?", "consultas", List.of(
				Map.of("herramienta", "cifras_equipo", "parametros", Map.of("equipo", "ch-alfa", "ambito", "total")))));
		String cuerpo = cuerpo("¿Y el Real Beta?", null, historial);
		elige(deAlfa);
		elige(deAlfa);

		Respuesta insiste = enviar(cuerpo);

		assertThat(insiste.nombres()).containsExactly("texto", "fin");
		assertThat(insiste.resultado()).isEqualTo("aclarar");
		assertThat(insiste.evento("fin").path("opciones").toString()).isEqualTo("[\"Real Beta\"]");
		assertThat(modelo.elegidas).extracting(Modelo.Entrada::modelo).containsExactly("principal", "reserva");

		elige(deAlfa);
		elige(pedida("cifras_equipo", "equipo", "Real Beta", "ambito", "total"));
		Respuesta corrige = enviar(cuerpo);
		assertThat(corrige.resultado()).isEqualTo("respondida");
		assertThat(corrige.evento("fuentes").path("consultas").get(0).path("parametros").path("equipo").stringValue())
			.isEqualTo("ch-beta");

		elige(deAlfa);
		modelo.elecciones.add(falla("cuota"));
		assertThat(enviar(cuerpo).resultado()).isEqualTo("aclarar");
	}

	@Test
	void compararUnEquipoConsigoMismoPideElOtro() {
		elige(pedida("comparar", "equipo_a", "Real Alfa", "equipo_b", "Real Alfa"));

		Respuesta r = preguntar("Compara el Real Alfa");

		assertThat(r.nombres()).containsExactly("texto", "fin");
		assertThat(r.texto()).isEqualTo(Chat.QUE_EQUIPO);
		assertThat(r.resultado()).isEqualTo("aclarar");
	}

	@Test
	void alCompararLigasDistintasSeCitanLasDos() {
		elige(pedida("comparar", "equipo_a", "Real Alfa", "equipo_b", "Gamma Deportiva"));
		assertThat(preguntar("Compara Real Alfa y Gamma Deportiva").evento("fuentes")
			.path("consultas").get(0).path("origenes")).hasSize(2);
		elige(pedida("comparar", "equipo_a", "Real Alfa", "equipo_b", "Real Beta"));
		assertThat(preguntar("Compara Real Alfa y Real Beta").evento("fuentes")
			.path("consultas").get(0).path("origenes")).hasSize(1);
	}

	@Test
	void alTopeDeTokensSeDescartaLoQueQuedoAMedias() {
		eligeGoles();
		modelo.redacciones.add(e -> Flux.concat(Flux.just("Todo bien. Lleva {ch-alfa.casa.goles_favor} y ad"),
				Flux.error(new RespuestaCortada())));

		Respuesta r = goles();

		assertThat(r.texto()).isEqualTo("Todo bien.");
		assertThat(r.resultado()).isEqualTo("respondida");

		eligeGoles();
		modelo.redacciones.add(e -> Flux.concat(Flux.just("Lleva much"), Flux.error(new RespuestaCortada())));
		assertThat(goles().texto()).doesNotContain("much");
	}

	@ParameterizedTest
	@CsvSource({ "localhost,200", "localhost:4210,200", "127.0.0.1:8090,200", "[::1]:8090,200", "web:8080,200",
			"api,200", "malo.ejemplo,403", "localhost.malo.ejemplo:4210,403", "192.168.1.10,403", "'',403" })
	void soloAtiendeConUnNombreNuestro(String anfitrion, int estado) throws IOException {
		byte[] datos = cuerpo("a", null, List.of()).getBytes(StandardCharsets.UTF_8);
		try (Socket socket = new Socket("127.0.0.1", puerto)) {
			socket.getOutputStream()
				.write(("POST /api/chat HTTP/1.1\r\nHost: " + anfitrion + "\r\nConnection: close\r\n"
						+ "Content-Type: application/json\r\nContent-Length: " + datos.length + "\r\n\r\n")
					.getBytes(StandardCharsets.UTF_8));
			socket.getOutputStream().write(datos);
			assertThat(new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine())
				.contains(" " + estado);
		}
		if (estado == 403) {
			assertThat(modelo.elegidas).isEmpty();
		}
	}


	@Test
	void siInsisteEnLaTablaDeOtraLigaValenLasCifrasDelEquipoNombrado() {
		elige(pedida("clasificacion", "liga", "primera"));
		elige(pedida("clasificacion", "liga", "primera"));

		Respuesta r = preguntar("¿En qué puesto va el Real Alfa?");

		JsonNode consulta = r.evento("fuentes").path("consultas").get(0);
		assertThat(consulta.path("herramienta").stringValue()).isEqualTo("cifras_equipo");
		assertThat(consulta.path("parametros").path("equipo").stringValue()).isEqualTo("ch-alfa");
	}

	@Test
	void unSaludoLoContestaElModeloSinDatos() {
		elige(pedida("conversar", "motivo", "saludo"));
		redacta("¡Hola! ¿En qué", " puedo ayudarte?");
		Respuesta r = preguntar("hola");
		assertThat(r.nombres()).containsExactly("texto", "fin");
		assertThat(r.texto()).isEqualTo("¡Hola! ¿En qué puedo ayudarte?");
		assertThat(r.resultado()).isEqualTo("respondida");

		// Si cuela un dato, la frase es nuestra.
		elige(pedida("conversar", "motivo", "saludo"));
		redacta("¡Hola! El Real Alfa va líder.");
		assertThat(preguntar("hola").texto()).isEqualTo(Charla.nuestra("saludo"));

		elige(pedida("conversar", "motivo", "otro_tema"));
		int antes = modelo.redactadas.size();
		Respuesta otro = preguntar("¿Quién ganó las elecciones?");
		assertThat(otro.texto()).isEqualTo(Charla.OTRO_TEMA);
		assertThat(otro.resultado()).isEqualTo("sin-datos");
		assertThat(modelo.redactadas).hasSize(antes);
	}

	/** Pasó con el modelo real: pidió una tabla, sin equipo, y se saltaba la pregunta. */
	@Test
	void unNombreAmbiguoSeAclaraPidaLoQuePidaElModelo() {
		elige(pedida("clasificacion", "liga", "segunda"));

		Respuesta r = preguntar("¿Cuántos puntos lleva el Real?");

		assertThat(r.nombres()).containsExactly("texto", "fin");
		assertThat(r.resultado()).isEqualTo("aclarar");
		assertThat(r.evento("fin").path("opciones").toString()).isEqualTo("[\"Real Alfa\",\"Real Beta\"]");
		assertThat(modelo.redactadas).isEmpty();
	}


	@Test
	void elModeloSoloRecibeLoQuePreguntaYElSeguimientoLoHereda() {
		elige(new Modelo.Pedida("cifras_equipo",
				"{\"equipo\":\"Real Alfa\",\"ambito\":\"total\",\"datos\":[\"goles_favor\",\"luna\"]}"));
		Respuesta r = preguntar("¿Goles del Real Alfa?");
		assertThat(modelo.redactadas.getLast().usuario()).contains("ch-alfa.total.goles_favor")
			.doesNotContain("puntos", "posicion", "goles_contra");
		JsonNode consulta = r.evento("fuentes").path("consultas").get(0);
		assertThat(consulta.path("parametros").path("datos").stringValue()).isEqualTo("goles_favor");
		// En pantalla salen todos.
		assertThat(consulta.path("datos").toString()).contains("3 puntos", "29,00 tiros");

		var historial = List.of(Map.of("pregunta", "¿Goles del Real Alfa?", "consultas",
				List.of(Map.of("herramienta", "cifras_equipo", "parametros",
						Map.of("equipo", "ch-alfa", "ambito", "total", "datos", "goles_favor")))));
		elige(pedida("cifras_equipo", "equipo", "Real Beta", "ambito", "total"));
		enviar(cuerpo("¿Y el Real Beta?", null, historial));
		assertThat(modelo.redactadas.getLast().usuario()).contains("ch-beta.total.goles_favor")
			.doesNotContain("puntos");

		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total"));
		preguntar("¿Qué tal el Real Alfa?");
		assertThat(modelo.redactadas.getLast().usuario()).contains("total.posicion", "total.puntos")
			.doesNotContain("goles");
		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "casa"));
		preguntar("¿Qué tal el Real Alfa en casa?");
		assertThat(modelo.redactadas.getLast().usuario()).contains("casa.puntos").doesNotContain("goles", "posicion");
	}

	@Test
	void lasComparacionesLasEscribimosNosotros() {
		elige(pedida("comparar", "equipo_a", "Real Alfa", "equipo_b", "Real Beta", "datos", "goles_contra"));
		redacta("{ch-alfa-ch-beta.comparacion.goles_contra}.");

		Respuesta r = preguntar("Compara el Real Alfa y el Real Beta");

		assertThat(r.texto()).isEqualTo("El Real Alfa ha encajado menos goles que el Real Beta.");
		assertThat(modelo.redactadas.getLast().usuario()).doesNotContain("puntos");
	}

	private String redactando(String herramienta, String hueco, String... parametros) {
		elige(pedida(herramienta, parametros));
		redacta("{" + hueco + "}.");
		return preguntar("¿Qué tal el " + parametros[1] + "?").texto();
	}

	@Test
	void lasDistanciasSonConElPuestoQueCuenta() {
		assertThat(redactando("distancia", "ch-beta.comparacion.distancia_lider", "equipo", "Real Beta", "respecto_a",
				"lider")).isEqualTo("El Real Beta está a 3 puntos del 1.º, el Real Alfa.");
		assertThat(redactando("distancia", "ch-alfa.comparacion.distancia_lider", "equipo", "Real Alfa", "respecto_a",
				"líder")).isEqualTo("El Real Alfa le saca 3 puntos al 2.º, el Real Beta.");

		// Un número de puesto, como lo manda el modelo.
		elige(new Modelo.Pedida("distancia", "{\"equipo\":\"Real Beta\",\"puesto\":1}"));
		redacta("{ch-beta.comparacion.distancia_puesto}.");
		Respuesta r = preguntar("¿A cuánto está el Real Beta del primero?");
		assertThat(r.texto()).isEqualTo("El Real Beta está a 3 puntos del 1.º, el Real Alfa.");
		assertThat(r.evento("fuentes").toString()).contains("\"puesto\":\"1\"", "3 puntos · 1 partido");
	}

	@Test
	void lasRachasSonDeEstaTemporada() {
		assertThat(redactando("racha", "ch-alfa.comparacion.racha_sin_perder", "equipo", "Real Alfa", "que",
				"sin_perder")).isEqualTo("El Real Alfa lleva 1 partido sin perder esta temporada.");
		assertThat(redactando("racha", "ch-beta.comparacion.racha_sin_perder", "equipo", "Real Beta", "que",
				"sin_perder")).isEqualTo("El Real Beta perdió su último partido.");
		assertThat(redactando("racha", "ch-alfa.comparacion.racha_ultimos_cinco", "equipo", "Real Alfa"))
			.isEqualTo("El Real Alfa suma 3 puntos en su único partido: 1 victoria, 0 empates y 0 derrotas.");
	}

	private void conEventos(String eventos, Runnable prueba) {
		String poner = "UPDATE partido_highlightly SET eventos = cast(? AS jsonb) WHERE id = 9100001";
		jdbc.sql(poner).params(eventos).update();
		try {
			prueba.run();
		}
		finally {
			jdbc.sql(poner).params(eventos()).update();
		}
	}

	@Test
	void losGoleadoresSeSumanPorIdentificadorYSinInventar() {
		String gol = "{\"team\":{\"id\":9300001},\"time\":\"%d\",\"type\":\"%s\",\"player\":\"%s\",\"playerId\":%s}";
		String beta = "{\"team\":{\"id\":9300002},\"time\":\"%d\",\"type\":\"Goal\",\"player\":\"Rival\"}";
		List<String> goles = new ArrayList<>(List.of(gol.formatted(1, "Goal", "F. Falso", 71),
				gol.formatted(2, "Penalty", "Fulano Falso", 71), gol.formatted(3, "Goal", "F. Falso", 71),
				gol.formatted(4, "Goal", "Otro Falso", 72), gol.formatted(5, "Goal", "Otro Falso", 72),
				gol.formatted(6, "Own Goal", "Rival", 73), gol.formatted(7, "Goal", "Otro Falso", 72)));
		for (int i = 0; i < 4; i++) {
			goles.add(beta.formatted(10 + i));
		}
		conEventos("[" + String.join(",", goles) + "]", () -> {
			elige(pedida("goleadores", "equipo", "Real Alfa"));
			Respuesta r = preguntar("¿Quién marca más en el Real Alfa?");
			assertThat(r.texto()).startsWith(
					"Los máximos goleadores del Real Alfa son Fulano Falso y Otro Falso, empatados con 3 goles.");
			assertThat(r.evento("fuentes").toString()).contains("3 goles (1 de penalti)", "en propia puerta", "1 gol")
				.doesNotContain("F. Falso");
		});
		// Si falta algún partido no se señala a nadie.
		conEventos("[]", () -> {
			elige(pedida("goleadores", "equipo", "Real Alfa"));
			Respuesta r = preguntar("¿Quién marca más en el Real Alfa?");
			assertThat(r.texto()).startsWith("Solo sé quién marcó en 0 de los 1 partido del Real Alfa");
		});
	}

	@Test
	void losGoleadoresDeUnaLigaNoSonLosDelEquipoDeLaPagina() {
		elige(pedida("goleadores", "equipo", "Real Alfa"));

		Respuesta r = enviar(cuerpo("¿Quién es el pichichi de la liga?", "ch-alfa", List.of()));

		assertThat(r.texto()).isEqualTo(Chat.SIN_GOLEADORES_DE_LIGA);
		assertThat(r.resultado()).isEqualTo("sin-datos");
	}

	@Test
	void alAclararCadaOpcionLlevaLaPreguntaEntera() {
		eligeGoles();
		assertThat(preguntar("¿Cuántos goles lleva el Real en casa?").evento("fin").path("preguntas").toString())
			.isEqualTo("[\"¿Cuántos goles lleva el Real Alfa en casa?\",\"¿Cuántos goles lleva el Real Beta en casa?\"]");
	}

	@ParameterizedTest
	@ValueSource(strings = { "¿Cuántos goles marcó el Real Alfa la temporada pasada?", "¿Y el año pasado?",
			"¿Y en la anterior?", "Puntos del Real Alfa en 2023", "¿Qué hizo en 2024-25?", "Goles en la 95/96", "¿Y la temporada 11/12?", "¿Qué pasó en 2011/12?",
			"¿Cómo quedó hace dos temporadas?" })
	void deOtraTemporadaNoSeContesta(String pregunta) {
		eligeGoles();

		Respuesta r = preguntar(pregunta);

		assertThat(r.texto()).isEqualTo(Chat.NO_LO_SE);
		assertThat(r.resultado()).isEqualTo("sin-datos");
		assertThat(modelo.elegidas).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "¿Cómo quedó el partido anterior?", "¿Qué pasó la semana pasada?",
			"¿Y en la anterior jornada?", "Puntos en 2096", "Puntos en 2097", "Puntos en la 2096-97",
			"¿Fue un 2-1?", "¿Qué pasó el 11/12?", "¿Y el 09/10?", "¿Y esta temporada?" })
	void loDeEstaTemporadaSiSeContesta(String pregunta) {
		assertThat(Chat.otraTemporada(pregunta, 2096)).isFalse();
	}

	@Test
	void conLasFechasReales() {
		assertThat(Chat.otraTemporada("2026, 2027 y 2026-27", 2026)).isFalse();
		assertThat(Chat.otraTemporada("en 2025-26", 2026)).isTrue();
	}

	@Test
	void seToleraLoInequivoco() {
		elige(new Modelo.Pedida("ficha_partido",
				"{\"equipo\":\"Real Alfa\",\"rival\":\"Real Alfa\",\"sede\":\"\",\"detalle\":\"Góles\"}"));
		assertThat(preguntar("¿Quién marcó en el último del Real Alfa?").resultado()).isEqualTo("respondida");

		elige(new Modelo.Pedida("cifras_equipo",
				"{\"equipo\":\"Real Alfa\",\"ambito\":\"Casa y fuera\",\"datos\":null}"));
		assertThat(preguntar("¿Qué tal el Real Alfa?").resultado()).isEqualTo("respondida");
		assertThat(modelo.elegidas).hasSize(2);
	}

	@Test
	void elSegundoIntentoDiceElMotivo() {
		elige(new Modelo.Pedida("borrar_todo", "{}"));
		eligeGoles();
		redacta("lleva {ch-alfa.casa.goles_favor}.");
		redacta("El Real Alfa lleva {ch-alfa.casa.goles_favor}.");

		assertThat(goles().resultado()).isEqualTo("solo-datos"); // ya se gastó el segundo intento
		modelo.redacciones.clear();
		eligeGoles();
		redacta("lleva {ch-alfa.casa.goles_favor}.");
		redacta("El Real Alfa lleva {ch-alfa.casa.goles_favor}.");
		assertThat(goles().resultado()).isEqualTo("respondida");

		assertThat(modelo.elegidas.get(0).usuario()).doesNotContain("no valió");
		assertThat(modelo.elegidas.get(1).usuario()).contains("no valió: usaste una herramienta");
		assertThat(modelo.redactadas.get(1).usuario()).doesNotContain("no valió");
		assertThat(modelo.redactadas.get(2).usuario()).contains("no valió: la frase no empieza con mayúscula");
	}

	@Test
	void sinReservaRepiteElMismoModeloConOtraTemperatura() {
		var chat = new Ajustes.Chat("falsa", "http://127.0.0.1:9", "principal", "", "", "", Duration.ofSeconds(2),
				Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofSeconds(1), List.of());
		modelo.elecciones.add(falla("cuota"));
		long empezado = System.nanoTime();

		responder(chat);

		assertThat(modelo.elegidas).extracting(Modelo.Entrada::modelo).containsExactly("principal", "principal");
		assertThat(modelo.elegidas).extracting(Modelo.Entrada::temperatura).containsExactly(0.0, 0.4);
		// Un 429 no se repite al momento.
		assertThat(Duration.ofNanos(System.nanoTime() - empezado)).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
	}

	@Test
	void siNoQuedaTiempoNoSeRepite() {
		var chat = new Ajustes.Chat("falsa", "http://127.0.0.1:9", "principal", "reserva", "", "",
				Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofMillis(800), Duration.ofSeconds(1), List.of());
		modelo.elecciones.add(falla("cuota"));

		responder(chat);

		assertThat(modelo.elegidas).hasSize(1);
	}

	private void responder(Ajustes.Chat chat) {
		new Chat(new Ajustes(ajustes.temporada(), ajustes.seguidos(), ajustes.importar(), ajustes.footballDataUrl(),
				ajustes.thesportsdbUrl(), ajustes.pausaSportsdb(), ajustes.highlightly(), chat), modelo, herramientas,
				textos, modeloLocal, ajustesTextos)
			.responder(new Peticion("¿Goles?", null, List.of()), new Nombres(consultas.equipos()), new Chat.Salida() {

				@Override
				public void enviar(String evento, Object datos) {
				}

				@Override
				public boolean cerrada() {
					return false;
				}

			});
	}


	@Test
	void unDatoQueNoExisteSeReintentaYSiInsisteNoSeContesta() {
		var tiros = new Modelo.Pedida("cifras_equipo",
				"{\"equipo\":\"Real Alfa\",\"ambito\":\"casa\",\"datos\":[\"tiros\"]}");
		elige(tiros);
		elige(tiros);

		Respuesta r = preguntar("¿Tiros del Real Alfa en casa?");

		assertThat(r.resultado()).isEqualTo("sin-datos");
		assertThat(modelo.elegidas).hasSize(2);
		assertThat(modelo.elegidas.get(1).usuario()).contains("no valió: pediste en «datos»");
		assertThat(modelo.redactadas).isEmpty();

		elige(tiros);
		eligeGoles();
		assertThat(goles().resultado()).isEqualTo("respondida");
	}

	@Test
	void losDatosSoloSeHeredanSiCambiaUnaCosa() {
		var historial = List.of(Map.of("pregunta", "¿Goles del Real Alfa?", "consultas",
				List.of(Map.of("herramienta", "cifras_equipo", "parametros",
						Map.of("equipo", "ch-alfa", "ambito", "total", "datos", "goles_favor")))));
		for (var caso : List.of(List.of("Real Alfa", "casa", "goles_favor"), List.of("Real Alfa", "total", "posicion"),
				List.of("Real Beta", "casa", "puntos"))) {
			elige(pedida("cifras_equipo", "equipo", caso.get(0), "ambito", caso.get(1)));
			enviar(cuerpo("¿Y el " + caso.get(0) + "?", null, historial));
			assertThat(modelo.redactadas.getLast().usuario()).contains(caso.get(2));
			assertThat(modelo.redactadas.getLast().usuario().contains("goles_favor"))
				.isEqualTo(caso.get(2).equals("goles_favor"));
		}
	}

	@Test
	void siElModeloEscribeElEquipoDeOtraFormaValeElDeLaPregunta() {
		for (var pedida : List.of(pedida("cifras_equipo", "equipo", "Alfa Club de Fútbol", "ambito", "total"),
				pedida("cifras_equipo", "ambito", "total"))) {
			elige(pedida);
			assertThat(preguntar("¿En qué puesto va el Real Alfa?").resultado()).isEqualTo("respondida");
		}
		elige(pedida("cifras_equipo", "equipo", "Manchester City", "ambito", "total"));
		assertThat(preguntar("¿El Real Alfa o el Manchester City?").texto()).doesNotContain("puesto");
		assertThat(modelo.redactadas).hasSize(2);
	}

	@Test
	void siUnaConsultaNoDaDatosSeDice() {
		elige(pedida("cifras_equipo", "equipo", "Real Alfa", "ambito", "total"),
				pedida("ficha_partido", "equipo", "Real Alfa", "sede", "fuera", "detalle", "resumen"));

		Respuesta r = preguntar("¿Qué tal el Real Alfa?");

		assertThat(r.texto()).startsWith("No tengo datos de «Real Alfa · un partido».");
		assertThat(r.resultado()).isEqualTo("respondida");
	}

}
