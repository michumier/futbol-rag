package com.futbolrag.api.chat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.futbolrag.api.futbol.Respuestas.Equipo;

/** Reconoce nombres de equipos en texto. Nunca busca por parecido. */
class Nombres {

	private static final Map<String, String> APODOS = apodos("real-madrid", "madrid", "real-sociedad",
			"la real,sociedad", "real-sociedad-b",
			"sanse,real sociedad b,sociedad b,real b,filial de la real,filial de la real sociedad,"
					+ "filial de real sociedad,filial del real sociedad,filial de la sociedad",
			"atletico-madrid", "atleti,atletico",
			"barcelona", "barsa,barca", "athletic", "athletic,bilbao,athletic de bilbao", "deportivo",
			"depor,coruna,deportivo", "celta", "celta,real celta", "celta-fortuna", "celta b,filial del celta", "espanyol", "espanol,espanyol de barcelona,espanol de barcelona", "rayo",
			"rayo", "racing", "racing", "sporting", "sporting,gijon,real sporting");

	private static final Set<String> ARTICULOS = Set.of("el", "la", "los", "las");

	/** No cuentan al buscar los equipos que contienen unas palabras. */
	private static final Set<String> VACIAS = Set.of("de", "la", "el", "los", "las", "fc", "club");

	private static final int PALABRAS_MAXIMO = 6;

	/** Lo que se sabe de una pregunta: los nombrados de forma clara y los grupos de dudosos. */
	record Menciones(Set<String> exactas, List<List<String>> ambiguas) {
	}

	private final Map<String, Equipo> porId = new LinkedHashMap<>();

	private final Map<String, String> exactos = new HashMap<>();

	Nombres(List<Equipo> equipos) {
		equipos.stream().sorted((a, b) -> a.nombre().compareTo(b.nombre())).forEach(e -> porId.put(e.id(), e));
		APODOS.forEach((apodo, id) -> {
			if (porId.containsKey(id)) {
				exactos.put(apodo, id);
			}
		});
		porId.values().forEach(e -> {
			exactos.put(normalizar(e.id()), e.id());
			exactos.put(normalizar(e.nombre()), e.id());
		});
	}

	Equipo equipo(String id) {
		return porId.get(id);
	}

	/** Los ids que pueden ser «texto»: uno si está claro, varios si es ambiguo, ninguno si no existe. */
	List<String> resolver(String texto) {
		List<String> palabras = palabras(texto);
		String id = exacto(palabras);
		return id != null ? List.of(id) : queContienen(palabras);
	}

	/** Un equipo (o varios, si es dudoso) nombrado entre las palabras {@code desde} y {@code hasta}. */
	record Mencion(int desde, int hasta, List<String> ids) {
	}

	Menciones menciones(String texto) {
		Set<String> exactas = new java.util.LinkedHashSet<>();
		List<List<String>> ambiguas = new ArrayList<>();
		for (Mencion m : posiciones(palabras(texto))) {
			if (m.ids().size() == 1) {
				exactas.add(m.ids().get(0));
			}
			else {
				ambiguas.add(m.ids());
			}
		}
		return new Menciones(exactas, ambiguas);
	}

	/**
	 * Sobre palabras ya normalizadas. Primero los grupos más largos, sin reutilizar palabras. Una
	 * palabra que solo lleva un equipo («Santander», «Vallecano») cuenta como nombrarlo.
	 */
	List<Mencion> posiciones(List<String> palabras) {
		boolean[] usadas = new boolean[palabras.size()];
		List<Mencion> halladas = new ArrayList<>();
		for (boolean soloExactas : new boolean[] { true, false }) {
			for (int largo = PALABRAS_MAXIMO; largo > 0; largo--) {
				for (int i = 0; i + largo <= palabras.size(); i++) {
					if (usada(usadas, i, largo)) {
						continue;
					}
					List<String> grupo = palabras.subList(i, i + largo);
					List<String> ids;
					if (soloExactas) {
						String id = exacto(grupo);
						ids = id == null ? List.of() : List.of(id);
					}
					else {
						ids = queContienen(grupo);
						// Una letra suelta o dos no bastan para señalar a nadie.
						if (ids.size() == 1 && grupo.stream().noneMatch(p -> p.length() > 2 && !VACIAS.contains(p))) {
							ids = List.of();
						}
					}
					if (ids.isEmpty()) {
						continue;
					}
					halladas.add(new Mencion(i, i + largo, ids));
					Arrays.fill(usadas, i, i + largo, true);
				}
			}
		}
		halladas.sort(java.util.Comparator.comparingInt(Mencion::desde));
		return halladas;
	}

