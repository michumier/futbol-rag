package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class RachasTest {

	private static Rachas de(String resultados) {
		return Rachas.de(resultados.chars().mapToObj(c -> (char) c).toList());
	}

	@Test
	void seCuentaDesdeElUltimoHaciaAtras() {
		assertThat(de("VVDEVV")).isEqualTo(new Rachas(6, 3, 0, 2, 0, 5, 3, 1, 1));
		assertThat(de("VDED")).isEqualTo(new Rachas(4, 0, 3, 0, 1, 4, 1, 1, 2));
	}

	@Test
	void losPuntosDeLosUltimosYSinPartidos() {
		assertThat(de("VVDEVV").puntos()).isEqualTo(10);
		assertThat(Rachas.de(List.of())).isEqualTo(new Rachas(0, 0, 0, 0, 0, 0, 0, 0, 0));
	}

}
