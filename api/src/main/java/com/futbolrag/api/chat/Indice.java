package com.futbolrag.api.chat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import com.futbolrag.api.Articulo;

/**
 * Los artículos en trozos y la búsqueda por palabras (BM25), en memoria: son unos cientos. En las
 * pruebas acertó más que la búsqueda por significado con un modelo pequeño (31 de 36 contra 22).
 */
final class Indice {

	/** Un trozo dentro de una sección, con frases enteras. */
	record Trozo(Articulo articulo, String seccion, String texto) {
	}

	private static final int LARGO = 700;

	private static final int MINIMO = 80;

	private static final Pattern TITULO = Pattern.compile("=+ (.*?) =+");

	private static final Pattern SIN_TEXTO = Pattern.compile("(Notas|Referencias|Bibliograf|Enlaces|Véase|Fuentes).*");

	private static final Pattern ENTRE_FRASES = Pattern.compile("(?<=[.!?])\\s+(?=[\\p{Lu}«¿¡])");

	/** No dicen de qué va la pregunta. */
	private static final Set<String> VACIAS = Set.of("que", "cual", "cuando", "donde", "quien", "como", "cuanto",
			"cuanta", "cuantos", "cuantas", "para", "desde", "este", "esta", "tiene", "fue", "los", "las", "del", "con",
			"por", "una", "uno", "sus");

	private static final Pattern FINAL = Pattern.compile("(aciones|acion|adores|ador|ados|adas|ado|ada|idos|idas|ido"
			+ "|ida|aron|ieron|ando|iendo|es|os|as|o|a|e|s)$");

	/** Lo que la gente dice de otra forma que Wikipedia. Cuentan la mitad que las palabras de la pregunta. */
	private static final List<Set<String>> SINONIMOS = List
		.of("campo estadio recinto", "gente espectadores aforo capacidad localidades caben entra",
				"nacio fundo fundacion fundado origenes registrada", "fundaron fundadores fundar fundacion",
				"apodo apelativo sobrenombre conocidos", "dibujo diseño arquitecto proyecto obra",
				"quiebra deudas economica desaparicion crisis", "entrena entrenamiento ciudad deportiva",
				"fundo fundacion fundado fundaron nacio constituyo creacion creado oficialmente",
				"goleador goles maximo", "camiseta indumentaria uniforme equipacion color",
				"viste vestimenta camiseta uniforme equipacion indumentaria", "titulo corona rey",
				"ligas campeonatos titulos palmares", "actual nuevo", "filial cantera")
		.stream()
		.map(grupo -> Set.copyOf(raices(grupo)))
		.toList();

	private static final double PESO_SINONIMO = 0.5;

	/** Lo que se habló antes ayuda a entender «¿y quién lo diseñó?», pero manda lo de ahora. */
	private static final double PESO_ANTES = 0.4;

	private static final double PESO_PREFERIDO = 1.2;

	/** La introducción dice qué es cada cosa, que es lo que más se pregunta. */
	private static final double PESO_INTRODUCCION = 1.3;

	private static final String INTRODUCCION = "Introducción";

	private final List<Trozo> trozos;

	private final List<Map<String, Integer>> cuentas = new ArrayList<>();

	private final int[] largos;

	private final double largoMedio;

	private final Map<String, Integer> enCuantos = new HashMap<>();

	Indice(List<Trozo> trozos) {
		this.trozos = List.copyOf(trozos);
		for (Trozo t : trozos) {
			String cabecera = t.articulo().titulo() + " " + t.seccion() + " ";
			Map<String, Integer> cuenta = new HashMap<>();
			raices(cabecera + cabecera + t.texto()).forEach(raiz -> cuenta.merge(raiz, 1, Integer::sum));
			cuentas.add(cuenta);
			cuenta.keySet().forEach(raiz -> enCuantos.merge(raiz, 1, Integer::sum));
		}
		largos = cuentas.stream().mapToInt(c -> c.values().stream().mapToInt(Integer::intValue).sum()).toArray();
		largoMedio = Arrays.stream(largos).average().orElse(1);
	}