	/**
	 * La misma pregunta con el equipo elegido: en lugar del nombre dudoso («el Real») o, si no había
	 * ninguno, detrás. Si ya lo nombraba o no cabe, solo el nombre.
	 */
	String conEquipo(String pregunta, String id, int maximo) {
		String nombre = porId.get(id).nombre();
		String texto = Normalizer.normalize(pregunta, Normalizer.Form.NFC);
		List<String> palabras = new ArrayList<>();
		List<int[]> sitios = new ArrayList<>();
		Matcher palabra = Pattern.compile("[\\p{L}\\p{N}\\p{M}]+").matcher(texto);
		while (palabra.find()) {
			palabras.add(normalizar(palabra.group()));
			sitios.add(new int[] { palabra.start(), palabra.end() });
		}
		List<Mencion> menciones = posiciones(palabras);
		if (menciones.stream().anyMatch(m -> m.ids().equals(List.of(id)))) {
			return nombre;
		}
		String entera = menciones.stream().filter(m -> m.ids().size() > 1 && m.ids().contains(id)).findFirst().map(m -> {
			int desde = m.desde();
			while (desde < m.hasta() - 1 && VACIAS.contains(palabras.get(desde))) {
				desde++;
			}
			return texto.substring(0, sitios.get(desde)[0]) + nombre + texto.substring(sitios.get(m.hasta() - 1)[1]);
		}).orElse(texto + " (" + nombre + ")");
		return entera.codePointCount(0, entera.length()) > maximo ? nombre : entera;
	}

	static String normalizar(String texto) {
		return Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "")
			.replaceAll("[^\\p{L}\\p{N}]+", " ")
			.strip();
	}

	private static List<String> palabras(String texto) {
		String normal = normalizar(texto);
		return normal.isEmpty() ? List.of() : List.of(normal.split(" "));
	}

	/** Contra id, nombre y apodos: tal cual y luego sin el artículo de delante. */
	private String exacto(List<String> palabras) {
		String id = exactos.get(String.join(" ", palabras));
		if (id == null && palabras.size() > 1 && ARTICULOS.contains(palabras.get(0))) {
			id = exactos.get(String.join(" ", palabras.subList(1, palabras.size())));
		}
		return id;
	}

	private List<String> queContienen(List<String> palabras) {
		List<String> buscadas = palabras.stream().filter(p -> !VACIAS.contains(p)).toList();
		// «Por fortuna» no nombra a nadie.
		if (buscadas.isEmpty() || buscadas.equals(List.of("fortuna"))) {
			return List.of();
		}
		return porId.values()
			.stream()
			.filter(e -> palabras(e.nombre()).containsAll(buscadas))
			.map(Equipo::id)
			.toList();
	}

	private static boolean usada(boolean[] usadas, int desde, int largo) {
		for (int i = desde; i < desde + largo; i++) {
			if (usadas[i]) {
				return true;
			}
		}
		return false;
	}

	/** Pares de id y apodos separados por comas. */
	private static Map<String, String> apodos(String... pares) {
		Map<String, String> apodos = new HashMap<>();
		for (int i = 0; i < pares.length; i += 2) {
			for (String apodo : pares[i + 1].split(",")) {
				apodos.put(apodo, pares[i]);
			}
		}
		return apodos;
	}

}
