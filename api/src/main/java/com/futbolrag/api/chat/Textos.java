package com.futbolrag.api.chat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.futbolrag.api.Articulo;
import com.futbolrag.api.chat.Contrato.Cita;
import com.futbolrag.api.chat.Contrato.Consulta;
import com.futbolrag.api.chat.Contrato.Dato;
import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Origen;
import com.futbolrag.api.chat.Contrato.Peticion;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.chat.Indice.Trozo;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * El camino de los textos: qué preguntas van por aquí, qué trozos las contestan y si lo que escribe
 * el modelo sale de ellos. Lo decide el código: así estas preguntas no salen del ordenador.
 */
@Component
class Textos {

	/** Como consulta en el historial. El modelo que elige consultas no la conoce. */
	static final String HERRAMIENTA = "textos";

	static final String LICENCIA = "CC BY-SA 4.0";

	static final String OLLAMA_APAGADO = "Ollama no responde. Ábrelo en este ordenador para que redacte la respuesta.";

	private static final int TROZOS = 4;

	private static final double PALABRAS_DEL_TROZO = 0.6;

	/** De historia, sin duda. Sobre el texto normalizado, como los demás. */
	private static final Pattern DE_HISTORIA = Pattern.compile("\\b(historia|historic[oa]s?|fund(o|aron|ado|ada|acion"
			+ "|ador|adores)|origen(es)?|himno|apodos?|apodan|palmares|inaugur\\w+|construy\\w+|constru(ir|ccion)"
			+ "|arquitectos?|disen\\w+|aforo|capacidad|caben|cuanta gente|quinta del buitre|galacticos|delantera electrica|leyendas?"
			+ "|copas? de europa|intercontinental|recopa|de siempre|desaparec\\w+|quiebra|fusion\\w*|se unieron)\\b");

	/** De historia, salvo que se pregunte por lo de ahora. */
	private static final Pattern QUIZA = Pattern.compile("\\b(nacio|derbi|escudo|camiseta|color(es)?|uniforme|viste[n]?"
			+ "|filial|president[ea]s?|estadio|tartiere|bernabeu|titulos|copas?|(cuantas|que) ligas|europa"
			+ "|uefa|champions|se llaman?|quien(es)? (es|son|era|eran|fue|fueron)|por que se|primer(a)? (vez|derbi|partido|presidente|entrenador)"
			+ "|donde (juega|jugaba|entrena)|ciudad deportiva|jugadores mas)\\b");

	private static final Pattern DE_AHORA = Pattern.compile("\\b(goleador(es)?|pichichi|lider|puntos?|puesto|racha"
			+ "|clasificacion|ultimos?|proximo|rival|marc(o|a|aron|ador)|alineacion(es)?|temporada|lleva[ns]?|va[n]?|gano"
			+ "|quedo|hoy|manana|semana|segunda|primera division|goles|empat\\w+)\\b");

	private static final Pattern SIGUE = Pattern.compile("^y\\b.*");

	private static final Pattern ANIO = Pattern.compile("\\b(1[89]|20)\\d\\d\\b");

	private static final Pattern NUMERO = Pattern.compile("\\d{1,3}([. \\u00a0]\\d{3})+(?!\\d)|\\d+");

	private static final Set<String> NUMEROS = Set.of("dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho",
			"nueve", "diez", "once", "doce", "trece", "catorce", "quince", "dieciseis", "diecisiete", "dieciocho",
			"diecinueve", "veinte", "treinta", "cuarenta", "cincuenta", "cien", "mil", "millones", "segundo", "segunda",
			"tercer", "tercero", "tercera", "cuarto", "cuarta");

	private static final Set<String> NEGACIONES = Set.of("no", "nunca", "jamas", "tampoco", "ningun", "ninguna");

	/** Con mayúscula y sin ser lo primero de la frase. */
	private static final Pattern NOMBRE = Pattern.compile("(?<=[\\p{L}\\p{N},;:»)] |[«(])\\p{Lu}[\\p{L}]+");

	/** Un punto tras una inicial («C. F.») no acaba la frase. */
	private static final Pattern ENTRE_FRASES = Pattern
		.compile("(?<=[.!?])(?<!(^|[^\\p{L}])\\p{Lu}\\.)\\s+(?=[\\p{Lu}¿¡«\"])");

	/** Lo que se busca: {@code equipos} vacío es en todos los artículos. */
	record Pregunta(String texto, String antes, Set<String> equipos, String preferido) {
	}

	/** Una frase comprobada y el trozo del que sale. */
	record Frase(String texto, Trozo trozo) {
	}

	private record Guardado(long revision, Instant descargado) {
	}

	private record Todo(Instant de, Indice indice, Map<Articulo, Guardado> guardados) {
	}

	private final JdbcClient jdbc;

	private volatile Todo todo = new Todo(null, new Indice(List.of()), Map.of());

