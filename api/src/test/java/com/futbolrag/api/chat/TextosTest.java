package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.futbolrag.api.Articulo;
import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.chat.Indice.Trozo;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Qué va por los textos, qué se encuentra y qué frases no pasan. Los hechos son inventados. */
class TextosTest {

	private static final Trozo FUNDACION = new Trozo(Articulo.OVIEDO, "Historia",
			"El club se fundó el 3 de abril de 1897 por Zutano Ejemplo. Su campo tenía 12 500 localidades y nunca se llenó.");

	private static final Trozo OTRO = new Trozo(Articulo.MADRID, "Títulos",
			"El Real Madrid C. F. ganó cuatro torneos inventados en 1911 con Mengano Prueba de capitán.");

	private static final List<Trozo> TROZOS = List.of(FUNDACION, OTRO);

	private static Textos.Pregunta pregunta(String texto) {
		return new Textos.Pregunta(texto, null, Set.of(), null);
	}

	private static List<String> pasan(String respuesta, String pregunta) {
		return Textos.comprobar(respuesta, pregunta(pregunta), TROZOS, 3).stream().map(Textos.Frase::texto).toList();
	}

	@ParameterizedTest
	@ValueSource(strings = { "¿En qué año se fundó el Real Oviedo?", "¿Quién fue Carlos Tartiere?",
			"¿Cuántas Copas de Europa tiene el Madrid?", "¿Quién es el máximo goleador de siempre del Oviedo?",
			"¿Qué aforo tiene el Bernabéu?", "¿Cuánta gente entra en el campo?", "¿De qué color es la camiseta del Oviedo?", "¿Cómo se llama el filial?",
			"¿Qué equipos juegan el derbi asturiano?" })
	void lasDeHistoriaVanPorLosTextos(String pregunta) {
		assertThat(Textos.esDeTextos(pregunta)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "¿Quién es el máximo goleador del Oviedo?", "¿Quién es líder de Segunda?",
			"¿Cómo quedó el Oviedo con el Sporting?", "¿Cuántos puntos lleva el Madrid?", "¿Y fuera?", "hola",
			"¿En qué estadio juega el Oviedo el próximo partido?", "¿Quién marcó en el último partido?",
			"¿Va el Madrid a la Champions?", "¿Cómo quedó el derbi?", "¿Cuántos goles lleva el Oviedo en casa?" })
	void lasDeEstaTemporadaSiguenComoEstaban(String pregunta) {
		assertThat(Textos.esDeTextos(pregunta)).isFalse();
	}

	@Test
	void yQuienEsDeLosTextosSiAntesSeHablabaDeEllos() {
		var antes = new Turno("¿Qué aforo tiene el Tartiere?", List.of(new Llamada("textos", Map.of("equipo", "oviedo"))));
		assertThat(Textos.esDeTextos(new Peticion("¿Y en qué año fue eso?", null, List.of(antes)))).isTrue();
		assertThat(Textos.esDeTextos(new Peticion("¿Y cuántos puntos lleva?", null, List.of(antes)))).isFalse();
	}

	@Test
	void buscaConOtrasPalabrasYSoloEnLosArticulosDelEquipo() {
		var indice = new Indice(TROZOS);
		assertThat(indice.buscar("¿Cuánta gente cabe en el estadio?", null, Set.of(), null, 5)).first().isEqualTo(FUNDACION);
		assertThat(indice.buscar("¿Cuándo nació el club?", null, Set.of("oviedo"), null, 5)).containsExactly(FUNDACION);
		assertThat(indice.buscar("torneos en 1911", null, Set.of("oviedo"), null, 5)).isEmpty();
	}

	@Test
	void troceaPorSeccionesConFrasesEnterasYSinReferencias() {
		String frase = "Esta es una frase inventada bastante larga para probar los cortes del texto. ";
		var trozos = Indice.trocear(Articulo.OVIEDO,
				frase.repeat(12) + "\n\n\n== Himno ==\n" + frase.repeat(2) + "\n\n== Referencias ==\n" + frase.repeat(3));
		assertThat(trozos).extracting(Trozo::seccion).containsExactly("Introducción", "Introducción", "Himno");
		assertThat(trozos).allMatch(t -> t.texto().length() <= 700 && t.texto().endsWith("."));
	}

	@Test
	void pasaLoQueSaleDeUnTrozo() {
		assertThat(pasan("El club se fundó el 3 de abril de 1897 [1].", "¿Cuándo se fundó el Oviedo?"))
			.containsExactly("El club se fundó el 3 de abril de 1897.");
		assertThat(pasan("El campo tenía 12.500 localidades", "¿Qué aforo tenía?"))
			.containsExactly("El campo tenía 12.500 localidades.");
		// Las iniciales no parten la frase.
		assertThat(pasan("El Real Madrid C. F. ganó cuatro torneos inventados.", "¿Qué ganó el Madrid?")).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "El club se fundó el 3 de abril de 1898.", "El club lo fundó Perengano Falso en 1897.",
			"El club se fundó en 1897 con Mengano Prueba.", "El Real Madrid ganó quince torneos inventados.",
			"El Real Madrid no ganó torneos inventados en 1911.", "Oviedo.",
			"Un equipo precioso, con aficionados magníficos y mucha ilusión, que fundó Zutano." })
	void noPasaLoQueNoSale(String respuesta) {
		assertThat(pasan(respuesta, "¿Cuándo se fundó el Oviedo?")).isEmpty();
	}

	@Test
	void seParaEnLaPrimeraFraseQueNoSale() {
		assertThat(pasan("El club se fundó en 1897. Después ganó 40 ligas. Su campo tenía 12 500 localidades.",
				"¿Cuándo se fundó?")).containsExactly("El club se fundó en 1897.");
	}

	@Test
	void elAnioDeLaPreguntaTieneQueEstarEnElTrozo() {
		assertThat(pasan("El club se fundó por Zutano Ejemplo.", "¿Qué le pasó al club en 2003?")).isEmpty();
	}

	@Test
	void entiendeQueNoConsta() {
		assertThat(Textos.noConsta("NO CONSTA.")).isTrue();
		assertThat(Textos.noConsta("El club se fundó en 1897.")).isFalse();
	}

}
