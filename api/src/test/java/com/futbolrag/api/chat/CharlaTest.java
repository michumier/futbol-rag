package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.futbolrag.api.futbol.Respuestas.Equipo;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CharlaTest {

	private static final Nombres NOMBRES = new Nombres(List.of(new Equipo("oviedo", "Real Oviedo", null),
			new Equipo("real-madrid", "Real Madrid", null), new Equipo("sporting", "Sporting de Gijón", null)));

	@ParameterizedTest
	@ValueSource(strings = { "¡Hola!", "¿Qué tal?", "¿En qué puedo ayudarte?", "¡De nada!", "¿Quieres saber algo más?",
			"¿Te cuento algo del Oviedo o del Madrid?", "Puedo comparar dos equipos o buscar un partido.",
			"Puedo decirte resultados, clasificación, rachas y goleadores de Primera y Segunda.", "¡Hasta luego!" })
	void loNormalPasa(String frase) {
		assertThat(Charla.revisar(List.of(frase), NOMBRES)).contains(frase);
	}

	@ParameterizedTest
	@ValueSource(strings = { "El Oviedo lleva 99 puntos.", "El Oviedo va líder.", "El Oviedo ganó al Sporting.",
			"El Oviedo juega muy bien.", "¿Sabías que el Sporting perdió?", "Las ganó Pedro Sánchez.",
			"El presidente es Pedro Sánchez.", "La capital es París.", "Lleva {oviedo.total.puntos}.",
			"El Oviedo tiene doce goles.", "Mira en http://ejemplo.com." })
	void unDatoNoPasa(String frase) {
		assertThat(Charla.revisar(List.of(frase), NOMBRES)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "saludo", "gracias", "despedida", "ayuda", "comentario" })
	void lasNuestrasTambienCumplen(String motivo) {
		Frases frases = new Frases();
		var enteras = new java.util.ArrayList<>(frases.sumar(Charla.nuestra(motivo)));
		enteras.addAll(frases.acabar(false));
		assertThat(Charla.revisar(enteras, NOMBRES)).isPresent();
	}

}
