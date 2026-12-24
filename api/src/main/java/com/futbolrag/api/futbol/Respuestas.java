package com.futbolrag.api.futbol;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.futbolrag.api.DetallePartido.Alineaciones;
import com.futbolrag.api.DetallePartido.Cronologia;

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

	/** {@code jornada} es null si no la sabemos. */
	public record PartidoJugado(Integer jornada, Instant inicio, LadoPartido local, LadoPartido visitante) {
	}

	public record ListaPartidos(String liga, String temporada, Datos datos, List<PartidoJugado> partidos) {
	}

	/** Por partido, con los que tienen el dato. */
	public record Media(BigDecimal xg, BigDecimal tiros, BigDecimal tirosPuerta, BigDecimal corners) {
	}

	public record LadoFicha(LadoPartido cifras, Integer posicionAntes, int posicionDespues, Media media) {
	}

	public record Detalle(String fuente, Instant consultado, Cronologia cronologia, Alineaciones alineaciones) {
	}

	public record FichaPartido(String liga, String temporada, Integer jornada, Instant inicio, String estadio,
			Datos datos, LadoFicha local, LadoFicha visitante, Detalle detalle) {
	}

	public record ProximoPartido(Instant inicio, Equipo local, Equipo visitante) {
	}

	public record Calendario(String fuente, Instant ultimaComprobacion, boolean antiguo, String aviso,
			ProximoPartido proximo, List<ProximoPartido> sinResultado) {
	}

	public record FichaEquipo(Equipo equipo, String estadio, String liga, String temporada, Integer posicion,
			Datos datos, Resumen total, Resumen casa, Resumen fuera, Media media, Calendario calendario) {
	}

	public record Goleador(String nombre, int goles, int penaltis) {
	}

	/**
	 * {@code completos}: partidos de los que se sabe quién marcó sus goles. {@code propiaPuerta}: goles a
	 * favor que metió un rival. {@code sinIdentificar}: goles sin nombre en la fuente.
	 */
	public record Goleadores(Equipo equipo, String liga, String temporada, Datos datos, int jugados, int completos,
			Instant consultado, int propiaPuerta, int sinIdentificar, List<Goleador> jugadores) {
	}

	public record PuntoEvolucion(LocalDate fecha, int posicion, int jugados, int puntos) {
	}

	public record Evolucion(Equipo equipo, String liga, String temporada, Datos datos, List<PuntoEvolucion> puntos) {
	}

}
