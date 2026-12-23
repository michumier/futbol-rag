package com.futbolrag.api;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Goles, tarjetas, cambios y alineaciones de un partido a partir de lo guardado de Highlightly, sin
 * base de datos. La usan el importador (¿falta algo?) y la API: así no se contradicen.
 */
public record DetallePartido(Cronologia cronologia, Alineaciones alineaciones) {

	public static final int MAXIMO_INTENTOS = 4;

	public static final String DISPONIBLE = "disponible";

	public static final String PENDIENTE = "pendiente";

	public static final String NO_DISPONIBLE = "no-disponible";

	public record Cronologia(String estado, boolean faltanTarjetas, List<Evento> eventos) {
	}

	public record Evento(String minuto, String lado, String tipo, Persona jugador, Persona asistencia, Persona entra) {
	}

	public record Persona(Long id, String nombre) {
	}

	public record Alineaciones(String estado, Alineacion local, Alineacion visitante) {
	}

	public record Alineacion(String sistema, List<List<Jugador>> titulares, List<Jugador> banquillo) {
	}

	public record Jugador(Long id, String nombre, Integer dorsal) {
	}

	private static final Logger log = LoggerFactory.getLogger(DetallePartido.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Pattern MINUTO = Pattern.compile("(\\d{1,3})(?:\\+(\\d{1,3}))?");

	private static final String LOCAL = "local";

	private static final String VISITANTE = "visitante";

	/** Un evento con su minuto en números, para ordenar. */
	private record Ordenado(int base, int anadido, Evento evento) {
	}

	public boolean cuadraCronologia() {
		return DISPONIBLE.equals(cronologia.estado());
	}

	public boolean cuadraAlineaciones() {
		return DISPONIBLE.equals(alineaciones.estado());
	}

	public boolean completo() {
		return cuadraCronologia() && cuadraAlineaciones();
	}

	/**
	 * @param eventos respuesta de {@code /events/{id}}, o null
	 * @param alineacion respuesta de {@code /lineups/{id}}, o null
	 * @param local cifras de football-data: el marcador y las tarjetas
	 */
	public static DetallePartido de(String eventos, String alineacion, long localId, long visitanteId, Cifras local,
			Cifras visitante, int intentos) {
		String sinDatos = intentos < MAXIMO_INTENTOS ? PENDIENTE : NO_DISPONIBLE;
		JsonNode equipos = leer(alineacion);
		return new DetallePartido(
				cronologia(leer(eventos), nombres(equipos), localId, visitanteId, local, visitante, sinDatos),
				alineaciones(equipos, localId, visitanteId, sinDatos));
	}

	private static JsonNode leer(String json) {
		return JSON.readTree(json == null ? "null" : json);
	}

	private static Cronologia cronologia(JsonNode eventos, Map<Long, String> nombres, long localId, long visitanteId,
			Cifras local, Cifras visitante, String sinDatos) {
		Cronologia sinCuadrar = new Cronologia(sinDatos, false, List.of());
		// Una lista vacía no cuadra ni en un 0-0: puede que la fuente aún no la tenga.
		if (!eventos.isArray() || eventos.isEmpty()) {
			return sinCuadrar;
		}
		List<Ordenado> ordenados = new ArrayList<>();
		for (JsonNode evento : eventos) {
			Long equipo = entero(evento.path("team"), "id");
			if (equipo == null || (equipo != localId && equipo != visitanteId)) {
				return sinCuadrar;
			}
			String lado = equipo == localId ? LOCAL : VISITANTE;
			String tipo = tipo(texto(evento, "type"));
			if (tipo == null) {
				continue;
			}
			String minuto = texto(evento, "time");
			Matcher partes = MINUTO.matcher(minuto == null ? "" : minuto.strip());
			if (!partes.matches()) {
				// Si es un gol, los goles dejan de sumar el marcador y no se enseña nada.
				log.warn("Highlightly: se omite un evento sin minuto legible: {}", minuto);
				continue;
			}
			ordenados.add(new Ordenado(Integer.parseInt(partes.group(1)),
					partes.group(2) == null ? 0 : Integer.parseInt(partes.group(2)),
					evento(evento, partes.group(), lado, tipo, nombres)));
		}
		// La ordenación es estable: a igual minuto queda el orden de la fuente.
		ordenados.sort(Comparator.comparingInt(Ordenado::base).thenComparingInt(Ordenado::anadido));
		List<Evento> lista = ordenados.stream().map(Ordenado::evento).toList();
		if (goles(lista, LOCAL) != local.goles() || goles(lista, VISITANTE) != visitante.goles()) {
			return sinCuadrar;
		}
		boolean faltan = faltan(lista, LOCAL, local) || faltan(lista, VISITANTE, visitante);
		return new Cronologia(DISPONIBLE, faltan, lista);
	}

	/** Nuestro nombre del tipo de evento, o null si no se enseña. */
	private static String tipo(String type) {
		if (type != null && type.startsWith("VAR Goal Cancelled")) {
			return "gol-anulado";
		}
		return switch (type == null ? "" : type) {
			case "Goal" -> "gol";
			case "Penalty" -> "penalti";
			case "Own Goal" -> "propia";
			case "Missed Penalty" -> "penalti-fallado";
			case "Yellow Card" -> "amarilla";
			case "Red Card" -> "roja";
			case "Substitution" -> "cambio";
			case "VAR Penalty", "VAR Penalty Cancelled", "VAR Goal Confirmed" -> null;
			default -> {
				log.warn("Highlightly: tipo de evento desconocido: {}", type);
				yield null;
			}
		};
	}

	private static Evento evento(JsonNode evento, String minuto, String lado, String tipo, Map<Long, String> nombres) {
		Persona jugador = persona(entero(evento, "playerId"), texto(evento, "player"), nombres);
		if (jugador == null) {
			jugador = new Persona(null, "Sin identificar");
		}
		// En la fuente, el segundo jugador es quien asiste en un gol y quien entra en un cambio.
		Long otroId = entero(evento, "assistingPlayerId");
		Persona asistencia = tipo.equals("gol") ? persona(otroId, texto(evento, "assist"), nombres) : null;
		Persona entra = tipo.equals("cambio") ? persona(otroId, texto(evento, "substituted"), nombres) : null;
		return new Evento(minuto, lado, tipo, jugador, asistencia, entra);
	}

	/** El nombre de la alineación si coincide el id; si no, el del evento. Null si no hay ninguno. */
	private static Persona persona(Long id, String nombre, Map<Long, String> nombres) {
		String bueno = id == null ? null : nombres.get(id);
		if (bueno == null) {
			bueno = limpio(nombre);
		}
		return bueno == null ? null : new Persona(id, bueno);
	}

	private static long goles(List<Evento> eventos, String lado) {
		return contar(eventos, lado, "gol") + contar(eventos, lado, "penalti") + contar(eventos, lado, "propia");
	}

	private static long contar(List<Evento> eventos, String lado, String tipo) {
		return eventos.stream().filter(e -> e.lado().equals(lado) && e.tipo().equals(tipo)).count();
	}

	/** Solo si hay menos que en football-data: las de más suelen ser de entrenadores. */
	private static boolean faltan(List<Evento> eventos, String lado, Cifras cifras) {
		return (cifras.amarillas() != null && contar(eventos, lado, "amarilla") < cifras.amarillas())
				|| (cifras.rojas() != null && contar(eventos, lado, "roja") < cifras.rojas());
	}

	private static Alineaciones alineaciones(JsonNode equipos, long localId, long visitanteId, String sinDatos) {
		JsonNode local = equipos.path("homeTeam");
		JsonNode visitante = equipos.path("awayTeam");
		if (!Long.valueOf(localId).equals(entero(local, "id"))
				|| !Long.valueOf(visitanteId).equals(entero(visitante, "id")) || titulares(local) != 11
				|| titulares(visitante) != 11) {
			return new Alineaciones(sinDatos, null, null);
		}
		return new Alineaciones(DISPONIBLE, alineacion(local), alineacion(visitante));
	}

	private static int titulares(JsonNode equipo) {
		int total = 0;
		for (JsonNode linea : equipo.path("initialLineup")) {
			total += linea.size();
		}
		return total;
	}

	private static Alineacion alineacion(JsonNode equipo) {
		String sistema = texto(equipo, "formation");
		List<List<Jugador>> titulares = new ArrayList<>();
		for (JsonNode linea : equipo.path("initialLineup")) {
			titulares.add(jugadores(linea));
		}
		return new Alineacion(sistema == null || sistema.isBlank() || sistema.equals("Unknown") ? null : sistema,
				titulares, jugadores(equipo.path("substitutes")));
	}

	private static List<Jugador> jugadores(JsonNode lista) {
		List<Jugador> jugadores = new ArrayList<>();
		for (JsonNode jugador : lista) {
			String nombre = limpio(texto(jugador, "name"));
			Long dorsal = entero(jugador, "number");
			jugadores.add(new Jugador(entero(jugador, "id"), nombre == null ? "Sin identificar" : nombre,
					dorsal == null ? null : dorsal.intValue()));
		}
		return jugadores;
	}

	/** Id → nombre de todos los de la alineación. Sin id no se puede saber quién es. */
	private static Map<Long, String> nombres(JsonNode equipos) {
		Map<Long, String> nombres = new HashMap<>();
		for (String lado : List.of("homeTeam", "awayTeam")) {
			List<Jugador> todos = new ArrayList<>(jugadores(equipos.path(lado).path("substitutes")));
			equipos.path(lado).path("initialLineup").forEach(linea -> todos.addAll(jugadores(linea)));
			todos.stream()
				.filter(j -> j.id() != null && !j.nombre().equals("Sin identificar"))
				.forEach(j -> nombres.put(j.id(), j.nombre()));
		}
		return nombres;
	}

	/** Arregla la codificación rota («Ã©» → «é»), los puntos medios y los espacios de más. */
	private static String limpio(String nombre) {
		if (nombre == null) {
			return null;
		}
		String texto = nombre;
		if ((texto.contains("\u00c3") || texto.contains("\u00c2"))
				&& StandardCharsets.ISO_8859_1.newEncoder().canEncode(texto)) {
			String releido = new String(texto.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
			if (!releido.contains("\ufffd")) {
				texto = releido;
			}
		}
		texto = texto.replace('\u00b7', ' ').replaceAll("\\s+", " ").strip();
		return texto.isEmpty() ? null : texto;
	}

	private static String texto(JsonNode nodo, String campo) {
		JsonNode valor = nodo.path(campo);
		return valor.isString() ? valor.stringValue() : null;
	}

	private static Long entero(JsonNode nodo, String campo) {
		JsonNode valor = nodo.path(campo);
		return valor.isIntegralNumber() ? valor.asLong() : null;
	}

}
