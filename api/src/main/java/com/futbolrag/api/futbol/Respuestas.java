package com.futbolrag.api.futbol;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Lo que devuelve la API, tal como lo describe {@code openapi.yaml}. */
public final class Respuestas {

	private Respuestas() {
	}

	public record Equipo(String id, String nombre, String escudo) {
	}

	public record Datos(String fuente, LocalDate datosHasta, Instant ultimaComprobacion, boolean antiguo,
			String aviso) {
	}

	public record FilaClasificacion(int posicion, Equipo equipo, int jugados, int puntos, int golesFavor,
			int golesContra, int diferencia, boolean desempatePendiente) {
	}

	public record TablaLiga(String liga, String temporada, Datos datos, List<FilaClasificacion> equipos) {
	}

	public record Resumen(int jugados, int ganados, int empatados, int perdidos, int puntos, int golesFavor,
			int golesContra, BigDecimal xgFavor, BigDecimal xgContra) {
	}

	public record LadoPartido(Equipo equipo, int goles, Integer golesDescanso, BigDecimal xg, Integer tiros,
			Integer tirosPuerta, Integer faltas, Integer corners, Integer amarillas, Integer rojas) {
	}

	public record PartidoJugado(String resultado, Instant inicio, LadoPartido local, LadoPartido visitante) {
	}

	public record ProximoPartido(Instant inicio, Equipo local, Equipo visitante) {
	}

	public record Calendario(String fuente, Instant ultimaComprobacion, boolean antiguo, String aviso,
			ProximoPartido proximo, List<ProximoPartido> sinResultado) {
	}

	public record FichaEquipo(Equipo equipo, String estadio, String liga, String temporada, Integer posicion,
			Datos datos, Resumen total, Resumen casa, Resumen fuera, List<PartidoJugado> ultimosPartidos,
			Calendario calendario) {
	}

	public record PuntoEvolucion(LocalDate fecha, int posicion, int jugados, int puntos) {
	}

	public record Evolucion(Equipo equipo, String liga, String temporada, Datos datos, List<PuntoEvolucion> puntos) {
	}

}
