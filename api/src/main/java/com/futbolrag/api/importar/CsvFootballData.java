package com.futbolrag.api.importar;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.futbolrag.api.Cifras;

/** Lee y revisa un CSV de football-data. O vale entero o se rechaza entero. */
final class CsvFootballData {

	private static final List<String> COLUMNAS = List.of("Div", "Date", "Time", "HomeTeam", "AwayTeam", "FTHG", "FTAG",
			"FTR", "HTHG", "HTAG", "HxG", "AxG", "HS", "AS", "HST", "AST", "HF", "AF", "HC", "AC", "HY", "AY", "HR",
			"AR");

	private static final ZoneId HORA_DE_LA_FUENTE = ZoneId.of("Europe/London");

	private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/uuuu")
		.withResolverStyle(ResolverStyle.STRICT);

	record Fila(String localId, String visitanteId, Instant inicio, Cifras local, Cifras visitante) {
	}

	private final Map<String, Integer> indices = new HashMap<>();

	private String[] campos;

	private int linea;

	/** {@code equipos} va de nombre en football-data a id, solo con los de esa liga y temporada. */
	static List<Fila> leer(String texto, String division, Map<String, String> equipos, LocalDate desde,
			Instant ahora) {
		return new CsvFootballData().revisar(texto, division, equipos, desde, ahora);
	}

	private List<Fila> revisar(String texto, String division, Map<String, String> equipos, LocalDate desde,
			Instant ahora) {
		List<String> lineas = (texto.startsWith("\uFEFF") ? texto.substring(1) : texto).lines().toList();
		if (lineas.isEmpty() || !lineas.getFirst().startsWith("Div")) {
			throw new FicheroRechazado("No es un CSV de football-data: la cabecera no empieza por Div");
		}
		String[] cabecera = lineas.getFirst().split(",", -1);
		for (int i = 0; i < cabecera.length; i++) {
			indices.put(cabecera[i].strip(), i);
		}
		List<String> faltan = COLUMNAS.stream().filter(columna -> !indices.containsKey(columna)).toList();
		if (!faltan.isEmpty()) {
			throw new FicheroRechazado("Faltan columnas: " + String.join(", ", faltan));
		}

		List<Fila> filas = new ArrayList<>();
		Set<String> vistos = new HashSet<>();
		for (linea = 2; linea <= lineas.size(); linea++) {
			String contenido = lineas.get(linea - 1);
			if (contenido.isBlank()) {
				continue;
			}
			campos = contenido.split(",", -1);
			if (campos.length != cabecera.length) {
				throw rechazo("fila cortada o mal formada (" + campos.length + " campos de " + cabecera.length + ")");
			}
			if (!campo("Div").equals(division)) {
				throw rechazo("liga equivocada: «" + campo("Div") + "» en vez de " + division);
			}
			String localId = equipo("HomeTeam", equipos);
			String visitanteId = equipo("AwayTeam", equipos);
			if (localId.equals(visitanteId)) {
				throw rechazo("un equipo juega contra sí mismo");
			}
			if (!vistos.add(localId + "|" + visitanteId)) {
				throw rechazo("partido repetido: " + campo("HomeTeam") + " - " + campo("AwayTeam"));
			}
			LocalDate fecha = fecha();
			if (fecha.isBefore(desde)) {
				throw rechazo("fecha anterior al inicio de la temporada: «" + campo("Date") + "»");
			}
			Instant inicio = inicio(fecha);
			if (inicio.isAfter(ahora)) {
				throw rechazo("partido con resultado en el futuro");
			}
			Cifras local = cifras("FTHG", "HTHG", "HxG", "HS", "HST", "HF", "HC", "HY", "HR");
			Cifras visitante = cifras("FTAG", "HTAG", "AxG", "AS", "AST", "AF", "AC", "AY", "AR");
			if (local.goles() == null || visitante.goles() == null) {
				throw rechazo("goles vacíos");
			}
			int signo = Integer.signum(local.goles() - visitante.goles());
			String esperado = signo > 0 ? "H" : signo < 0 ? "A" : "D";
			if (!campo("FTR").equals(esperado)) {
				throw rechazo("FTR «" + campo("FTR") + "» no cuadra con los goles");
			}
			filas.add(new Fila(localId, visitanteId, inicio, local, visitante));
		}
		return filas;
	}

	private Cifras cifras(String goles, String descanso, String xg, String tiros, String puerta, String faltas,
			String corners, String amarillas, String rojas) {
		return new Cifras(entero(goles), entero(descanso), decimal(xg), entero(tiros), entero(puerta), entero(faltas),
				entero(corners), entero(amarillas), entero(rojas));
	}

	private LocalDate fecha() {
		try {
			return LocalDate.parse(campo("Date"), FECHA);
		}
		catch (DateTimeParseException ex) {
			throw rechazo("fecha ilegible: «" + campo("Date") + "»");
		}
	}

	private Instant inicio(LocalDate fecha) {
		try {
			return fecha.atTime(LocalTime.parse(campo("Time"))).atZone(HORA_DE_LA_FUENTE).toInstant();
		}
		catch (DateTimeParseException ex) {
			throw rechazo("hora ilegible: «" + campo("Time") + "»");
		}
	}

	private String equipo(String columna, Map<String, String> equipos) {
		String id = equipos.get(campo(columna));
		if (id == null) {
			throw rechazo("equipo desconocido: «" + campo(columna) + "»");
		}
		return id;
	}

	/** Vacío es «no se sabe», no cero. */
	private Integer entero(String columna) {
		String valor = campo(columna);
		if (valor.isEmpty()) {
			return null;
		}
		if (!valor.matches("\\d{1,3}")) {
			throw rechazo("valor raro en " + columna + ": «" + valor + "»");
		}
		return Integer.valueOf(valor);
	}

	private BigDecimal decimal(String columna) {
		String valor = campo(columna);
		if (valor.isEmpty()) {
			return null;
		}
		if (!valor.matches("\\d{1,2}(\\.\\d+)?")) {
			throw rechazo("valor raro en " + columna + ": «" + valor + "»");
		}
		// Con dos decimales, como se guarda: así se puede comparar con lo que ya había.
		return new BigDecimal(valor).setScale(2, RoundingMode.HALF_UP);
	}

	private String campo(String columna) {
		return campos[indices.get(columna)].strip();
	}

	private FicheroRechazado rechazo(String motivo) {
		return new FicheroRechazado("Línea " + linea + ": " + motivo);
	}

}
