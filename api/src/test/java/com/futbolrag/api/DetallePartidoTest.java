package com.futbolrag.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.futbolrag.api.DetallePartido.Evento;
import com.futbolrag.api.DetallePartido.Persona;

import org.junit.jupiter.api.Test;

/** Partidos y jugadores INVENTADOS. El local es el equipo 1 y el visitante, el 2. */
class DetallePartidoTest {

	@Test
	void interpretaCadaTipoYNoSumaLoQueNoEsGol() {
		var detalle = detalle(eventos(evento(1, "46", "Goal", 10, "Uno", 11, "asist", "Dos"),
				evento(1, "45+2", "Penalty", 10, "Uno", null, null, null),
				evento(2, "50", "Own Goal", 20, "Contrario", null, null, null),
				evento(1, "51", "Missed Penalty", 10, "Uno", null, null, null),
				evento(2, "52", "VAR Goal Cancelled - offside", 20, "Contrario", null, null, null),
				evento(1, "60", "Substitution", 10, "Uno", 12, "substituted", "Tres"),
				evento(1, "61", "VAR Goal Confirmed", 10, "Uno", null, null, null),
				evento(1, "62", "Algo Nuevo", 10, "Uno", null, null, null),
				evento(2, "9", "Red Card", null, "Mister", null, null, null)), null, 2, 1, 0);

		var eventos = detalle.cronologia().eventos();
		assertThat(detalle.cronologia().estado()).isEqualTo("disponible");
		assertThat(eventos).extracting(Evento::minuto).containsExactly("9", "45+2", "46", "50", "51", "52", "60");
		assertThat(eventos).extracting(Evento::tipo)
			.containsExactly("roja", "penalti", "gol", "propia", "penalti-fallado", "gol-anulado", "cambio");
		// En propia puerta, el equipo es el que se beneficia.
		assertThat(eventos.get(3).lado()).isEqualTo("visitante");
		assertThat(eventos.get(0).jugador()).isEqualTo(new Persona(null, "Mister"));
		assertThat(eventos.get(2).asistencia()).isEqualTo(new Persona(11L, "Dos"));
		assertThat(eventos.get(6).entra()).isEqualTo(new Persona(12L, "Tres"));
		assertThat(eventos.get(6).asistencia()).isNull();
	}

	@Test
	void siLosGolesNoSumanElMarcadorNoSeEnviaNingunEvento() {
		String unGol = eventos(evento(1, "3", "Goal", 10, "Uno", null, null, null));

		var pendiente = detalle(unGol, null, 2, 0, 1);
		assertThat(pendiente.cronologia().estado()).isEqualTo("pendiente");
		assertThat(pendiente.cronologia().eventos()).isEmpty();
		assertThat(detalle(unGol, null, 0, 1, 4).cronologia().estado()).isEqualTo("no-disponible");
		// Un evento de un tercer equipo tampoco vale.
		assertThat(detalle(eventos(evento(3, "3", "Goal", 10, "Uno", null, null, null)), null, 0, 0, 0).cronologia()
			.estado()).isEqualTo("pendiente");
		assertThat(detalle("{\"message\":\"no\"}", null, 0, 0, 0).cronologia().estado()).isEqualTo("pendiente");
	}

	@Test
	void unaCronologiaVaciaNoCuadraNiEnUnCeroACero() {
		assertThat(detalle("[]", null, 0, 0, 0).cronologia().estado()).isEqualTo("pendiente");
		assertThat(detalle("[]", null, 0, 0, 4).cronologia().estado()).isEqualTo("no-disponible");
	}

	@Test
	void avisaSoloSiFaltanTarjetas() {
		String una = eventos(evento(1, "3", "Yellow Card", 10, "Uno", null, null, null),
				evento(2, "4", "Yellow Card", 20, "Contrario", null, null, null));
		assertThat(DetallePartido.de(una, null, 1, 2, cifras(0, 2), cifras(0, 1), 0).cronologia().faltanTarjetas())
			.isTrue();
		// Tener de más suele ser un entrenador.
		assertThat(DetallePartido.de(una, null, 1, 2, cifras(0, 0), cifras(0, null), 0).cronologia().faltanTarjetas())
			.isFalse();
	}