	Textos(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	static boolean es(Llamada llamada) {
		return llamada != null && HERRAMIENTA.equals(llamada.herramienta());
	}

	/** Del historial que manda el navegador: solo puede llevar un equipo. */
	static Optional<Llamada> validar(Llamada llamada) {
		Map<String, String> p = llamada.parametros();
		return p != null && Set.of("equipo").containsAll(p.keySet()) ? Optional.of(llamada) : Optional.empty();
	}

	/** Si la pregunta es de historia, o sigue hablando de una que lo era. */
	static boolean esDeTextos(Peticion peticion) {
		String pregunta = Nombres.normalizar(peticion.pregunta());
		if (DE_HISTORIA.matcher(pregunta).find()) {
			return true;
		}
		if (DE_AHORA.matcher(pregunta).find()) {
			return false;
		}
		return QUIZA.matcher(pregunta).find() || (SIGUE.matcher(pregunta).matches() && anterior(peticion) != null);
	}

	/** La pregunta suelta, sin saber qué había antes. */
	static boolean esDeTextos(String pregunta) {
		return esDeTextos(new Peticion(pregunta, null, List.of()));
	}

	static boolean llevaAnio(String pregunta) {
		return ANIO.matcher(pregunta).find();
	}

	private static Turno anterior(Peticion peticion) {
		List<Turno> historial = peticion.historial();
		Turno ultimo = historial.isEmpty() ? null : historial.get(historial.size() - 1);
		return ultimo != null && ultimo.consultas().stream().anyMatch(Textos::es) ? ultimo : null;
	}

	/** Vacío si no hay textos, o si la pregunta es de equipos de los que no tenemos ninguno. */
	Optional<Pregunta> entender(Peticion peticion, Nombres nombres) {
		if (cargar().indice().vacio()) {
			return Optional.empty();
		}
		Nombres.Menciones menciones = nombres.menciones(peticion.pregunta());
		Set<String> equipos = new LinkedHashSet<>(menciones.exactas());
		boolean nombraba = !equipos.isEmpty() || !menciones.ambiguas().isEmpty();
		equipos.retainAll(Arrays.stream(Articulo.values()).flatMap(a -> a.equipos().stream()).collect(Collectors.toSet()));
		if (equipos.isEmpty() && nombraba) {
			return Optional.empty();
		}
		String pregunta = Nombres.normalizar(peticion.pregunta());
		if (pregunta.contains("tartiere")) {
			equipos.add("oviedo");
		}
		if (pregunta.contains("bernabeu")) {
			equipos.add("real-madrid");
		}
		Turno antes = anterior(peticion);
		if (equipos.isEmpty() && antes != null) {
			antes.consultas().stream().map(c -> c.parametros().get("equipo")).filter(e -> e != null).forEach(equipos::add);
		}
		return Optional.of(new Pregunta(peticion.pregunta(), antes == null ? null : antes.pregunta(), equipos,
				peticion.equipo()));
	}

	List<Trozo> buscar(Pregunta pregunta) {
		return cargar().indice()
			.buscar(pregunta.texto(), pregunta.antes(), pregunta.equipos(), pregunta.preferido(), TROZOS);
	}

	/** Se vuelve a leer solo si ha entrado algún artículo nuevo. */
	private Todo cargar() {
		Instant ultimo = jdbc.sql("SELECT max(descargado) AS ultimo FROM articulo")
			.query((rs, n) -> Optional.ofNullable(rs.getObject("ultimo", OffsetDateTime.class))
				.map(OffsetDateTime::toInstant))
			.single()
			.orElse(null);
		Todo actual = todo;
		if (ultimo == null || ultimo.equals(actual.de())) {
			return ultimo == null ? new Todo(null, new Indice(List.of()), Map.of()) : actual;
		}
		List<Trozo> trozos = new ArrayList<>();
		Map<Articulo, Guardado> guardados = new EnumMap<>(Articulo.class);
		jdbc.sql("SELECT id, revision, texto, descargado FROM articulo ORDER BY id").query(rs -> {
			String id = rs.getString("id");
			// Uno que ya no está en la lista se queda en la tabla sin usarse.
			for (Articulo articulo : Articulo.values()) {
				if (articulo.name().equals(id)) {
					trozos.addAll(Indice.trocear(articulo, rs.getString("texto")));
					guardados.put(articulo, new Guardado(rs.getLong("revision"),
							rs.getObject("descargado", OffsetDateTime.class).toInstant()));
				}
			}
		});
		todo = new Todo(ultimo, new Indice(trozos), guardados);
		return todo;
	}

	/** Una tarjeta por artículo, con los trozos usados. */
	List<Consulta> consultas(List<Trozo> usados, String aviso) {
		Map<Articulo, Guardado> guardados = todo.guardados();
		Map<Articulo, List<Trozo>> porArticulo = new LinkedHashMap<>();
		new LinkedHashSet<>(usados)
			.forEach(t -> porArticulo.computeIfAbsent(t.articulo(), a -> new ArrayList<>()).add(t));
		List<Consulta> consultas = new ArrayList<>();
		porArticulo.forEach((articulo, trozos) -> {
			Guardado guardado = guardados.get(articulo);
			// El derbi es de dos: no se apunta ninguno.
			Map<String, String> parametros = articulo.equipos().size() == 1
					? Map.of("equipo", articulo.equipos().iterator().next()) : Map.of();
			String url = "https://es.wikipedia.org/w/index.php?title="
					+ URLEncoder.encode(articulo.titulo().replace(' ', '_'), StandardCharsets.UTF_8) + "&oldid="
					+ guardado.revision();
			consultas.add(new Consulta(HERRAMIENTA, parametros, "Wikipedia · " + articulo.titulo(), null, false,
					trozos.stream().map(t -> new Dato(t.seccion(), t.texto())).toList(),
					List.of(new Origen("Wikipedia", null, guardado.descargado(), false, aviso)), null,
					new Cita(articulo.titulo(), url, LICENCIA)));
		});
		return consultas;
	}

	/** Lo que lee el modelo. */
	static String mensaje(Pregunta pregunta, List<Trozo> trozos) {
		StringBuilder mensaje = new StringBuilder();
		for (Trozo t : trozos) {
			// Sin numerar: un modelo pequeño acaba escribiendo los números en la respuesta.
			mensaje.append(t.articulo().titulo())
				.append(" (")
				.append(t.seccion())
				.append("): ")
				.append(t.texto())
				.append("\n\n");
		}
		if (pregunta.antes() != null) {
			mensaje.append("Antes preguntó: ").append(pregunta.antes().replaceAll("\\s+", " ")).append('\n');
		}
		return mensaje.append("Pregunta: ").append(pregunta.texto().replaceAll("\\s+", " ")).toString();
	}

	static boolean noConsta(String respuesta) {
		String normal = Nombres.normalizar(respuesta);
		return normal.contains("no consta") || normal.startsWith("no lo se") || normal.contains("los textos no ")
				|| normal.contains("no se menciona") || normal.contains("no hay informacion");
	}

	/**
	 * Las frases que salen enteras de un trozo, hasta la primera que no. De un solo trozo: juntar datos
	 * de dos es como se inventan las cosas.
	 */
	static List<Frase> comprobar(String respuesta, Pregunta pregunta, List<Trozo> trozos, int maximo) {
		String limpia = respuesta.replaceAll("\\s*\\[[\\d, ]*]", "").replaceAll("[*_#`]", "").replaceAll("\\s+", " ").strip();
		List<Frase> frases = new ArrayList<>();
		if (limpia.isEmpty()) {
			return frases;
		}
		for (String frase : ENTRE_FRASES.split(limpia)) {
			String entera = frase.matches(".*[.!?»]") ? frase : frase + ".";
			Trozo mejor = null;
			double mejorParte = 0;
			for (Trozo trozo : trozos) {
				double parte = parte(entera, pregunta, trozo);
				if (parte > mejorParte) {
					mejor = trozo;
					mejorParte = parte;
				}
			}
			if (mejor == null || frases.size() == maximo) {
				break;
			}
			frases.add(new Frase(entera, mejor));
		}
		return frases;
	}

	/** Qué parte de las palabras de la frase está en el trozo; 0 si algo no puede salir de él. */
	private static double parte(String frase, Pregunta pregunta, Trozo trozo) {
		String entero = trozo.articulo().titulo() + " " + trozo.seccion() + " " + trozo.texto();
		Set<String> palabras = new HashSet<>(List.of(Nombres.normalizar(entero).split(" ")));
		Set<String> numeros = numeros(entero);
		if (!numeros.containsAll(numeros(frase))) {
			return 0;
		}
		Matcher anio = ANIO.matcher(pregunta.texto());
		while (anio.find()) {
			if (!numeros.contains(anio.group())) {
				return 0;
			}
		}
		for (String palabra : Nombres.normalizar(frase).split(" ")) {
			if (NUMEROS.contains(palabra) && !palabras.contains(palabra)) {
				return 0;
			}
			if (NEGACIONES.contains(palabra) && NEGACIONES.stream().noneMatch(palabras::contains)) {
				return 0;
			}
		}
		Matcher nombre = NOMBRE.matcher(frase);
		while (nombre.find()) {
			if (!palabras.contains(Nombres.normalizar(nombre.group()))) {
				return 0;
			}
		}
		Set<String> suyas = new HashSet<>(Indice.raices(entero));
		Set<String> dichas = new HashSet<>(Indice.raices(frase));
		// Repetir la pregunta no demuestra nada: tiene que haber algo más, y estar en el trozo.
		Set<String> nuevas = new HashSet<>(dichas);
		nuevas.removeAll(Indice.raices(pregunta.texto()));
		if (nuevas.stream().noneMatch(suyas::contains)) {
			return 0;
		}
		double parte = (double) dichas.stream().filter(suyas::contains).count() / dichas.size();
		return parte >= PALABRAS_DEL_TROZO ? parte : 0;
	}

	/** «30 500» y «30.500» son el mismo. */
	private static Set<String> numeros(String texto) {
		Set<String> numeros = new HashSet<>();
		Matcher numero = NUMERO.matcher(texto);
		while (numero.find()) {
			numeros.add(numero.group().replaceAll("\\D", ""));
		}
		return numeros;
	}

}
