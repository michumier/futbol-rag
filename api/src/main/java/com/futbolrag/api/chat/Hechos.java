package com.futbolrag.api.chat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lo que sabe el código de cada hueco, para atarlo a su dueño. {@code duenos}: de qué equipos es; sin
 * apuntar, del que abre la clave. {@code resultados}: en los huecos de un partido, cómo quedó cada
 * uno (V, E o D). {@code lideres}: los que van primeros y en qué liga.
 */
record Hechos(Map<String, List<String>> duenos, Map<String, Map<String, Character>> resultados,
		Map<String, String> lideres) {

	Hechos() {
		this(new HashMap<>(), new HashMap<>(), new HashMap<>());
	}

	void sumar(Hechos otros) {
		duenos.putAll(otros.duenos);
		resultados.putAll(otros.resultados);
		lideres.putAll(otros.lideres);
	}

}
