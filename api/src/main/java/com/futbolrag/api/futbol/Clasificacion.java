package com.futbolrag.api.futbol;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * La tabla a partir de los resultados, sin base de datos. La usan la tabla de hoy y la evolución.
 * No aplica sanciones ni el desempate por enfrentamientos directos.
 */
final class Clasificacion {

	record Participante(String id, String nombre) {
	}

	record Marcador(String localId, String visitanteId, int golesLocal, int golesVisitante) {
	}

	record Fila(int posicion, String equipoId, int jugados, int puntos, int golesFavor, int golesContra,
			int diferencia, boolean desempatePendiente) {
	}

	private static final class Suma {

		final Participante equipo;

		int jugados;

		int puntos;

		int favor;

		int contra;

		Suma(Participante equipo) {
			this.equipo = equipo;
		}

		void sumar(int marcados, int recibidos) {
			jugados++;
			puntos += marcados > recibidos ? 3 : marcados == recibidos ? 1 : 0;
			favor += marcados;
			contra += recibidos;
		}

	}

	private Clasificacion() {
	}

	static List<Fila> calcular(Collection<Participante> equipos, Collection<Marcador> partidos) {
		Map<String, Suma> sumas = new HashMap<>();
		equipos.forEach(equipo -> sumas.put(equipo.id(), new Suma(equipo)));
		Set<String> cruces = new HashSet<>();
		for (Marcador partido : partidos) {
			sumas.get(partido.localId()).sumar(partido.golesLocal(), partido.golesVisitante());
			sumas.get(partido.visitanteId()).sumar(partido.golesVisitante(), partido.golesLocal());
			cruces.add(partido.localId() + "|" + partido.visitanteId());
		}
		Comparator<Suma> orden = Comparator.<Suma>comparingInt(s -> -s.puntos)
			.thenComparingInt(s -> s.contra - s.favor)
			.thenComparingInt(s -> -s.favor)
			.thenComparing(s -> s.equipo.nombre());
		List<Suma> ordenadas = sumas.values().stream().sorted(orden).toList();

		List<Fila> tabla = new ArrayList<>();
		for (Suma suma : ordenadas) {
			String id = suma.equipo.id();
			boolean pendiente = ordenadas.stream()
				.anyMatch(otra -> otra != suma && otra.puntos == suma.puntos
						&& cruces.contains(id + "|" + otra.equipo.id())
						&& cruces.contains(otra.equipo.id() + "|" + id));
			tabla.add(new Fila(tabla.size() + 1, id, suma.jugados, suma.puntos, suma.favor, suma.contra,
					suma.favor - suma.contra, pendiente));
		}
		return tabla;
	}

}
