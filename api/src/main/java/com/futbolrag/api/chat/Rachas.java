package com.futbolrag.api.chat;

import java.util.List;

/** Las rachas de ahora mismo, contadas desde el último partido hacia atrás, y los cinco últimos. */
record Rachas(int partidos, int sinPerder, int sinGanar, int victorias, int derrotas, int ultimos, int ganados,
		int empatados, int perdidos) {

	private static final int ULTIMOS = 5;

	/** {@code resultados}: V, E o D, del primero al último. */
	static Rachas de(List<Character> resultados) {
		List<Character> alReves = resultados.reversed();
		List<Character> ultimos = alReves.stream().limit(ULTIMOS).toList();
		return new Rachas(resultados.size(), seguidos(alReves, "VE"), seguidos(alReves, "ED"), seguidos(alReves, "V"),
				seguidos(alReves, "D"), ultimos.size(), cuantos(ultimos, 'V'), cuantos(ultimos, 'E'),
				cuantos(ultimos, 'D'));
	}

	int puntos() {
		return ganados * 3 + empatados;
	}

	private static int seguidos(List<Character> resultados, String cuales) {
		return (int) resultados.stream().takeWhile(r -> cuales.indexOf(r) >= 0).count();
	}

	private static int cuantos(List<Character> resultados, char cual) {
		return (int) resultados.stream().filter(r -> r == cual).count();
	}

}
