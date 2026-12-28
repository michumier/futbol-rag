package com.futbolrag.api.chat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Lo que entra y sale de {@code /api/chat}, tal como lo describe {@code openapi.yaml}. */
final class Contrato {

	record Peticion(String pregunta, String equipo, List<Turno> historial) {
	}

	record Turno(String pregunta, List<Llamada> consultas) {
	}

	record Llamada(String herramienta, Map<String, String> parametros) {
	}

	record Buscando(List<String> titulos) {
	}

	record Fuentes(List<Consulta> consultas) {
	}

	record Consulta(String herramienta, Map<String, String> parametros, String titulo, String temporada,
			boolean abierta, List<Dato> datos, List<Origen> origenes, Enlace enlace, Cita articulo) {

		/** De cifras: sin artículo. */
		Consulta(String herramienta, Map<String, String> parametros, String titulo, String temporada,
				boolean abierta, List<Dato> datos, List<Origen> origenes, Enlace enlace) {
			this(herramienta, parametros, titulo, temporada, abierta, datos, origenes, enlace, null);
		}

	}

	/** La versión exacta del artículo de donde sale un texto. */
	record Cita(String titulo, String url, String licencia) {
	}

	record Dato(String etiqueta, String valor) {
	}

	record Origen(String fuente, LocalDate datosHasta, Instant ultimaComprobacion, boolean antiguo, String aviso) {
	}

	record Enlace(String texto, String ruta) {
	}

	record Texto(String texto) {
	}

	/** {@code preguntas}: por cada opción, la pregunta entera con ese equipo. */
	record Fin(String resultado, List<String> opciones, List<String> preguntas, String modelo) {
	}

	record Error(String codigo, String mensaje) {
	}

	private Contrato() {
	}

}
