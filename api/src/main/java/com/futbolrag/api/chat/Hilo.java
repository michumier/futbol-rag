package com.futbolrag.api.chat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Turno;

/**
 * Entiende de qué partido se habla cuando el modelo no lo hace: «¿Cómo quedó el Oviedo con el
 * Sporting?» no pide comparar sus temporadas, y después «el partido» o «¿quién marcó?» son de ese.
 */
final class Hilo {

	private static final Pattern UN_PARTIDO = Pattern.compile("\\b(quedo|quedaron|acabo|acabaron|termino|terminaron"
			+ "|resultado|marcador|partido|derbi|gano|ganaron|perdio|perdieron|empato|empataron)\\b");

	private static final Pattern GOLES = Pattern.compile("\\b(marco|marcaron|goles|gol|goleador(es)?|metio|metieron)\\b");

	private static final Pattern ALINEACION = Pattern.compile("\\b(alineacion(es)?|once|titulares|suplentes)\\b");

	/** Pide otra cosa: uno que no se ha jugado, o las cifras de los dos. */
	private static final Pattern OTRA_COSA = Pattern.compile("\\b(proximo|siguiente|cuando|juegan?|jugaran?|hoy|manana"
			+ "|semana|mas|menos|mejor|peor|compara|comparar|comparame|temporada|liga)\\b");

	private static final Pattern DE_LA_TEMPORADA = Pattern.compile("\\b(lleva[ns]?|maxim[oa]s?|pichichi|goleador(es)?)\\b");

	private static final Pattern ULTIMO = Pattern.compile("\\bultim[oa]s?\\b");

	static List<Llamada> seguir(List<Llamada> pedidas, Peticion peticion, Nombres nombres) {
		String pregunta = Nombres.normalizar(peticion.pregunta());
		Nombres.Menciones menciones = nombres.menciones(peticion.pregunta());
		if (pedidas.size() > 1 || !menciones.ambiguas().isEmpty() || OTRA_COSA.matcher(pregunta).find()) {
			return pedidas;
		}
		Llamada pedida = pedidas.isEmpty() ? new Llamada("", Map.of()) : pedidas.get(0);
		boolean ficha = pedida.herramienta().equals("ficha_partido");
		List<String> dichos = List.copyOf(menciones.exactas());
		if (dichos.size() == 2) {
			return !ficha && deUnPartido(pregunta) ? List.of(ficha(dichos, Map.of(), pregunta)) : pedidas;
		}
		if (!dichos.isEmpty() || ULTIMO.matcher(pregunta).find()) {
			return pedidas;
		}
		Llamada antes = ultima(peticion.historial());
		if (antes == null) {
			return pedidas;
		}
		// «¿Quién marcó?» tras hablar de un partido es de ese, no de la temporada.
		boolean detalleDeAquel = antes.herramienta().equals("ficha_partido") && !ficha
				&& !pedida.herramienta().equals("cifras_equipo") && !DE_LA_TEMPORADA.matcher(pregunta).find()
				&& (GOLES.matcher(pregunta).find() || ALINEACION.matcher(pregunta).find());
		if (detalleDeAquel) {
			Map<String, String> parametros = new LinkedHashMap<>(antes.parametros());
			parametros.put("detalle", detalle(pregunta));
			return List.of(new Llamada("ficha_partido", parametros));
		}
		List<String> pareja = pareja(antes);
		if (pareja.size() != 2) {
			return pedidas;
		}
		if (ficha) {
			List<String> suyo = pedida.parametros().containsKey("equipo")
					? nombres.resolver(pedida.parametros().get("equipo")) : List.of();
			if (pedida.parametros().containsKey("rival") || (!suyo.isEmpty() && !pareja.containsAll(suyo))) {
				return pedidas;
			}
			Map<String, String> parametros = new LinkedHashMap<>(ficha(pareja, antes.parametros(), "").parametros());
			parametros.put("detalle", pedida.parametros().getOrDefault("detalle", "resumen"));
			return List.of(new Llamada("ficha_partido", parametros));
		}
		return deUnPartido(pregunta) ? List.of(ficha(pareja, antes.parametros(), pregunta)) : pedidas;
	}

	private static boolean deUnPartido(String pregunta) {
		return UN_PARTIDO.matcher(pregunta).find();
	}

	private static Llamada ficha(List<String> pareja, Map<String, String> antes, String pregunta) {
		Map<String, String> parametros = new LinkedHashMap<>();
		parametros.put("equipo", pareja.get(0));
		parametros.put("rival", pareja.get(1));
		if (antes.containsKey("sede")) {
			parametros.put("sede", antes.get("sede"));
		}
		parametros.put("detalle", detalle(pregunta));
		return new Llamada("ficha_partido", parametros);
	}

	private static String detalle(String pregunta) {
		return GOLES.matcher(pregunta).find() ? "goles" : ALINEACION.matcher(pregunta).find() ? "alineaciones" : "resumen";
	}

	/** Lo último que se consultó. Un «gracias» en medio no corta el hilo. */
	private static Llamada ultima(List<Turno> historial) {
		for (int i = historial.size() - 1; i >= 0; i--) {
			List<Llamada> consultas = historial.get(i).consultas();
			if (!consultas.isEmpty()) {
				return consultas.get(consultas.size() - 1);
			}
		}
		return null;
	}

	private static List<String> pareja(Llamada llamada) {
		List<String> ids = new ArrayList<>();
		Set<String> claves = llamada.herramienta().equals("comparar") ? Set.of("equipo_a", "equipo_b")
				: Set.of("equipo", "rival");
		claves.stream().sorted().map(llamada.parametros()::get).filter(id -> id != null).forEach(ids::add);
		return ids;
	}

	private Hilo() {
	}

}