	@Test
	void alineacionConNombresArregladosIdsNulosYDibujoDesconocido() {
		String alineacion = alineacion(1, "Unknown", "Jos\u00c3\u00a9", 2, 11);
		var detalle = detalle(eventos(evento(1, "3", "Goal", 100, "J. Uno", null, "asist", "Sin\u00b7  Id")), alineacion, 1,
				0, 0);

		var local = detalle.alineaciones().local();
		assertThat(detalle.alineaciones().estado()).isEqualTo("disponible");
		assertThat(local.sistema()).isNull();
		assertThat(local.titulares()).hasSize(2);
		assertThat(local.titulares().getFirst().getFirst().nombre()).isEqualTo("Jos\u00e9");
		assertThat(local.banquillo().getFirst().id()).isNull();
		assertThat(local.banquillo().getFirst().dorsal()).isNull();
		var gol = detalle.cronologia().eventos().getFirst();
		// El nombre de la alineación manda; sin id se usa el del evento.
		assertThat(gol.jugador()).isEqualTo(new Persona(100L, "Jos\u00e9"));
		assertThat(gol.asistencia()).isEqualTo(new Persona(null, "Sin Id"));
	}

	@Test
	void sinOnceTitularesOConOtroEquipoNoHayAlineacion() {
		assertThat(detalle(null, alineacion(1, "4-4-2", "Uno", 2, 10), 0, 0, 0).alineaciones().estado())
			.isEqualTo("pendiente");
		var otro = detalle(null, alineacion(9, "4-4-2", "Uno", 2, 11), 0, 0, 4).alineaciones();
		assertThat(otro.estado()).isEqualTo("no-disponible");
		assertThat(otro.local()).isNull();
	}

	private static DetallePartido detalle(String eventos, String alineacion, int local, int visitante, int intentos) {
		return DetallePartido.de(eventos, alineacion, 1, 2, cifras(local, null), cifras(visitante, null), intentos);
	}

	private static Cifras cifras(int goles, Integer amarillas) {
		return new Cifras(goles, null, BigDecimal.ONE, null, null, null, null, amarillas, null);
	}

	private static String eventos(String... eventos) {
		return "[" + String.join(",", eventos) + "]";
	}

	/** {@code campo} es «asist» (asistencia) o «substituted» (quien entra). */
	private static String evento(int equipo, String minuto, String tipo, Integer jugador, String nombre,
			Integer otroId, String campo, String otro) {
		String segundo = campo == null ? ""
				: ",\"%s\":\"%s\"".formatted(campo.equals("asist") ? "assist" : campo, otro);
		return "{\"team\":{\"id\":%d},\"time\":\"%s\",\"type\":\"%s\",\"playerId\":%s,\"player\":\"%s\",\"assistingPlayerId\":%s%s}"
			.formatted(equipo, minuto, tipo, jugador, nombre, otroId, segundo);
	}

	private static String alineacion(int localId, String formacion, String primero, int visitanteId, int titulares) {
		return "{\"homeTeam\":%s,\"awayTeam\":%s}".formatted(equipo(localId, formacion, primero, 100, titulares),
				equipo(visitanteId, "4-4-2", "Contrario", 200, titulares));
	}

	private static String equipo(int id, String formacion, String primero, int base, int titulares) {
		List<String> resto = new ArrayList<>();
		for (int i = 1; i < titulares; i++) {
			resto.add("{\"id\":%d,\"name\":\"Jugador %d\",\"number\":%d}".formatted(base + i, base + i, i));
		}
		return """
				{"id":%d,"formation":"%s","initialLineup":[[{"id":%d,"name":"%s","number":1}],[%s]],
				 "substitutes":[{"id":null,"name":"Suplente","number":null}]}
				""".formatted(id, formacion, base, primero, String.join(",", resto));
	}

}
