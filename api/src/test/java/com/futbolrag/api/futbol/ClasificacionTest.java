package com.futbolrag.api.futbol;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import com.futbolrag.api.futbol.Clasificacion.Marcador;
import com.futbolrag.api.futbol.Clasificacion.Participante;

import org.junit.jupiter.api.Test;

class ClasificacionTest {

	private static final List<Participante> EQUIPOS = Stream.of("a", "b", "c", "d")
		.map(id -> new Participante(id, id.toUpperCase()))
		.toList();

	@Test
	void ordenaPorPuntosDiferenciaYGolesAFavor() {
		// a y c: 3 puntos y +1, c con más goles. b y d: 0 puntos y -1.
		var tabla = Clasificacion.calcular(EQUIPOS,
				List.of(new Marcador("a", "b", 1, 0), new Marcador("c", "d", 3, 2)));

		assertThat(tabla).extracting(Clasificacion.Fila::equipoId).containsExactly("c", "a", "d", "b");
		assertThat(tabla).extracting(Clasificacion.Fila::posicion).containsExactly(1, 2, 3, 4);
		assertThat(tabla).extracting(Clasificacion.Fila::diferencia).containsExactly(1, 1, -1, -1);
		assertThat(tabla).noneMatch(Clasificacion.Fila::desempatePendiente);
	}

	@Test
	void avisaDelDesempateSoloCuandoYaHanJugadoLosDosPartidos() {
		var ida = new Marcador("a", "b", 1, 1);

		assertThat(Clasificacion.calcular(EQUIPOS, List.of(ida))).noneMatch(Clasificacion.Fila::desempatePendiente);
		assertThat(Clasificacion.calcular(EQUIPOS, List.of(ida, new Marcador("b", "a", 0, 0))))
			.filteredOn(Clasificacion.Fila::desempatePendiente)
			.extracting(Clasificacion.Fila::equipoId)
			.containsExactlyInAnyOrder("a", "b");
	}

}