	boolean vacio() {
		return trozos.isEmpty();
	}

	/**
	 * Los mejores, de mejor a peor. {@code equipos} deja solo los artículos que hablan de alguno;
	 * vacío, todos. {@code preferido} es el de la página abierta: ayuda, pero no obliga.
	 */
	List<Trozo> buscar(String pregunta, String antes, Set<String> equipos, String preferido, int maximo) {
		Map<String, Double> pesos = new HashMap<>();
		Set<String> dichas = new HashSet<>(raices(pregunta));
		if (antes != null) {
			raices(antes).forEach(raiz -> pesos.put(raiz, PESO_ANTES));
		}
		SINONIMOS.stream()
			.filter(grupo -> grupo.stream().anyMatch(dichas::contains))
			.forEach(grupo -> grupo.forEach(raiz -> pesos.put(raiz, PESO_SINONIMO)));
		dichas.forEach(raiz -> pesos.put(raiz, 1.0));
		double[] puntos = new double[trozos.size()];
		for (int i = 0; i < puntos.length; i++) {
			Set<String> suyos = trozos.get(i).articulo().equipos();
			if (equipos.isEmpty() || suyos.stream().anyMatch(equipos::contains)) {
				puntos[i] = puntos(i, pesos) * (preferido != null && suyos.contains(preferido) ? PESO_PREFERIDO : 1)
						* (trozos.get(i).seccion().equals(INTRODUCCION) ? PESO_INTRODUCCION : 1);
			}
		}
		return IntStream.range(0, puntos.length)
			.filter(i -> puntos[i] > 0)
			.boxed()
			.sorted((a, b) -> Double.compare(puntos[b], puntos[a]))
			.limit(maximo)
			.map(trozos::get)
			.toList();
	}

	private double puntos(int i, Map<String, Double> pesos) {
		double total = 0;
		for (var peso : pesos.entrySet()) {
			int veces = cuentas.get(i).getOrDefault(peso.getKey(), 0);
			if (veces > 0) {
				int en = enCuantos.get(peso.getKey());
				double rareza = Math.log(1 + (trozos.size() - en + 0.5) / (en + 0.5));
				total += peso.getValue() * rareza * veces * 2.2
						/ (veces + 1.2 * (0.25 + 0.75 * largos[i] / largoMedio));
			}
		}
		return total;
	}

	static List<Trozo> trocear(Articulo articulo, String texto) {
		List<Trozo> trozos = new ArrayList<>();
		String seccion = INTRODUCCION;
		StringBuilder junto = new StringBuilder();
		for (String parrafo : texto.split("\\n+")) {
			Matcher titulo = TITULO.matcher(parrafo.strip());
			if (titulo.matches()) {
				soltar(trozos, articulo, seccion, junto);
				seccion = titulo.group(1);
				continue;
			}
			for (String frase : ENTRE_FRASES.split(parrafo.strip())) {
				if (junto.length() + frase.length() > LARGO) {
					soltar(trozos, articulo, seccion, junto);
				}
				junto.append(frase).append(' ');
			}
		}
		soltar(trozos, articulo, seccion, junto);
		return trozos;
	}

	private static void soltar(List<Trozo> trozos, Articulo articulo, String seccion, StringBuilder junto) {
		if (junto.length() > MINIMO && !SIN_TEXTO.matcher(seccion).matches()) {
			trozos.add(new Trozo(articulo, seccion, junto.toString().strip()));
		}
		junto.setLength(0);
	}

	/** Las palabras que dicen algo, sin tildes ni terminación: «fundaron» y «fundado» son la misma. */
	static List<String> raices(String texto) {
		return Arrays.stream(Nombres.normalizar(texto).split(" "))
			.filter(p -> !p.isEmpty() && (p.length() > 2 || p.chars().allMatch(Character::isDigit)) && !VACIAS.contains(p))
			.map(p -> p.length() > 4 ? FINAL.matcher(p).replaceFirst("") : p)
			.toList();
	}

}
