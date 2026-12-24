package com.futbolrag.api.chat;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * La comprobación de cada frase del modelo. Lo que garantiza: ninguna cifra en pantalla la ha escrito
 * él. Los números salen solo de los huecos, que rellenamos nosotros.
 */
class Filtro {

	private static final Pattern HUECO = Pattern.compile("\\{([a-z0-9_.-]+)\\}");

	/** Invisibles y caracteres de control: partirían una palabra sin que se vea. */
	private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}[\\p{Cc}&&[^\\n\\r\\t]]\u034f\\x{FE00}-\\x{FE0F}]");

	/** Un signo, u otro hueco, pegado a un hueco: «-{x}» o «{x}-{y}» forman un número que no es. */
	private static final Pattern PEGADO = Pattern
		.compile("[\\p{Pd}\\p{Sm}*/%#^~]\\{|\\}[\\p{Pd}\\p{Sm}*/%#^~]|\\}[.,:]?\\{");

	/** Ni cifras de ninguna clase, ni símbolos, ni letras de otros alfabetos que parezcan las nuestras. */
	private static final Pattern RARO = Pattern.compile("[^\\p{IsLatin}\\s\\p{Z}\\p{P}]|\\p{N}|[{}]");

	/** Sin tildes y en minúsculas: números y múltiplos escritos con letras. */
	private static final Pattern NUMERO_EN_LETRAS = Pattern.compile("cero|uno|dos|tres|cuatro|cinco|seis|siete|ocho"
			+ "|nueve|diez|doce|trece|catorce|quince|dieci(seis|siete|ocho|nueve)|veinte|veinti[a-z]+|treinta"
			+ "|cuarenta|cincuenta|sesenta|setenta|ochenta|noventa|cien|cientos?|[a-z]*cient[oa]s|quinient[oa]s"
			+ "|mil|miles|millar(es)?|millon(es)?|billon(es)?|par|pares|doble(s|te|tes)?|doblad[oa]s?|duplic[a-z]*"
			+ "|tripl[a-z]+|cuadrupl[a-z]+|quintupl[a-z]+|duo|trio|poker|repoker|manita|trick|mitad(es)?|tercios?"
			+ "|(dec|doc|veint|trein|cuarent|cincuent|cent|quinc)enas?|centenar(es)?|tercer"
			+ "|(tercer|cuart|quint|sext|septim|octav|noven|decim|undecim|duodecim)[oa]s?|decimo[a-z]+"
			+ "|[a-z]*gesim[oa]s?");

	private static final Pattern ROMANO = Pattern
		.compile("(?=[mdclxvi]{2})m{0,3}(cm|cd|d?c{0,3})(xc|xl|l?x{0,3})(ix|iv|v?i{0,3})");

	/** En minúsculas son palabras corrientes, no números romanos. */
	private static final Set<String> NO_SON_ROMANOS = Set.of("mi", "di", "vi", "li", "mix");

	private static final Set<String> ARTICULOS_UN = Set.of("un", "una", "unos", "unas");

	private static final Pattern CONTABLE = Pattern.compile("gol(es)?|tantos?|puntos?|partidos?|encuentros?|victorias?"
			+ "|triunfos?|empates?|derrotas?|tiros?|disparos?|remates?|corners?|corneres|faltas?|tarjetas?|amarillas?"
			+ "|rojas?|puestos?|penaltis?");

	/** «Fue un empate» no cuenta nada: «un» solo se admite así. */
	private static final Set<String> SIN_CONTAR = Set.of("victoria", "empate", "derrota", "partido");

	private static final Set<String> ANTES_DE_UN = Set.of("fue", "era", "es", "en", "con");

	/** «El once», la alineación. */
	private static final Set<String> ANTES_DEL_ONCE = Set.of("el", "los", "del", "al", "un", "su", "sus", "este",
			"ese");

	private static final Set<String> DESPUES_DEL_ONCE = Set.of("inicial", "titular");

	private static final Pattern MES = Pattern.compile("enero|febrero|marzo|abril|mayo|junio|julio|agosto"
			+ "|septiembre|setiembre|octubre|noviembre|diciembre");

	/** Comparar lo hace nuestro código, en un hueco. */
	private static final Pattern COMPARA = Pattern.compile("\\b(mas|menos|mejor(es)?|peor(es)?|mayor(es)?|menor(es)?"
			+ "|supera[a-z]*|sacan?|aventaja[a-z]*|ventaja|por (delante|detras|encima|debajo)|ultim[oa]s?|maxim[oa]s?"
			+ "|minim[oa]s?)\\b");

	/** Decir quién va primero sí se puede, si es verdad. */
	private static final Pattern LIDER = Pattern.compile("lider(a|an|es|ato)?|encabeza[a-z]*");

	private static final Pattern NIEGA = Pattern.compile("\\b(ningun[oa]?|no (ha |han )?(perdido|ganado|empatado|gano"
			+ "|perdio|empato|vencio|cayo)|sin (perder|ganar))\\b");

	private static final Pattern RESULTADO = Pattern.compile("gano|ganaron|vencio|vencieron|perdio|perdieron|cayo"
			+ "|cayeron|empato|empataron|victoria|derrota|empate|ganado|perdido|empatado");

	private static final Pattern DICE_FUERA_2 = Pattern.compile(
			"\\b(fuera( de casa)?|como visitante|visitante|a domicilio|visita(n|ron)?|visito)\\b");

	private static final Pattern DICE_CASA_2 = Pattern
		.compile("\\b(en casa|en su casa|en su estadio|como local|(recibe|reciben|recibio) (a|al))\\b");

	/** «En casa del Beta» es fuera. */
	private static final Pattern CASA_AJENA = Pattern.compile("\\ben casa (del|de la|de)\\b");

	private static final Pattern TOTAL = Pattern.compile("\\ben total\\b");

	/** Con mayúscula en mitad de una frase sin ser nombres de nadie. */
	private static final Set<String> NO_SON_NOMBRES = Set.of("primera", "segunda", "liga", "division", "enero",
			"febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre",
			"diciembre", "el", "la", "los", "las", "su", "en", "con");

	/** Lo que puede ir entre dos huecos que comparan sin ser una frase. */
	private static final String NEXOS = "(?iu)^(?:[\\s,;:.]|\\b(?:y|además|mientras que|mientras|pero|sí|también)\\b)*"
			+ "|(?:[\\s,]|\\b(?:y|además|mientras que|mientras|pero|sí|también)\\b)*$";

	private static final Pattern COMPARACION = Pattern.compile("\\{[a-z0-9_.-]*\\.comparacion[a-z0-9_.-]*\\}");

	private static final Pattern PIEZA = Pattern.compile("[\\p{L}\\p{N}]+|[,;:.!?()]");

	/** «El último partido» no compara nada. */
	private static final Pattern ULTIMO = Pattern.compile("\\bultim[oa]s? (partidos?|encuentros?|resultados?|jornadas?)\\b");

	/** Con uno de estos delante y sin equipo, la frase no tiene sujeto. */
	private static final Set<String> SIN_SUJETO = Set.of("lleva", "llevan", "va", "van", "ha", "han", "suma", "suman",
			"sumó", "tiene", "tienen", "marca", "marcan", "marcó", "marcaron", "gana", "ganó", "empata", "empató",
			"pierde", "perdió", "juega", "juegan", "jugó", "encaja", "encajó", "acumula", "cuenta", "está", "ocupa",
			"logró", "consiguió", "anotó", "recibió", "hizo", "quedó");

	private final Map<String, String> huecos;

	/** Por qué se tiró la última frase, para decírselo al modelo. */
	private String motivo;

	private final Set<String> equipos;

	private final Nombres nombres;

	private final Hechos hechos;

	Filtro(Map<String, String> huecos, Set<String> equipos, Nombres nombres) {
		this(huecos, equipos, nombres, new Hechos());
	}

	/** {@code equipos}: los de las consultas hechas. */
	Filtro(Map<String, String> huecos, Set<String> equipos, Nombres nombres, Hechos hechos) {
		this.hechos = hechos;
		this.huecos = huecos;
		this.equipos = equipos;
		this.nombres = nombres;
	}

	/** La frase con sus datos puestos, o vacío si no se puede enseñar. */
	Optional<String> revisar(String original) {
		// Se mira y se enseña lo mismo: sin formas raras de escribir ni invisibles, y en una línea.
		String frase = INVISIBLE.matcher(Normalizer.normalize(original, Normalizer.Form.NFKC))
			.replaceAll("")
			.replaceAll("[\\s\\p{Z}]+", " ")
			.strip()
			.replaceAll("(?i)\\ben fuera de casa\\b", "fuera de casa");
		if (frase.contains("<") || frase.toLowerCase(Locale.ROOT).contains("http") || frase.contains("](")) {
			return no("escribiste un enlace o una etiqueta");
		}
		if (PEGADO.matcher(frase).find()) {
			return no("pegaste un signo u otro hueco a un hueco");
		}
		return COMPARACION.matcher(frase).find() ? porPartes(frase) : una(frase);
	}

	/** Cada hueco que compara es una frase propia; lo demás, separado de él, se mira como cualquiera. */
	private Optional<String> porPartes(String frase) {
		List<String> frases = new ArrayList<>();
		Matcher comparacion = COMPARACION.matcher(frase);
		int desde = 0;
		while (comparacion.find()) {
			String antes = frase.substring(desde, comparacion.start()).replaceAll(NEXOS, "");
			// «El líder es {va líder}»: sin datos delante sobra, y la nuestra ya es cierta sola.
			if (antes.contains("{")) {
				if (!antes.matches(".*[.;:!?]")) {
					return no("el hueco que compara ya es la frase entera: no le pongas nada delante");
				}
				Optional<String> suelta = una(antes.substring(0, antes.length() - 1) + ".");
				if (suelta.isEmpty()) {
					return suelta;
				}
				frases.add(suelta.get());
			}
			String clave = comparacion.group().substring(1, comparacion.group().length() - 1);
			String valor = huecos.get(clave);
			if (valor == null) {
				return no("copiaste un hueco que no está en los datos");
			}
			frases.add(mayuscula(valor) + ".");
			desde = comparacion.end();
		}
		String resto = frase.substring(desde).replaceAll(NEXOS, "");
		// «El Oviedo está {está a 6 puntos del 6.º} del playoff»: detrás también sobra, si no trae datos.
		if (resto.contains("{")) {
			Optional<String> suelta = una(resto);
			if (suelta.isEmpty()) {
				return suelta;
			}
			frases.add(suelta.get());
		}
		return Optional.of(String.join(" ", frases));
	}

	private Optional<String> una(String frase) {
		StringBuilder rellena = new StringBuilder();
		StringBuilder resto = new StringBuilder(); // lo que ha escrito el modelo, sin los huecos
		StringBuilder marcado = new StringBuilder(); // lo mismo, sabiendo qué hueco va en cada sitio
		List<String> usados = new ArrayList<>();
		Matcher hueco = HUECO.matcher(frase);
		int desde = 0;
		while (hueco.find()) {
			String clave = hueco.group(1);
			String valor = huecos.get(clave);
			if (valor == null) {
				return no("copiaste un hueco que no está en los datos");
			}
			String antes = frase.substring(desde, hueco.start());
			rellena.append(antes);
			resto.append(antes).append(" hueco ");
			marcado.append(antes).append(" hzq").append(usados.size()).append(' ');
			usados.add(clave);
			desde = hueco.end();
			// «{ganados} victorias» se lee «12 victorias».
			Matcher unidad = CUENTAS.matcher(frase).region(desde, frase.length());
			if (unidad.lookingAt()) {
				String suya = unidad.group(1).toLowerCase(Locale.ROOT).startsWith("victoria") ? ".ganados"
						: unidad.group(1).toLowerCase(Locale.ROOT).startsWith("empate") ? ".empatados" : ".perdidos";
				if (!clave.endsWith(suya)) {
					return no("pusiste victorias, empates o derrotas a un dato que no lo es");
				}
				String cuantos = valor.split(" ")[0];
				rellena.append(cuantos).append(cuantos.equals("1") ? unidad.group().replaceFirst("(?i)s$", "") : unidad.group());
				desde = unidad.end();
				continue;
			}
			rellena.append(valor);
			desde = sinUnidadRepetida(frase, desde, valor);
			String sigue = frase.substring(desde).toLowerCase(Locale.ROOT).stripLeading();
			boolean aFavor = sigue.startsWith("a favor");
			if ((aFavor && clave.endsWith("_contra")) || (sigue.startsWith("en contra") && clave.endsWith("_favor"))) {
				return no("dijiste «a favor» o «en contra» al revés que el dato");
			}
			// Si el hueco ya lo dice, no se repite.
			String cola = aFavor ? "a favor" : "en contra";
			if ((aFavor || sigue.startsWith("en contra")) && valor.endsWith(cola)) {
				desde = frase.toLowerCase(Locale.ROOT).indexOf(cola, desde) + cola.length();
			}
		}
		rellena.append(frase.substring(desde));
		resto.append(frase.substring(desde));
		marcado.append(frase.substring(desde));

		String escrito = resto.toString();
		if (RARO.matcher(escrito).find() || hayRomanos(escrito) || hayNumeros(escrito)) {
			return no("escribiste un número o un signo que no vale");
		}
		if (!equipos.containsAll(nombres.menciones(escrito).exactas())) {
			return no("nombraste un equipo que no está en los datos");
		}
		if (compara(llano(escrito), usados)) {
			return no("comparaste por tu cuenta; usa el hueco que ya compara");
		}
		String porque = new Lectura(marcado.toString(), usados).revisar();
		if (porque != null) {
			return no(porque);
		}
		String texto = rellena.toString();
		if (frase.startsWith("{")) {
			texto = mayuscula(texto);
		}
		if (!tieneSujeto(texto)) {
			return no("la frase no empieza con mayúscula o no dice de quién habla");
		}
		return Optional.of(texto);
	}

	private static String mayuscula(String texto) {
		return texto.substring(0, 1).toUpperCase(Locale.ROOT) + texto.substring(1);
	}

	private static String llano(String texto) {
		return Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
	}

	/** La frase palabra a palabra, para saber de quién es cada hueco. */
	private final class Lectura {

		private final List<String> usados;

		/** Palabras normalizadas y signos. */
		private final List<String> piezas = new ArrayList<>();

		private final List<String> originales = new ArrayList<>();

		/** Los equipos nombrados, con su sitio en {@code piezas}. */
		private final List<Nombres.Mencion> equiposDichos = new ArrayList<>();

		/** El sitio de cada hueco en {@code piezas}. */
		private final int[] sitios;

		Lectura(String marcado, List<String> usados) {
			this.usados = usados;
			this.sitios = new int[usados.size()];
			Matcher pieza = PIEZA.matcher(marcado);
			List<String> palabras = new ArrayList<>();
			List<Integer> donde = new ArrayList<>();
			while (pieza.find()) {
				String original = pieza.group();
				String normal = Nombres.normalizar(original);
				if (normal.matches("hzq\\d+")) {
					sitios[Integer.parseInt(normal.substring(3))] = piezas.size();
				}
				if (!normal.isEmpty()) {
					palabras.add(normal);
					donde.add(piezas.size());
				}
				piezas.add(normal.isEmpty() ? original : normal);
				originales.add(original);
			}
			for (Nombres.Mencion m : nombres.posiciones(palabras)) {
				equiposDichos.add(new Nombres.Mencion(donde.get(m.desde()), donde.get(m.hasta() - 1) + 1, m.ids()));
			}
		}

		/** Por qué no vale, o null. */
		String revisar() {
			String porque = duenos();
			porque = porque != null ? porque : ajenos();
			porque = porque != null ? porque : lugares();
			porque = porque != null ? porque : resultados();
			return porque != null ? porque : lider();
		}

		/** El último equipo nombrado antes; si no hay ninguno, el primero de después. */
		private Nombres.Mencion equipoDe(int sitio) {
			Nombres.Mencion antes = null;
			for (Nombres.Mencion m : equiposDichos) {
				if (m.desde() < sitio) {
					antes = m;
				}
				else if (antes == null) {
					return m;
				}
			}
			return antes;
		}

		private List<String> duenosDe(String clave) {
			return hechos.duenos().getOrDefault(clave, List.of(clave.split("\\.")[0]));
		}

		private String duenos() {
			for (int i = 0; i < sitios.length; i++) {
				Nombres.Mencion m = equipoDe(sitios[i]);
				if (m != null && (m.ids().size() > 1 || !duenosDe(usados.get(i)).contains(m.ids().get(0)))) {
					return "pusiste junto a un equipo el dato de otro";
				}
			}
			return null;
		}

		/** Un nombre propio que no es de nuestros equipos, delante de un hueco. */
		private String ajenos() {
			if (sitios.length == 0) {
				return null;
			}
			int ultimo = sitios[sitios.length - 1];
			for (int i = 1; i < ultimo; i++) {
				int sitio = i;
				if (Character.isUpperCase(originales.get(i).charAt(0)) && !piezas.get(i - 1).matches("[,;:.!?()]")
						&& !NO_SON_NOMBRES.contains(piezas.get(i))
						&& equiposDichos.stream().noneMatch(m -> m.desde() <= sitio && sitio < m.hasta())) {
					return "nombraste a alguien que no está en los datos";
				}
			}
			return null;
		}

		/** Cada «en casa» o «fuera» va con el hueco más cercano, y cada hueco tiene que ser de ahí. */
		private String lugares() {
			Map<Integer, String> marcas = new LinkedHashMap<>(); // sitio de la primera pieza y lugar
			Map<Integer, Integer> finales = new HashMap<>();
			StringBuilder linea = new StringBuilder();
			List<Integer> comienzos = new ArrayList<>();
			for (String pieza : piezas) {
				comienzos.add(linea.length());
				linea.append(pieza).append(' ');
			}
			char[] texto = linea.toString().toCharArray();
			marcar(CASA_AJENA, texto, comienzos, "fuera", marcas, finales, true);
			marcar(DICE_FUERA_2, texto, comienzos, "fuera", marcas, finales, false);
			marcar(DICE_CASA_2, texto, comienzos, "casa", marcas, finales, false);
			marcar(TOTAL, texto, comienzos, "total", marcas, finales, false);
			if (marcas.isEmpty()) {
				return null;
			}
			if (sitios.length == 0) {
				List<String> partido = unicoPartido();
				for (var marca : marcas.entrySet()) {
					Nombres.Mencion quien = partido == null ? null : sujetoDe(marca.getKey());
					// Sin dato al lado vale si se sabe de qué partido se habla y es verdad.
					if (quien == null || !quien.ids().equals(List.of(partido.get(marca.getValue().equals("casa") ? 0 : 1)))) {
						return "dijiste en casa o fuera sin ningún dato";
					}
				}
				return null;
			}
			for (int i = 0; i < sitios.length; i++) {
				String clave = usados.get(i);
				int cerca = Integer.MAX_VALUE;
				Set<String> lugares = new HashSet<>();
				// Primero en su trozo entre puntos y coma; si ahí no se dice, en toda la frase.
				for (boolean mismoTrozo : new boolean[] { true, false }) {
					for (var marca : marcas.entrySet()) {
						int desde = marca.getKey();
						int hasta = finales.get(desde);
						int entre = hasta <= sitios[i] ? sitios[i] - hasta : desde - sitios[i] - 1;
						boolean separados = piezas.subList(Math.min(desde, sitios[i]), Math.max(desde, sitios[i]))
							.contains(";");
						if (mismoTrozo && separados) {
							continue;
						}
						// Lo que viene detrás de una coma o de una «y» es ya de lo siguiente.
						if (desde > sitios[i] && piezas.subList(sitios[i], desde)
							.stream()
							.anyMatch(x -> x.equals(",") || x.equals(";") || x.equals("y"))) {
							entre += 100;
						}
						if (entre < cerca) {
							cerca = entre;
							lugares.clear();
						}
						if (entre == cerca) {
							lugares.add(marca.getValue());
						}
					}
					if (!lugares.isEmpty()) {
						break;
					}
				}
				String suyo = lugarDe(clave, sitios[i]);
				if (suyo != null && !lugares.contains(suyo)) {
					return "dijiste en casa o fuera con un dato que no es de ahí";
				}
			}
			return null;
		}

		/** El local y el visitante, si los datos son de un solo partido. */
		private List<String> unicoPartido() {
			Set<List<String>> partidos = new HashSet<>();
			hechos.duenos().values().stream().filter(d -> d.size() == 2).forEach(partidos::add);
			return partidos.size() == 1 ? partidos.iterator().next() : null;
		}

		private void marcar(Pattern patron, char[] texto, List<Integer> comienzos, String lugar,
				Map<Integer, String> marcas, Map<Integer, Integer> finales, boolean antesDeEquipo) {
			Matcher m = patron.matcher(new String(texto));
			while (m.find()) {
				int desde = pieza(comienzos, m.start());
				int hasta = pieza(comienzos, m.end() - 1) + 1;
				if (antesDeEquipo && equiposDichos.stream().noneMatch(e -> e.desde() == hasta || e.desde() == hasta - 1)) {
					continue;
				}
				marcas.put(desde, lugar);
				finales.put(desde, hasta);
				Arrays.fill(texto, m.start(), m.end(), '_');
			}
		}

		private static int pieza(List<Integer> comienzos, int letra) {
			int i = Collections.binarySearch(comienzos, letra);
			return i >= 0 ? i : -i - 2;
		}

		/** De quién se habla: el último nombrado antes que no sea el rival («contra», «ante», «al»…). */
		private Nombres.Mencion sujetoDe(int sitio) {
			Nombres.Mencion sujeto = null;
			for (Nombres.Mencion m : equiposDichos) {
				if (m.desde() < sitio && !piezas.subList(Math.max(0, m.desde() - 1), m.desde())
					.stream()
					.anyMatch(x -> Set.of("contra", "ante", "frente", "al", "a").contains(x))) {
					sujeto = m;
				}
			}
			return sujeto != null ? sujeto : equipoDe(sitio);
		}

		/** «casa», «fuera», «total» o null si vale en cualquiera. */
		private String lugarDe(String clave, int sitio) {
			Nombres.Mencion m = sujetoDe(sitio);
			if (clave.startsWith("ficha.")) {
				return m == null ? null : clave.startsWith("ficha." + m.ids().get(0) + "-") ? "casa" : "fuera";
			}
			String lugar = clave.contains(".casa.") ? "casa" : clave.contains(".fuera.") ? "fuera" : "total";
			// En un partido, visto desde el rival es al revés.
			if (!lugar.equals("total") && m != null && !clave.startsWith(m.ids().get(0) + ".")) {
				return lugar.equals("casa") ? "fuera" : "casa";
			}
			return lugar;
		}

		/** Ganar, perder y empatar tienen que ser lo que pasó en ese partido. */
		private String resultados() {
			if (NIEGA.matcher(String.join(" ", piezas)).find()) {
				return "negaste o dijiste «ningún»: no se puede comprobar";
			}
			for (int i = 0; i < piezas.size(); i++) {
				String palabra = piezas.get(i);
				if (!RESULTADO.matcher(palabra).matches()) {
					continue;
				}
				char dice = palabra.startsWith("g") || palabra.startsWith("v") ? 'V'
						: palabra.startsWith("emp") ? 'E' : 'D';
				Map<String, Character> partido = partidoDe(i);
				if (partido == null) {
					// Sin partido solo cabe contar: «ha ganado {ganados}».
					String cuenta = dice == 'V' ? ".ganados" : dice == 'E' ? ".empatados" : ".perdidos";
					if (usados.stream().noneMatch(clave -> clave.endsWith(cuenta))) {
						return "dijiste un resultado que no sale de los datos";
					}
					continue;
				}
				List<String> quien = quienEs(i, palabra);
				boolean cuadra = quien == null ? false
						: quien.isEmpty() ? partido.containsValue(dice)
								: quien.size() == 1 && Character.valueOf(dice).equals(partido.get(quien.get(0)));
				if (!cuadra) {
					return "dijiste que ganó, perdió o empató quien no fue";
				}
			}
			return null;
		}

		/** El primero que venga después; si no, el de antes; si no, el único que haya en los datos. */
		private Map<String, Character> partidoDe(int sitio) {
			Map<String, Character> antes = null;
			for (int i = 0; i < sitios.length; i++) {
				Map<String, Character> partido = hechos.resultados().get(usados.get(i));
				if (partido == null) {
					continue;
				}
				if (sitios[i] > sitio) {
					return partido;
				}
				antes = partido;
			}
			if (antes != null) {
				return antes;
			}
			Set<Map<String, Character>> todos = new HashSet<>(hechos.resultados().values());
			boolean cuenta = usados.stream()
				.anyMatch(c -> c.endsWith(".ganados") || c.endsWith(".empatados") || c.endsWith(".perdidos"));
			return !cuenta && todos.size() == 1 ? todos.iterator().next() : null;
		}

		/** De quién se dice: vacío si de nadie; null si no se puede saber. */
		private List<String> quienEs(int sitio, String palabra) {
			boolean nombre = palabra.equals("victoria") || palabra.equals("derrota") || palabra.equals("empate");
			if (nombre) {
				for (Nombres.Mencion m : equiposDichos) {
					int entre = m.desde() - sitio - 1;
					if (entre >= 0 && entre <= 2 && entre + sitio + 1 <= piezas.size()
							&& piezas.subList(sitio + 1, m.desde())
								.stream()
								.allMatch(p -> Set.of("de", "del", "la", "el", "para").contains(p))) {
						return m.ids();
					}
				}
			}
			Nombres.Mencion ultimo = null;
			for (Nombres.Mencion m : equiposDichos) {
				if (m.desde() < sitio) {
					ultimo = m;
				}
				else if (ultimo == null) {
					boolean rival = m.desde() > 0 && piezas.subList(Math.max(0, m.desde() - 2), m.desde())
						.stream()
						.anyMatch(p -> Set.of("contra", "ante", "frente").contains(p));
					return rival ? null : m.ids();
				}
			}
			return ultimo == null ? List.of() : ultimo.ids();
		}

		private String lider() {
			for (int i = 0; i < piezas.size(); i++) {
				if (!LIDER.matcher(piezas.get(i)).matches()) {
					continue;
				}
				Nombres.Mencion m = equipoDe(i);
				String liga = m == null || m.ids().size() > 1 ? null : hechos.lideres().get(m.ids().get(0));
				String otra = liga == null ? "" : liga.equals("Primera") ? "segunda" : "primera";
				if (liga == null || piezas.contains(otra) || piezas.subList(Math.max(0, i - 3), i).contains("no")) {
					return "dijiste que va líder quien no lo es";
				}
			}
			return null;
		}

	}

	String motivo() {
		return motivo;
	}

	private Optional<String> no(String porque) {
		motivo = porque;
		return Optional.empty();
	}

	/** «{x} goles» cuando el hueco ya dice «39 goles», también en inglés: se quita lo repetido. */
	private static int sinUnidadRepetida(String frase, int desde, String valor) {
		String unidad = valor.replaceFirst("^[\\d,.º-]+\\s*", "");
		String variantes = unidad.startsWith("goles esperados") ? "goles esperados|expected goals|goles|goals|xg"
				: unidad.startsWith("gol") ? "goles|goals|gol|goal"
				: unidad.startsWith("punto") ? "puntos|points|punto|point|pts"
				: unidad.startsWith("partido") ? "partidos|matches|games|partido|match|game"
				: unidad.startsWith("tiro") ? "tiros a puerta|shots on target|tiros|shots|tiro|shot"
				: unidad.startsWith("córner") ? "c[oó]rners?|corners?|saques de esquina"
				: unidad.startsWith("falta") ? "faltas?|fouls?"
				: unidad.startsWith("amarilla") ? "tarjetas amarillas|amarillas?|yellow cards?"
				: unidad.startsWith("roja") ? "tarjetas rojas|rojas?|red cards?" : null;
		if (variantes == null) {
			return desde;
		}
		Matcher repetida = Pattern.compile("(?iu)\\s+(" + variantes + ")(?!\\p{L})")
			.matcher(frase)
			.region(desde, frase.length());
		return repetida.lookingAt() ? repetida.end() : desde;
	}

	private static boolean compara(String texto, List<String> usados) {
		String resto = ULTIMO.matcher(texto).replaceAll(" ");
		// «Su mejor puesto» es un dato, si la frase lo lleva.
		for (String cual : List.of("mejor", "peor")) {
			if (usados.stream().anyMatch(clave -> clave.contains(".evolucion." + cual))) {
				resto = resto.replaceAll(cual + " (puesto|posicion)", " ");
			}
		}
		return COMPARA.matcher(resto).find();
	}

	private static final Pattern CUENTAS = Pattern.compile("(?iu)\\s+(victorias?|empates?|derrotas?)(?!\\p{L})");

	private boolean tieneSujeto(String texto) {
		String limpio = texto.replaceFirst("^[¡¿«\"'(\\s]+", "");
		if (limpio.isEmpty() || Character.isLowerCase(limpio.charAt(0))) {
			return false;
		}
		// Si los datos son de un solo equipo no hace falta repetirlo: «Ha marcado…» es de él.
		if (equipos.size() == 1 || !nombres.menciones(texto).exactas().isEmpty()) {
			return true;
		}
		return Character.isUpperCase(limpio.charAt(0))
				&& !SIN_SUJETO.contains(limpio.split("\\P{L}+", 2)[0].toLowerCase(Locale.ROOT));
	}

	private static boolean hayRomanos(String texto) {
		for (String palabra : texto.split("\\P{L}+")) {
			String minusculas = palabra.toLowerCase(Locale.ROOT);
			// «CD», «CF», «UD» y «SD» son clubes.
			if (!Set.of("cd", "cf", "ud", "sd").contains(minusculas) && ROMANO.matcher(minusculas).matches()
					&& (palabra.equals(palabra.toUpperCase(Locale.ROOT)) || !NO_SON_ROMANOS.contains(minusculas))) {
				return true;
			}
		}
		return false;
	}

	/** Trozo a trozo entre signos de puntuación: «un» y su nombre van en el mismo. */
	private static boolean hayNumeros(String texto) {
		String sinTildes = Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
			.replaceAll("\\p{M}", "");
		for (String trozo : sinTildes.split("[.,;:!?¡¿()]+")) {
			List<String> palabras = List.of(trozo.split("\\P{L}+")).stream().filter(p -> !p.isEmpty()).toList();
			for (int i = 0; i < palabras.size(); i++) {
				String palabra = palabras.get(i);
				if (NUMERO_EN_LETRAS.matcher(palabra).matches() || (palabra.equals("once") && !esAlineacion(palabras, i))
						|| (ARTICULOS_UN.contains(palabra) && cuentaAlgo(palabras, i))) {
					return true;
				}
			}
		}
		return false;
	}

	/** «un», «una»… seguido, con hasta dos palabras en medio, de algo que se cuenta en el fútbol. */
	private static boolean cuentaAlgo(List<String> palabras, int articulo) {
		for (int i = articulo + 1; i <= articulo + 3 && i < palabras.size(); i++) {
			if (CONTABLE.matcher(palabras.get(i)).matches()) {
				boolean permitido = i == articulo + 1 && articulo > 0 && ANTES_DE_UN.contains(palabras.get(articulo - 1))
						&& SIN_CONTAR.contains(palabras.get(i)) && palabras.get(articulo).length() < 4;
				if (!permitido) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean esAlineacion(List<String> palabras, int once) {
		String antes = once > 0 ? palabras.get(once - 1) : "";
		String despues = once + 1 < palabras.size() ? palabras.get(once + 1) : "";
		boolean fecha = despues.equals("de") && once + 2 < palabras.size() && MES.matcher(palabras.get(once + 2)).matches();
		return !fecha && !CONTABLE.matcher(despues).matches()
				&& (ANTES_DEL_ONCE.contains(antes) || DESPUES_DEL_ONCE.contains(despues));
	}

}
