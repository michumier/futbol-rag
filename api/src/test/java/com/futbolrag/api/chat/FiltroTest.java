package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.futbolrag.api.futbol.Respuestas.Equipo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FiltroTest {

	private static final Filtro FILTRO = new Filtro(Map.of("alfa.goles", "1 gol", "beta.goles", "2 goles"),
			Set.of("alfa"),
			new Nombres(List.of(new Equipo("alfa", "Alfa", null), new Equipo("beta", "Beta", null))));

	@Test
	void rellenaLosHuecosConSuUnidad() {
		assertThat(FILTRO.revisar("El Alfa lleva {alfa.goles}.")).contains("El Alfa lleva 1 gol.");
		assertThat(FILTRO.revisar("El Alfa lleva {alfa.goles}, o {alfa.goles}.")).contains("El Alfa lleva 1 gol, o 1 gol.");
		assertThat(FILTRO.revisar("El Alfa juega en Segunda y va primero, segundo en goles.")).isPresent();
		assertThat(FILTRO.revisar("Es un equipo con carácter.")).isPresent();
		assertThat(FILTRO.revisar("Un {alfa.goles} para el Alfa.")).isPresent();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Lleva 3 goles.", "Lleva 1 gol.", "Va 12.º en la tabla.", "Lleva ² puntos.",
			"Lleva tres goles.", "Ha sumado Veintidós puntos.", "Va tercero.", "Va la decimocuarta.", "Lleva cero.",
			"Ha marcado un gol.", "Con dos victorias seguidas.", "Ni un punto.", "Suma quinientos tiros.",
			"Lleva dieciséis." })
	void ningunNumeroEscritoPorElModelo(String frase) {
		assertThat(FILTRO.revisar(frase)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Lleva {alfa.puntos}.", "Lleva {ALFA}.", "Lleva {alfa.goles.", "Lleva alfa.goles}.",
			"Lleva {}." })
	void niHuecosInventadosNiLlavesSueltas(String frase) {
		assertThat(FILTRO.revisar(frase)).isEmpty();
	}

	@Test
	void niEquiposQueNoSeHanConsultado() {
		assertThat(FILTRO.revisar("El Beta lleva {alfa.goles}.")).isEmpty();
		assertThat(FILTRO.revisar("El Alfa lleva {alfa.goles}.")).isPresent();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Mira <img onerror=x>.", "Ve a HTTP://ejemplo.", "Ve [aquí](/x)." })
	void niEnlacesNiEtiquetas(String frase) {
		assertThat(FILTRO.revisar(frase)).isEmpty();
	}

	@Test
	void lasFrasesYLosHuecosPuedenLlegarPartidos() {
		Frases frases = new Frases();
		List<String> salidas = new ArrayList<>();
		for (String trozo : List.of("El Alfa lle", "va {alfa.", "goles}", ".", " Y el", " resto!\nFin")) {
			salidas.addAll(frases.sumar(trozo));
		}
		salidas.addAll(frases.acabar(false));

		assertThat(salidas).containsExactly("El Alfa lleva {alfa.goles}.", "Y el resto!", "Fin");
	}


	/** Los que coló el revisor: cada uno es un número escrito por el modelo. */
	@ParameterizedTest
	@ValueSource(strings = { "Ganó dos a uno.", "Empataron a dos.", "Marcó dos en casa.", "Dos únicas victorias.",
			"Un solo gol.", "Un par de goles.", "Miles de goles.", "Firmó un doblete.", "Lleva XIV goles.",
			"Lleva xiv goles.", "Dos {alfa.goles}.", "Lleva -{alfa.goles}.", "Lleva {alfa.goles}-{beta.goles}.",
			"Van +{alfa.goles}.", "Lleva {alfa.goles}{beta.goles}.", "Lleva tr\u200Bes goles.", "Lleva tr\u00ADes goles.",
			"Lleva d\u034Fos.", "Lleva d\u043Es.", "Marcó dos\ngoles.", "Marcó un\ngol.", "Uno de ellos.",
			"Tiene el doble.", "Sumó la mitad.", "Una docena.", "Cientos.", "Un triplete.", "Unos pocos goles.",
			"Suma una victoria.", "Fue un solo gol.", "Fue un gol.", "Lleva ｔｒｅｓ.", "Lleva Ⅻ.", "Lleva ½.",
			"Marcó once goles.", "Fueron once.", "Juega el once de septiembre." })
	void numerosDisfrazados(String frase) {
		assertThat(FILTRO.revisar(frase)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "Fue un partido igualado.", "El once del Alfa se enseña debajo.",
			"Los onces se enseñan debajo.", "Este es su once inicial.", "El club juega en Primera, no en Segunda.",
			"Para mi equipo, {alfa.goles}." })
	void lasFrasesCorrectasNoSeTiran(String frase) {
		assertThat(FILTRO.revisar(frase)).isPresent();
	}

	@Test
	void unSaltoDeLineaNoParteLaFrase() {
		Frases frases = new Frases();

		assertThat(frases.sumar("Marcó un\ngol")).isEmpty();
		assertThat(frases.acabar(false)).containsExactly("Marcó un\ngol");
		assertThat(FILTRO.revisar("Todo\nbien.")).contains("Todo bien.");
	}

	@Test
	void loCortadoSinPuntoFinalSeDescarta() {
		Frases cortada = new Frases();
		cortada.sumar("Va a");
		assertThat(cortada.acabar(true)).isEmpty();
		cortada.sumar("Va bien.");
		assertThat(cortada.acabar(true)).containsExactly("Va bien.");
	}


	/** Con las claves que pone Herramientas y las frases del informe del modelo real. */
	private static final Filtro INFORME = new Filtro(Map.ofEntries(
			Map.entry("barcelona.total.goles_favor", "71 goles"), Map.entry("barcelona.total.puntos", "43 puntos"),
			Map.entry("barcelona.casa.goles_favor", "39 goles"), Map.entry("barcelona.fuera.goles_favor", "12 goles"),
			Map.entry("barcelona.evolucion.mejor", "1.º"), Map.entry("ficha.barcelona-atletico-madrid.marcador", "2-1"),
			Map.entry("atletico-madrid-barcelona.comparacion.goles_contra",
					"el FC Barcelona ha encajado menos goles que el Atlético de Madrid")),
			Set.of("barcelona", "atletico-madrid"),
			new Nombres(List.of(new Equipo("barcelona", "FC Barcelona", null),
					new Equipo("atletico-madrid", "Atlético de Madrid", null))),
			new Hechos(Map.of("ficha.barcelona-atletico-madrid.marcador", List.of("barcelona", "atletico-madrid")),
					Map.of(), Map.of()));

	@Test
	void elLugarDelPartidoValeSiEsVerdad() {
		for (String bien : List.of("El Barça jugó en casa contra el Atleti.", "El Atleti jugó fuera.")) {
			assertThat(INFORME.revisar(bien)).contains(bien);
		}
		for (String mal : List.of("El Atleti jugó en casa contra el Barça.", "El Barça jugó fuera.", "Se jugó en casa.")) {
			assertThat(INFORME.revisar(mal)).isEmpty();
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "El Barça lleva {barcelona.total.goles_favor} en casa.",
			"El Barça lleva {barcelona.casa.goles_favor} fuera.", "El Barça marcó {barcelona.fuera.goles_favor} en casa.",
			"El Barça lleva {barcelona.total.goles_favor} como visitante." })
	void elLugarTieneQueCuadrar(String frase) {
		assertThat(INFORME.revisar(frase)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "El Barça encaja más que el Atleti.", "El Barça tiene menos puntos.",
			"El Barça es mejor.", "El Barça es peor.", "El Barça va líder.", "El Barça lidera la tabla.", "El Barça ganó al Atleti.",
			"El Barça supera al Atleti.", "El Barça encabeza la tabla.", "El Barça va último.",
			"El máximo goleador es FC Barcelona.", "El mejor puesto es del Barça.",
			"El Barça lleva {barcelona.total.puntos} {atletico-madrid-barcelona.comparacion.goles_contra}." })
	void elModeloNoCompara(String frase) {
		assertThat(INFORME.revisar(frase)).isEmpty();
	}

	@Test
	void laComparacionNuestraSaleConMayuscula() {
		assertThat(INFORME.revisar("{atletico-madrid-barcelona.comparacion.goles_contra}."))
			.contains("El FC Barcelona ha encajado menos goles que el Atlético de Madrid.");
		// Lo que el modelo pone delante, sin datos, se quita: verdad o mentira, no sale.
		for (String delante : List.of("El que menos encaja es ", "El Barça va último: ", "En Primera, ")) {
			assertThat(INFORME.revisar(delante + "{atletico-madrid-barcelona.comparacion.goles_contra}."))
				.contains("El FC Barcelona ha encajado menos goles que el Atlético de Madrid.");
		}
		// Y lo de detrás, igual. Con datos, se mira como cualquier frase.
		for (String detras : List.of(" del líder.", " sin perder.", " en sus últimos cinco partidos.")) {
			assertThat(INFORME.revisar("El Barça está {atletico-madrid-barcelona.comparacion.goles_contra}" + detras))
				.contains("El FC Barcelona ha encajado menos goles que el Atlético de Madrid.");
		}
		assertThat(INFORME
			.revisar("{atletico-madrid-barcelona.comparacion.goles_contra} y el Atleti lleva {barcelona.total.puntos}."))
			.isEmpty();
		assertThat(INFORME.revisar("El mejor puesto del Barça ha sido {barcelona.evolucion.mejor}.")).isPresent();
		assertThat(INFORME.revisar("El último partido del Barça acabó {ficha.barcelona-atletico-madrid.marcador}."))
			.isPresent();
	}

	@Test
	void laUnidadRepetidaSeQuita() {
		assertThat(INFORME.revisar("El Barça lleva {barcelona.total.puntos} points."))
			.contains("El Barça lleva 43 puntos.");
		assertThat(INFORME.revisar("El Barça lleva {barcelona.casa.goles_favor} goles en casa."))
			.contains("El Barça lleva 39 goles en casa.");
		assertThat(INFORME.revisar("El Barça lleva {barcelona.casa.goles_favor} goal en casa."))
			.contains("El Barça lleva 39 goles en casa.");
		assertThat(INFORME.revisar("El Barça lleva {barcelona.fuera.goles_favor} en fuera de casa."))
			.contains("El Barça lleva 12 goles fuera de casa.");
	}

	@ParameterizedTest
	@ValueSource(strings = { "lleva {ficha.barcelona-atletico-madrid.marcador} en casa.",
			"Lleva {ficha.barcelona-atletico-madrid.marcador} en casa.", "{barcelona.total.puntos} en total.",
			"el Barça lleva {barcelona.total.puntos}." })
	void unTrozoSinSujetoNoSale(String frase) {
		assertThat(INFORME.revisar(frase)).isEmpty();
	}


	/** El Barça es primero y le ganó 2-1 en casa al Atleti; el Alfa empató con el Beta. */
	private static final Filtro DUENOS = new Filtro(Map.ofEntries(Map.entry("primera.puesto_1.puntos", "51 puntos"),
			Map.entry("barcelona.total.puntos", "51 puntos"), Map.entry("atletico-madrid.total.puntos", "40 puntos"),
			Map.entry("barcelona.casa.goles_favor", "39 goles"), Map.entry("barcelona.fuera.goles_favor", "12 goles"),
			Map.entry("barcelona.total.goles_contra", "20 goles"), Map.entry("barcelona.total.ganados", "12 partidos"),
			Map.entry("barcelona.total.empatados", "1 partido"), Map.entry("barcelona.total.perdidos", "3 partidos"),
			Map.entry("primera.puesto_1.goles_favor", "71 goles a favor"),
			Map.entry("ficha.barcelona-atletico-madrid.marcador", "2-1"),
			Map.entry("barcelona-atletico-madrid.comparacion.puntos",
					"el FC Barcelona tiene más puntos que el Atlético de Madrid"),
			Map.entry("barcelona-atletico-madrid.comparacion.goles_contra",
					"el Atlético de Madrid ha encajado menos goles que el FC Barcelona")),
			Set.of("barcelona", "atletico-madrid"),
			new Nombres(List.of(new Equipo("barcelona", "FC Barcelona", null),
					new Equipo("atletico-madrid", "Atlético de Madrid", null))),
			new Hechos(Map.of("primera.puesto_1.puntos", List.of("barcelona"), "primera.puesto_1.goles_favor",
					List.of("barcelona"), "ficha.barcelona-atletico-madrid.marcador",
					List.of("barcelona", "atletico-madrid")),
					Map.of("ficha.barcelona-atletico-madrid.marcador", Map.of("barcelona", 'V', "atletico-madrid", 'D')),
					Map.of("barcelona", "Primera")));

	@ParameterizedTest
	@ValueSource(strings = {
			// A: el dueño
			"El Manchester City lleva {primera.puesto_1.puntos}.", "Manchester City lleva {primera.puesto_1.puntos}.",
			"El Atleti lleva {barcelona.total.puntos}.",
			"El Barça lleva {atletico-madrid.total.puntos} y el Atleti {barcelona.total.puntos}.",
			"El Girondins lleva {barcelona.total.puntos}.",
			// B: el lugar
			"El Barça lleva {barcelona.fuera.goles_favor} en casa y {barcelona.casa.goles_favor} fuera.",
			"El Barça juega fuera.", "El Barça, en casa del Atleti, marcó {barcelona.casa.goles_favor}.",
			"El Barça, que recibe al Atleti, lleva {barcelona.fuera.goles_favor}.",
			"El Barça visita al Atleti con {barcelona.casa.goles_favor}.",
			"El Barça perdió fuera {ficha.barcelona-atletico-madrid.marcador}.",
			// C: el resultado
			"El Atleti ganó {ficha.barcelona-atletico-madrid.marcador}.",
			"El Barça perdió {ficha.barcelona-atletico-madrid.marcador}.",
			"Fue una victoria del Atleti por {ficha.barcelona-atletico-madrid.marcador}.",
			"El Barça empató {ficha.barcelona-atletico-madrid.marcador}.",
			"El Barça no ha perdido ningún partido.", "El Barça no ha ganado {barcelona.total.ganados}.",
			// D: comparar
			"El Barça saca {barcelona.total.puntos} al Atleti.", "El Barça aventaja al Atleti.",
			"El Barça tiene ventaja.", "El Barça va por delante.", "El Atleti va por detrás.",
			"El Barça está por encima.", "El Atleti está por debajo.", "El Barça marca en mayor medida.",
			"El Barça encaja en menor medida.", "El Atleti es líder de Primera.", "El Barça es líder de Segunda.",
			"El Barça no es líder.",
			// F
			"El Barça lleva {barcelona.total.goles_contra} a favor.", "El Barça lleva {barcelona.total.puntos} victorias.",
			"El Barça lleva {barcelona.total.empatados} derrotas." })
	void cadaHuecoConSuDueno(String frase) {
		assertThat(DUENOS.revisar(frase)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "El Barça lleva {primera.puesto_1.puntos}.", "Con {barcelona.total.puntos}, el Barça manda.",
			"El Barça lleva {barcelona.total.puntos} y el Atleti {atletico-madrid.total.puntos}.",
			"El Barça lleva {barcelona.casa.goles_favor} en casa y {barcelona.fuera.goles_favor} fuera.",
			"En casa, el Barça lleva {barcelona.casa.goles_favor}, fuera {barcelona.fuera.goles_favor}.",
			"El Barça ganó en casa {ficha.barcelona-atletico-madrid.marcador}.",
			"El Atleti perdió {ficha.barcelona-atletico-madrid.marcador}.",
			"Fue una victoria del Barça por {ficha.barcelona-atletico-madrid.marcador}.",
			"El Atleti cayó ante el Barça {ficha.barcelona-atletico-madrid.marcador}.",
			"El líder de Primera es el Barça, con {barcelona.total.puntos}.", "El Barça lidera la tabla.",
			"El Barça encabeza Primera.", "El Barça lleva {barcelona.total.goles_contra} en contra." })
	void loVerdaderoPasa(String frase) {
		assertThat(DUENOS.revisar(frase)).isPresent();
	}

	@Test
	void cadaComparacionEsSuFrase() {
		assertThat(DUENOS.revisar(
				"{barcelona-atletico-madrid.comparacion.puntos} y {barcelona-atletico-madrid.comparacion.goles_contra}"))
			.contains("El FC Barcelona tiene más puntos que el Atlético de Madrid. "
					+ "El Atlético de Madrid ha encajado menos goles que el FC Barcelona.");
		assertThat(DUENOS.revisar(
				"El Barça lleva {barcelona.total.puntos}; {barcelona-atletico-madrid.comparacion.puntos}."))
			.contains("El Barça lleva 51 puntos. El FC Barcelona tiene más puntos que el Atlético de Madrid.");
	}

	@Test
	void lasUnidadesNoCambianElSentido() {
		assertThat(DUENOS.revisar("El Barça lleva {primera.puesto_1.goles_favor} a favor."))
			.contains("El Barça lleva 71 goles a favor.");
		assertThat(DUENOS.revisar("El Barça lleva {barcelona.total.goles_contra} en contra."))
			.contains("El Barça lleva 20 goles en contra.");
		assertThat(DUENOS.revisar("El Barça suma {barcelona.total.ganados} victorias, {barcelona.total.empatados} "
				+ "empates y {barcelona.total.perdidos} derrotas."))
			.contains("El Barça suma 12 victorias, 1 empate y 3 derrotas.");
	}

	@Test
	void losClubesNoSonNumerosRomanos() {
		Filtro filtro = new Filtro(Map.of(), Set.of(), new Nombres(List.of()));
		assertThat(filtro.revisar("El CD juega con el CF, la UD y la SD.")).isPresent();
	}

}
