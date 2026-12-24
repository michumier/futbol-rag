package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.futbol.Respuestas.Equipo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class HiloTest {

	private static final Nombres NOMBRES = new Nombres(List.of(new Equipo("oviedo", "Real Oviedo", null),
			new Equipo("real-madrid", "Real Madrid", null), new Equipo("sporting", "Sporting de Gijón", null)));

	private static final Llamada COMPARAR = new Llamada("comparar",
			Map.of("equipo_a", "oviedo", "equipo_b", "sporting"));

	private static final Llamada PROXIMO = new Llamada("partidos_equipo", Map.of("equipo", "oviedo", "cuales", "proximo"));

	private static final Llamada FICHA = new Llamada("ficha_partido",
			Map.of("equipo", "oviedo", "rival", "sporting", "detalle", "resumen"));

	private static Llamada seguir(Llamada pedida, String pregunta, Llamada... antes) {
		List<Turno> historial = antes.length == 0 ? List.of()
				: List.of(new Turno("lo de antes", List.of(antes)), new Turno("gracias", List.of()));
		return Hilo.seguir(List.of(pedida), new Peticion(pregunta, null, historial), NOMBRES).get(0);
	}

	/** Pasó de verdad: comparó sus temporadas y luego dio el próximo partido. */
	@ParameterizedTest
	@ValueSource(strings = { "cómo quedó el Oviedo con el Sporting", "¿Quién ganó, el Oviedo o el Sporting?",
			"Resultado del Oviedo - Sporting", "el partido del Oviedo contra el Sporting" })
	void comoQuedoEsElPartido(String pregunta) {
		assertThat(seguir(COMPARAR, pregunta)).isEqualTo(FICHA);
	}

	@ParameterizedTest
	@CsvSource({ "el partido,resumen", "me refiero al partido,resumen", "¿y quién ganó?,resumen",
			"¿quién marcó en el partido?,goles" })
	void elPartidoEsDelQueSeHablaba(String pregunta, String detalle) {
		Llamada seguida = seguir(PROXIMO, pregunta, COMPARAR);
		assertThat(seguida.herramienta()).isEqualTo("ficha_partido");
		assertThat(seguida.parametros()).containsEntry("equipo", "oviedo").containsEntry("rival", "sporting")
			.containsEntry("detalle", detalle);
	}

	@Test
	void quienMarcoTrasUnPartidoEsDeEsePartido() {
		var goleadores = new Llamada("goleadores", Map.of("equipo", "oviedo"));
		assertThat(seguir(goleadores, "¿quién marcó?", FICHA).parametros()).containsEntry("rival", "sporting")
			.containsEntry("detalle", "goles");
		var sinRival = new Llamada("ficha_partido", Map.of("equipo", "Oviedo", "detalle", "alineaciones"));
		assertThat(seguir(sinRival, "¿y las alineaciones?", FICHA).parametros()).containsEntry("rival", "sporting")
			.containsEntry("detalle", "alineaciones");
		assertThat(seguir(goleadores, "¿quién marca más goles esta temporada?", FICHA)).isEqualTo(goleadores);
	}

	@Test
	void quienMarcoTrasElUltimoPartidoNoEsElGoleadorDeLaTemporada() {
		var ultimo = new Llamada("ficha_partido", Map.of("equipo", "oviedo", "detalle", "resumen"));
		var goleadores = new Llamada("goleadores", Map.of("equipo", "oviedo"));
		assertThat(seguir(goleadores, "quien marco", ultimo))
			.isEqualTo(new Llamada("ficha_partido", Map.of("equipo", "oviedo", "detalle", "goles")));
		assertThat(seguir(goleadores, "¿y el máximo goleador?", ultimo)).isEqualTo(goleadores);
		var cifras = new Llamada("cifras_equipo", Map.of("equipo", "oviedo", "ambito", "total"));
		assertThat(seguir(cifras, "¿cuántos goles lleva?", ultimo)).isEqualTo(cifras);
	}

	@ParameterizedTest
	@ValueSource(strings = { "¿Cuándo es el próximo partido?", "¿Y el último partido?", "¿Cuándo juega?",
			"¿Cómo quedó el Madrid?", "¿Cuántos puntos llevan?" })
	void loDemasNoSeToca(String pregunta) {
		assertThat(seguir(PROXIMO, pregunta, COMPARAR)).isEqualTo(PROXIMO);
	}

	@Test
	void compararSigueSiendoComparar() {
		for (String pregunta : List.of("Compara el Oviedo y el Sporting", "¿Quién ha ganado más, el Oviedo o el Sporting?",
				"¿Quién lleva más puntos, el Oviedo o el Sporting?")) {
			assertThat(seguir(COMPARAR, pregunta)).isEqualTo(COMPARAR);
		}
		assertThat(seguir(PROXIMO, "el partido")).isEqualTo(PROXIMO);
	}

}
