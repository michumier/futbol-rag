package com.futbolrag.api.chat;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.DetallePartido;
import com.futbolrag.api.DetallePartido.Alineacion;
import com.futbolrag.api.DetallePartido.Jugador;
import com.futbolrag.api.chat.Contrato.Consulta;
import com.futbolrag.api.chat.Contrato.Dato;
import com.futbolrag.api.chat.Contrato.Enlace;
import com.futbolrag.api.chat.Contrato.Llamada;
import com.futbolrag.api.chat.Contrato.Origen;
import com.futbolrag.api.chat.Contrato.Turno;
import com.futbolrag.api.futbol.ConsultasFutbol;
import com.futbolrag.api.futbol.NoEncontrado;
import com.futbolrag.api.futbol.Respuestas.Datos;
import com.futbolrag.api.futbol.Respuestas.Equipo;
import com.futbolrag.api.futbol.Respuestas.FichaEquipo;
import com.futbolrag.api.futbol.Respuestas.FichaPartido;
import com.futbolrag.api.futbol.Respuestas.FilaClasificacion;
import com.futbolrag.api.futbol.Respuestas.Goleador;
import com.futbolrag.api.futbol.Respuestas.Goleadores;
import com.futbolrag.api.futbol.Respuestas.LadoPartido;
import com.futbolrag.api.futbol.Respuestas.PartidoJugado;
import com.futbolrag.api.futbol.Respuestas.PuntoEvolucion;
import com.futbolrag.api.futbol.Respuestas.Resumen;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Las consultas que puede pedir el modelo: se comprueban, se hacen y se escriben de dos formas.
 * Para la persona, con sus datos. Para el modelo, solo nombres, palabras y huecos: ninguna cifra,
 * fecha ni jugador.
 */
@Component
class Herramientas {

	/** Los parámetros que llevan el nombre de un equipo. */
	static final List<String> DE_EQUIPO = List.of("equipo", "rival", "equipo_a", "equipo_b");

	private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

	private static final Locale ESPANOL = Locale.forLanguageTag("es-ES");

	private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ESPANOL);

	private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("H:mm", ESPANOL);

	private static final String SIN_DATO = "sin dato";

	private static final Map<String, String> SIN_CRONOLOGIA = Map.of(DetallePartido.PENDIENTE,
			"Todavía no tenemos el minuto a minuto de este partido.", DetallePartido.NO_DISPONIBLE,
			"La fuente no trae bien el minuto a minuto de este partido.");

	private static final Map<String, String> SIN_ALINEACIONES = Map.of(DetallePartido.PENDIENTE,
			"Todavía no tenemos las alineaciones de este partido.", DetallePartido.NO_DISPONIBLE,
			"La fuente no trae bien las alineaciones de este partido.");

	/** Lo que sale de una consulta: la tarjeta que se ve y lo que puede saber el modelo. */
	record Resultado(Consulta consulta, List<String> lineas, Map<String, String> huecos, Set<String> equipos,
			String frase, Hechos hechos) {
	}

	/** Lo que se puede pedir en {@code datos}; el primero de cada lista es lo que sale si no se pide nada. */
	private static final List<String> DATOS_TOTAL = List.of("puesto", "puntos", "goles_favor", "goles_contra",
			"partidos", "resultados", "xg", "tiros", "corners");

	private static final List<String> DATOS_CASA_Y_FUERA = List.of("puntos", "goles_favor", "goles_contra",
			"partidos", "resultados", "xg");

	private static final int DATOS_MAXIMO = 4;

	private static final String NINGUNO = "ninguno";

	/** Lo que se va apuntando de una consulta. */
	private static final class Hoja {

		final List<Dato> datos = new ArrayList<>();

		final List<String> lineas = new ArrayList<>();

		final Map<String, String> huecos = new LinkedHashMap<>();

		final Set<String> equipos = new LinkedHashSet<>();

		final Hechos hechos = new Hechos();

		/** Un hueco de un partido: es de los dos, y se sabe cómo quedó cada uno. */
		void delPartido(String clave, String local, String visitante, int golesLocal, int golesVisitante) {
			hechos.duenos().put(clave, List.of(local, visitante));
			hechos.resultados().put(clave, Map.of(local, signo(golesLocal - golesVisitante), visitante,
					signo(golesVisitante - golesLocal)));
		}

		private static char signo(int diferencia) {
			return diferencia > 0 ? 'V' : diferencia < 0 ? 'D' : 'E';
		}

		/** Lo que se pregunta; null, todo. El modelo solo recibe esto; en pantalla sale todo. */
		Set<String> pedidos;

		/** La frase, si la escribimos nosotros. */
		String frase;

		boolean pide(String dato) {
			return pedidos == null || pedidos.contains(dato);
		}

		/** Una comparación hecha por nosotros: el modelo solo puede copiarla entera. */
		void comparacion(String clave, String texto) {
			lineas.add(hueco(clave, texto));
		}

		/** Guarda el valor y devuelve su hueco; si falta, «no disponible» y sin hueco. */
		String hueco(String clave, String valor) {
			if (valor == null) {
				return "no disponible";
			}
			huecos.put(clave, valor);
			return "{" + clave + "}";
		}

		void dato(String etiqueta, String valor) {
			datos.add(new Dato(etiqueta, valor == null ? SIN_DATO : valor));
		}

		/** Una fila para la persona y, si se pregunta por ella, su línea para el modelo. */
		void fila(String categoria, String etiqueta, String paraElModelo, String clave, String valor) {
			dato(etiqueta, valor);
			if (categoria == null || pide(categoria)) {
				lineas.add(mayuscula(paraElModelo) + ": " + hueco(clave, valor));
			}
		}

	}

	private final ConsultasFutbol consultas;

	private final List<Modelo.Herramienta> declaradas = new ArrayList<>();

	private final Map<String, JsonNode> esquemas = new LinkedHashMap<>();

	private final String temporada;

	Herramientas(ConsultasFutbol consultas, Ajustes ajustes) {
		this.consultas = consultas;
		this.temporada = ajustes.temporada();
		try (InputStream json = getClass().getResourceAsStream("/prompts/herramientas.json")) {
			for (JsonNode h : JsonMapper.builder().build().readTree(json.readAllBytes())) {
				String nombre = h.path("name").stringValue();
				esquemas.put(nombre, h.path("parameters"));
				declaradas.add(new Modelo.Herramienta(nombre, h.path("description").stringValue(),
						h.path("parameters").toString()));
			}
		}
		catch (IOException ex) {
			throw new IllegalStateException("No se puede leer herramientas.json", ex);
		}
	}

	List<Modelo.Herramienta> declaradas() {
		return declaradas;
	}

	/**
	 * La llamada limpia, o vacío si no vale. Un equipo que falta se deja pasar: quien llama decide si
	 * pregunta cuál o la rechaza.
	 */
	Optional<Llamada> validar(String herramienta, Map<String, ?> parametros) {
		JsonNode esquema = herramienta == null ? null : esquemas.get(herramienta);
		if (esquema == null || parametros == null) {
			return Optional.empty();
		}
		Map<String, String> limpios = new LinkedHashMap<>();
		for (var parametro : parametros.entrySet()) {
			Object valor = parametro.getValue();
			if (valor == null || (valor instanceof String texto && vacio(texto))) {
				continue;
			}
			JsonNode propiedad = esquema.path("properties").path(parametro.getKey());
			if (propiedad.isMissingNode()) {
				return Optional.empty();
			}
			if (parametro.getKey().equals("datos")) {
				String datos = datosValidos(valor, DATOS_TOTAL);
				// Vacío es no decirlo; pedir algo que no existe, no.
				if (!(valor instanceof List<?> lista && lista.isEmpty())) {
					limpios.put("datos", datos.isEmpty() ? NINGUNO : datos);
				}
				continue;
			}
			if (propiedad.path("type").stringValue().equals("integer")) {
				Optional<String> numero = entero(valor, propiedad);
				if (numero.isEmpty()) {
					return Optional.empty();
				}
				limpios.put(parametro.getKey(), numero.get());
				continue;
			}
			if (!(valor instanceof String texto) || texto.length() > 100) {
				return Optional.empty();
			}
			if (propiedad.has("enum")) {
				// «Casa y fuera» o «Goles» no dejan lugar a dudas.
				texto = Nombres.normalizar(texto).replace(' ', '_');
				if (!contiene(propiedad.path("enum"), texto)) {
					return Optional.empty();
				}
			}
			limpios.put(parametro.getKey(), texto);
		}
		// Un partido contra sí mismo no existe: el rival sobra.
		if (limpios.containsKey("rival") && limpios.containsKey("equipo")
				&& Nombres.normalizar(limpios.get("rival")).equals(Nombres.normalizar(limpios.get("equipo")))) {
			limpios.remove("rival");
		}
		if (herramienta.equals("ficha_partido")) {
			limpios.putIfAbsent("detalle", "resumen");
		}
		for (JsonNode obligatorio : esquema.path("required")) {
			String nombre = obligatorio.stringValue();
			if (!limpios.containsKey(nombre) && !DE_EQUIPO.contains(nombre)) {
				return Optional.empty();
			}
		}
		return Optional.of(new Llamada(herramienta, limpios));
	}

	/** Llega como número del modelo y como texto del historial. */
	private static Optional<String> entero(Object valor, JsonNode propiedad) {
		String texto = valor instanceof Number n ? String.valueOf(n.intValue()) : String.valueOf(valor).strip();
		if (!texto.matches("\\d{1,3}")) {
			return Optional.empty();
		}
		int n = Integer.parseInt(texto);
		return n < propiedad.path("minimum").intValue() || n > propiedad.path("maximum").intValue() ? Optional.empty()
				: Optional.of(String.valueOf(n));
	}

	private static boolean vacio(String texto) {
		return texto.isBlank() || texto.strip().equalsIgnoreCase("null") || texto.strip().equalsIgnoreCase("none");
	}

	/** Llega como lista del modelo y como texto con comas del historial. Lo que no vale se ignora. */
	private static String datosValidos(Object valor, List<String> posibles) {
		List<?> lista = valor instanceof List<?> l ? l : List.of(String.valueOf(valor).split(","));
		return String.join(",", lista.stream()
			.map(dato -> Nombres.normalizar(String.valueOf(dato)).replace(' ', '_'))
			.filter(posibles::contains)
			.distinct()
			.limit(DATOS_MAXIMO)
			.toList());
	}

	private static boolean sinAmbito(Llamada llamada) {
		return llamada.parametros().getOrDefault("ambito", "total").equals("total");
	}

	/** Si lo que se pide no existe, o no en ese ámbito. */
	boolean datosImposibles(Llamada llamada) {
		String datos = llamada.parametros().get("datos");
		return datos != null && datosValidos(datos, sinAmbito(llamada) ? DATOS_TOTAL : DATOS_CASA_Y_FUERA).isEmpty();
	}

	/**
	 * Pone qué se pregunta: lo que pide el modelo; si no lo dice y de la consulta anterior solo cambia
	 * el equipo o el ámbito («¿Y el Barça?», «¿Y fuera?»), lo de aquella; y si no, puesto y puntos en
	 * total, o puntos en casa o fuera. Vacío si lo que toca no existe en ese ámbito.
	 */
	Optional<Llamada> conDatos(Llamada llamada, List<Turno> historial) {
		if (!esquemas.get(llamada.herramienta()).path("properties").has("datos")) {
			return Optional.of(llamada);
		}
		boolean total = sinAmbito(llamada);
		String datos = llamada.parametros().get("datos");
		if (datos == null && !historial.isEmpty()) {
			for (Llamada anterior : historial.get(historial.size() - 1).consultas()) {
				if (anterior.herramienta().equals(llamada.herramienta()) && cambiaUnaCosa(anterior, llamada)) {
					datos = anterior.parametros().get("datos");
				}
			}
		}
		String validos = datos == null ? (total ? "puesto,puntos" : "puntos")
				: datosValidos(datos, total ? DATOS_TOTAL : DATOS_CASA_Y_FUERA);
		if (validos.isEmpty()) {
			return Optional.empty();
		}
		Map<String, String> parametros = new LinkedHashMap<>(llamada.parametros());
		parametros.put("datos", validos);
		return Optional.of(new Llamada(llamada.herramienta(), parametros));
	}

	private static boolean cambiaUnaCosa(Llamada antes, Llamada ahora) {
		boolean equipo = DE_EQUIPO.stream()
			.anyMatch(k -> !java.util.Objects.equals(antes.parametros().get(k), ahora.parametros().get(k)));
		boolean ambito = !java.util.Objects.equals(antes.parametros().get("ambito"), ahora.parametros().get("ambito"));
		return equipo != ambito;
	}

	/** Si tiene todos los equipos que hacen falta. */
	boolean completa(Llamada llamada) {
		for (JsonNode obligatorio : esquemas.get(llamada.herramienta()).path("required")) {
			if (!llamada.parametros().containsKey(obligatorio.stringValue())) {
				return false;
			}
		}
		return true;
	}

	private static boolean contiene(JsonNode lista, String valor) {
		for (JsonNode elemento : lista) {
			if (elemento.stringValue().equals(valor)) {
				return true;
			}
		}
		return false;
	}

	/** Los equipos por los que pregunta la llamada: los que nombra o, en una tabla, todos los suyos. */
	List<String> equiposDe(Llamada llamada, Nombres nombres) {
		if (llamada.herramienta().equals("clasificacion")) {
			return consultas.clasificacion(llamada.parametros().get("liga")).equipos().stream()
				.map(fila -> fila.equipo().id())
				.toList();
		}
		return DE_EQUIPO.stream()
			.map(llamada.parametros()::get)
			.filter(nombre -> nombre != null)
			.flatMap(nombre -> nombres.resolver(nombre).stream())
			.toList();
	}

	/** Lo que se está buscando, antes de buscarlo. Los equipos ya van por id. */
	String titulo(Llamada llamada, Nombres nombres) {
		Map<String, String> p = llamada.parametros();
		Function<String, String> equipo = clave -> nombres.equipo(p.get(clave)).nombre();
		return switch (llamada.herramienta()) {
			case "clasificacion" -> "Clasificación de " + liga(p.get("liga"));
			case "cifras_equipo" -> equipo.apply("equipo") + " · cifras " + switch (p.get("ambito")) {
				case "casa" -> "en casa";
				case "fuera" -> "fuera de casa";
				case "casa_y_fuera" -> "en casa y fuera";
				default -> "de la temporada";
			};
			case "evolucion" -> equipo.apply("equipo") + " · evolución en la tabla";
			case "distancia" -> equipo.apply("equipo") + " · distancias en la tabla";
			case "racha" -> equipo.apply("equipo") + " · racha";
			case "goleadores" -> equipo.apply("equipo") + " · goleadores de la temporada";
			case "partidos_equipo" -> equipo.apply("equipo")
					+ (p.get("cuales").equals("proximo") ? " · próximo partido" : " · últimos partidos");
			case "ficha_partido" -> equipo.apply("equipo")
					+ (p.containsKey("rival") ? " contra " + equipo.apply("rival") : "") + " · " + switch (p.get("detalle")) {
						case "goles" -> "goles de un partido";
						case "alineaciones" -> "alineaciones de un partido";
						default -> "un partido";
					};
			default -> equipo.apply("equipo_a") + " y " + equipo.apply("equipo_b") + " · comparación";
		};
	}

	/** Vacío si no hay ese partido. */
	Optional<Resultado> consultar(Llamada llamada, Nombres nombres) {
		try {
			return switch (llamada.herramienta()) {
				case "clasificacion" -> Optional.of(clasificacion(llamada, nombres));
				case "cifras_equipo" -> Optional.of(cifras(llamada, nombres));
				case "evolucion" -> evolucion(llamada, nombres);
				case "distancia" -> distancia(llamada, nombres);
				case "racha" -> racha(llamada, nombres);
				case "goleadores" -> Optional.of(goleadores(llamada, nombres));
				case "partidos_equipo" ->
					llamada.parametros().get("cuales").equals("proximo") ? proximo(llamada, nombres)
							: ultimos(llamada, nombres);
				case "ficha_partido" -> ficha(llamada, nombres);
				default -> Optional.of(comparar(llamada, nombres));
			};
		}
		catch (NoEncontrado ex) {
			return Optional.empty();
		}
	}

	private Resultado clasificacion(Llamada llamada, Nombres nombres) {
		var tabla = consultas.clasificacion(llamada.parametros().get("liga"));
		Hoja hoja = new Hoja();
		hoja.lineas.add("Tabla de " + liga(tabla.liga()) + ", de arriba abajo:");
		if (!tabla.equipos().isEmpty()) {
			hoja.comparacion(tabla.liga() + ".comparacion.lider",
					el(tabla.equipos().get(0).equipo()) + " va líder de " + liga(tabla.liga()));
		}
		int lider = tabla.equipos().isEmpty() ? 0 : tabla.equipos().get(0).puntos();
		for (FilaClasificacion fila : tabla.equipos()) {
			String clave = tabla.liga() + ".puesto_" + fila.posicion() + ".";
			Map<String, String> valores = new LinkedHashMap<>();
			valores.put("posicion", puesto(fila.posicion()));
			valores.put("puntos", puntos(fila.puntos()));
			valores.put("jugados", partidos(fila.jugados()));
			valores.put("goles_favor", goles(fila.golesFavor()) + " a favor");
			valores.put("goles_contra", goles(fila.golesContra()) + " en contra");
			valores.put("distancia", "a " + puntos(lider - fila.puntos()) + " del líder");
			hoja.equipos.add(fila.equipo().id());
			valores.keySet().forEach(k -> hoja.hechos.duenos().put(clave + k, List.of(fila.equipo().id())));
			if (fila.posicion() == 1) {
				hoja.hechos.lideres().put(fila.equipo().id(), liga(tabla.liga()));
			}
			hoja.dato(fila.equipo().nombre(), String.join(" · ", valores.values()));
			hoja.lineas.add(fila.equipo().nombre() + ": puesto " + hoja.hueco(clave + "posicion", valores.get("posicion"))
					+ ", puntos " + hoja.hueco(clave + "puntos", valores.get("puntos")) + ", jugados "
					+ hoja.hueco(clave + "jugados", valores.get("jugados")) + ", goles "
					+ hoja.hueco(clave + "goles_favor", valores.get("goles_favor")) + " y "
					+ hoja.hueco(clave + "goles_contra", valores.get("goles_contra")) + ", "
					+ hoja.hueco(clave + "distancia", valores.get("distancia")));
		}
		return resultado(llamada, nombres, hoja, true, List.of(origen(tabla.datos())), enlaceLiga(tabla.liga()));
	}

	private Resultado cifras(Llamada llamada, Nombres nombres) {
		FichaEquipo ficha = consultas.equipo(llamada.parametros().get("equipo"));
		String ambito = llamada.parametros().get("ambito");
		Hoja hoja = new Hoja();
		hoja.pedidos = Set.of(llamada.parametros().get("datos").split(","));
		hoja.equipos.add(ficha.equipo().id());
		switch (ambito) {
			case "total" -> {
				total(hoja, ficha, "");
				if (hoja.pide("puesto") && Integer.valueOf(1).equals(ficha.posicion())) {
					hoja.hechos.lideres().put(ficha.equipo().id(), liga(ficha.liga()));
					hoja.comparacion(ficha.equipo().id() + ".comparacion.lider",
							el(ficha.equipo()) + " va líder de " + liga(ficha.liga()));
				}
			}
			case "casa" -> resumen(hoja, ficha.equipo(), "casa", ficha.casa(), " en casa", "");
			case "fuera" -> resumen(hoja, ficha.equipo(), "fuera", ficha.fuera(), " fuera de casa", "");
			default -> {
				resumen(hoja, ficha.equipo(), "casa", ficha.casa(), " en casa", "");
				resumen(hoja, ficha.equipo(), "fuera", ficha.fuera(), " fuera de casa", "");
				casaContraFuera(hoja, ficha);
			}
		}
		return resultado(llamada, nombres, hoja, false, List.of(origen(ficha.datos())),
				enlaceEquipo(ficha.equipo(), ficha.liga()));
	}

	private static void casaContraFuera(Hoja hoja, FichaEquipo ficha) {
		Resumen casa = ficha.casa();
		Resumen fuera = ficha.fuera();
		record Cuenta(String dato, double casa, double fuera, String verbo, String que) {
		}
		List<Cuenta> cuentas = new ArrayList<>(List.of(
				new Cuenta("puntos", casa.puntos(), fuera.puntos(), "ha sumado", "puntos"),
				new Cuenta("goles_favor", casa.golesFavor(), fuera.golesFavor(), "ha marcado", "goles"),
				new Cuenta("goles_contra", casa.golesContra(), fuera.golesContra(), "ha encajado", "goles"),
				new Cuenta("partidos", casa.jugados(), fuera.jugados(), "ha jugado", "partidos"),
				new Cuenta("resultados", casa.ganados(), fuera.ganados(), "ha ganado", "partidos")));
		if (casa.xgFavor() != null && fuera.xgFavor() != null) {
			cuentas.add(new Cuenta("xg", casa.xgFavor().doubleValue(), fuera.xgFavor().doubleValue(), "ha generado",
					"goles esperados"));
		}
		for (Cuenta c : cuentas) {
			if (hoja.pide(c.dato())) {
				String cuanto = c.casa() == c.fuera()
						? (c.que().equals("goles esperados") || c.que().equals("goles") || c.que().equals("puntos")
								|| c.que().equals("partidos") ? "los mismos " : "lo mismo en ") + c.que()
						: (c.casa() > c.fuera() ? "más " : "menos ") + c.que();
				hoja.comparacion(ficha.equipo().id() + ".comparacion_casa_fuera." + c.dato(),
						el(ficha.equipo()) + " " + c.verbo() + " " + cuanto + " en casa que fuera");
			}
		}
	}

	/** {@code sufijo} distingue las filas cuando hay dos equipos. */
	private static void total(Hoja hoja, FichaEquipo ficha, String sufijo) {
		String id = ficha.equipo().id();
		String del = " " + del(ficha.equipo());
		hoja.fila("puesto", "Puesto" + sufijo, "puesto" + del, id + ".total.posicion", puesto(ficha.posicion()));
		resumen(hoja, ficha.equipo(), "total", ficha.total(), "", sufijo);
		medias(hoja, ficha, sufijo);
	}

	private static void medias(Hoja hoja, FichaEquipo ficha, String sufijo) {
		String clave = ficha.equipo().id() + ".media.";
		String del = " " + del(ficha.equipo());
		hoja.fila("tiros", "Tiros por partido" + sufijo, "tiros por partido" + del, clave + "tiros",
				decimal(ficha.media().tiros(), "tiros"));
		hoja.fila("tiros", "Tiros a puerta por partido" + sufijo, "tiros a puerta por partido" + del,
				clave + "tiros_puerta", decimal(ficha.media().tirosPuerta(), "tiros a puerta"));
		hoja.fila("corners", "Córners por partido" + sufijo, "córners por partido" + del, clave + "corners",
				decimal(ficha.media().corners(), "córners"));
	}

	private static void resumen(Hoja hoja, Equipo equipo, String ambito, Resumen r, String donde, String sufijo) {
		String clave = equipo.id() + "." + ambito + ".";
		String del = " " + del(equipo) + donde;
		String cola = donde + sufijo;
		hoja.fila("puntos", "Puntos" + cola, "puntos" + del, clave + "puntos", puntos(r.puntos()));
		hoja.fila("goles_favor", "Goles a favor" + cola, "goles a favor" + del, clave + "goles_favor",
				goles(r.golesFavor()));
		hoja.fila("goles_contra", "Goles en contra" + cola, "goles en contra" + del, clave + "goles_contra",
				goles(r.golesContra()));
		hoja.fila("partidos", "Partidos jugados" + cola, "partidos jugados" + del, clave + "jugados",
				partidos(r.jugados()));
		hoja.fila("resultados", "Partidos ganados" + cola, "partidos ganados" + del, clave + "ganados",
				partidos(r.ganados()));
		hoja.fila("resultados", "Partidos empatados" + cola, "partidos empatados" + del, clave + "empatados",
				partidos(r.empatados()));
		hoja.fila("resultados", "Partidos perdidos" + cola, "partidos perdidos" + del, clave + "perdidos",
				partidos(r.perdidos()));
		hoja.fila("xg", "Goles esperados a favor" + cola, "goles esperados a favor" + del, clave + "xg_favor",
				decimal(r.xgFavor(), "goles esperados"));
		hoja.fila("xg", "Goles esperados en contra" + cola, "goles esperados en contra" + del, clave + "xg_contra",
				decimal(r.xgContra(), "goles esperados"));
	}

	private Resultado comparar(Llamada llamada, Nombres nombres) {
		FichaEquipo a = consultas.equipo(llamada.parametros().get("equipo_a"));
		FichaEquipo b = consultas.equipo(llamada.parametros().get("equipo_b"));
		boolean mismaLiga = a.liga().equals(b.liga());
		Hoja hoja = new Hoja();
		hoja.pedidos = Set.of(llamada.parametros().get("datos").split(","));
		hoja.equipos.add(a.equipo().id());
		hoja.equipos.add(b.equipo().id());
		for (FichaEquipo f : List.of(a, b)) {
			hoja.fila("puntos", "Puntos · " + f.equipo().nombre(), "puntos " + del(f.equipo()),
					f.equipo().id() + ".total.puntos", puntos(f.total().puntos()));
		}
		if (mismaLiga) {
			String diferencia = puntos(Math.abs(a.total().puntos() - b.total().puntos()));
			hoja.dato("Diferencia de puntos", diferencia);
			if (hoja.pide("puntos")) {
				hoja.comparacion(a.equipo().id() + "-" + b.equipo().id() + ".comparacion.diferencia",
						"entre " + el(a.equipo()) + " y " + el(b.equipo()) + " hay una diferencia de " + diferencia);
			}
		}
		else {
			String aviso = "juegan en ligas distintas, así que no miden lo mismo";
			hoja.dato("Aviso", aviso);
			hoja.lineas.add("Aviso: " + aviso);
		}
		for (FichaEquipo f : List.of(a, b)) {
			Hoja propia = new Hoja();
			propia.pedidos = hoja.pedidos;
			total(propia, f, " · " + f.equipo().nombre());
			// Los puntos ya están arriba.
			propia.datos.stream().filter(d -> !d.etiqueta().startsWith("Puntos")).forEach(hoja.datos::add);
			propia.lineas.stream().filter(l -> !l.startsWith("Puntos ")).forEach(hoja.lineas::add);
			propia.huecos.forEach((clave, valor) -> {
				if (!clave.endsWith(".total.puntos")) {
					hoja.huecos.put(clave, valor);
				}
			});
		}
		for (FichaEquipo f : List.of(a, b)) {
			if (Integer.valueOf(1).equals(f.posicion())) {
				hoja.hechos.lideres().put(f.equipo().id(), liga(f.liga()));
			}
		}
		comparaciones(hoja, a, b, mismaLiga);
		Set<String> ids = Set.of(a.equipo().id(), b.equipo().id());
		Enlace enlace = ids.equals(Set.of("oviedo", "real-madrid")) ? new Enlace("Comparador", "/comparador")
				: enlaceLiga(a.liga());
		// Cada liga se importa por su cuenta: de dos ligas, dos orígenes.
		List<Origen> origenes = mismaLiga ? List.of(origen(a.datos()))
				: List.of(origen(a.datos()), origen(b.datos()));
		return resultado(llamada, nombres, hoja, false, origenes, enlace);
	}

	private static void comparaciones(Hoja hoja, FichaEquipo a, FichaEquipo b, boolean mismaLiga) {
		record Cuenta(String dato, Double a, Double b, boolean ganaElMenor, String antes, String igual) {
		}
		Resumen uno = a.total();
		Resumen otro = b.total();
		List<Cuenta> cuentas = List.of(
				// Los puestos de dos ligas no se comparan.
				new Cuenta("puesto", mismaLiga ? numero(a.posicion()) : null, mismaLiga ? numero(b.posicion()) : null,
						true, "va por delante", "van igualados en la clasificación"),
				new Cuenta("puntos", numero(uno.puntos()), numero(otro.puntos()), false, "tiene más puntos",
						"tienen los mismos puntos"),
				new Cuenta("goles_favor", numero(uno.golesFavor()), numero(otro.golesFavor()), false,
						"ha marcado más goles", "han marcado los mismos goles"),
				new Cuenta("goles_contra", numero(uno.golesContra()), numero(otro.golesContra()), true,
						"ha encajado menos goles", "han encajado los mismos goles"),
				new Cuenta("partidos", numero(uno.jugados()), numero(otro.jugados()), false, "ha jugado más partidos",
						 "han jugado los mismos partidos"),
				new Cuenta("resultados", numero(uno.ganados()), numero(otro.ganados()), false,
						"ha ganado más partidos", "han ganado los mismos partidos"),
				new Cuenta("xg", numero(uno.xgFavor()), numero(otro.xgFavor()), false, "genera más goles esperados",
						 "generan los mismos goles esperados"),
				new Cuenta("tiros", numero(a.media().tiros()), numero(b.media().tiros()), false,
						"tira más por partido", "tiran lo mismo por partido"),
				new Cuenta("corners", numero(a.media().corners()), numero(b.media().corners()), false,
						"saca más córners por partido", "sacan los mismos córners por partido"));
		for (Cuenta c : cuentas) {
			if (!hoja.pide(c.dato()) || c.a() == null || c.b() == null) {
				continue;
			}
			boolean primero = c.ganaElMenor() ? c.a() < c.b() : c.a() > c.b();
			Equipo mejor = primero ? a.equipo() : b.equipo();
			Equipo peor = primero ? b.equipo() : a.equipo();
			// «va por delante del Sevilla en la clasificación», pero «tiene más puntos que el Sevilla».
			String contra = c.dato().equals("puesto") ? " " + del(peor) + " en la clasificación" : " que " + el(peor);
			String texto = c.a().equals(c.b()) ? el(a.equipo()) + " y " + el(b.equipo()) + " " + c.igual()
					: el(mejor) + " " + c.antes() + contra;
			hoja.comparacion(a.equipo().id() + "-" + b.equipo().id() + ".comparacion." + c.dato(), texto);
		}
	}

	private static Double numero(Number n) {
		return n == null ? null : n.doubleValue();
	}

	/** «el Sevilla», «la Real Sociedad», «Las Palmas». */
	private static String el(Equipo equipo) {
		String nombre = equipo.nombre();
		if (nombre.startsWith("Las ")) {
			return nombre;
		}
		return (nombre.startsWith("Real Sociedad") ? "la " : "el ") + nombre;
	}

	private static String del(Equipo equipo) {
		String el = el(equipo);
		return el.startsWith("el ") ? "del " + el.substring(3) : "de " + el;
	}

	private static String mayuscula(String texto) {
		return texto.substring(0, 1).toUpperCase(ESPANOL) + texto.substring(1);
	}

	private Optional<Resultado> evolucion(Llamada llamada, Nombres nombres) {
		var evolucion = consultas.evolucion(llamada.parametros().get("equipo"));
		List<PuntoEvolucion> puntos = evolucion.puntos();
		if (puntos.isEmpty()) {
			return Optional.empty();
		}
		PuntoEvolucion primero = puntos.get(0);
		PuntoEvolucion actual = puntos.get(puntos.size() - 1);
		PuntoEvolucion mejor = primero;
		PuntoEvolucion peor = primero;
		for (PuntoEvolucion punto : puntos) {
			mejor = punto.posicion() < mejor.posicion() ? punto : mejor;
			peor = punto.posicion() > peor.posicion() ? punto : peor;
		}
		Equipo equipo = evolucion.equipo();
		String clave = equipo.id() + ".evolucion.";
		String del = " " + del(equipo);
		Hoja hoja = new Hoja();
		hoja.equipos.add(equipo.id());
		hoja.fila(null, "Puesto actual", "puesto actual" + del, clave + "actual", puesto(actual.posicion()));
		hoja.fila(null, "Mejor puesto", "mejor puesto" + del, clave + "mejor", puesto(mejor.posicion()));
		hoja.fila(null, "Mejor puesto, por primera vez", "fecha del mejor puesto" + del, clave + "mejor_fecha",
				dia(mejor.fecha()));
		hoja.fila(null, "Peor puesto", "peor puesto" + del, clave + "peor", puesto(peor.posicion()));
		hoja.fila(null, "Peor puesto, por primera vez", "fecha del peor puesto" + del, clave + "peor_fecha",
				dia(peor.fecha()));
		hoja.fila(null, "Puesto tras el primer partido", "puesto" + del + " tras el primer partido", clave + "primero",
				puesto(primero.posicion()));
		String va = actual.posicion() < primero.posicion() ? "está mejor en la tabla que"
				: actual.posicion() > primero.posicion() ? "está peor en la tabla que" : "está igual en la tabla que";
		hoja.comparacion(equipo.id() + ".comparacion.evolucion", el(equipo) + " " + va + " tras el primer partido");
		return Optional.of(resultado(llamada, nombres, hoja, false, List.of(origen(evolucion.datos())),
				enlaceEquipo(equipo, evolucion.liga())));
	}

	/**
	 * A cuánto está de otro puesto. Las zonas (ascenso, playoff, descenso) solo sirven para saber qué
	 * puesto mirar: en pantalla se habla de puestos, porque los filiales no ascienden.
	 */
	private Optional<Resultado> distancia(Llamada llamada, Nombres nombres) {
		Map<String, String> p = llamada.parametros();
		String id = p.get("equipo");
		var tabla = consultas.clasificacion(consultas.equipo(id).liga());
		List<FilaClasificacion> filas = tabla.equipos();
		int yo = 0;
		while (yo < filas.size() && !filas.get(yo).equipo().id().equals(id)) {
			yo++;
		}
		if (yo == filas.size() || filas.get(yo).jugados() == 0) {
			return Optional.empty();
		}
		FilaClasificacion mia = filas.get(yo);
		int puesto = yo + 1;
		boolean primera = tabla.liga().equals("primera");
		int descenso = filas.size() - (primera ? 2 : 3); // el primero de los que bajan
		// De cada zona, el rival que cuenta: al que hay que alcanzar o el que viene detrás.
		Map<String, Integer> zonas = new LinkedHashMap<>();
		zonas.put("lider", puesto == 1 ? 2 : 1);
		if (!primera) {
			zonas.put("ascenso", puesto <= 2 ? 3 : 2);
			zonas.put("playoff", puesto <= 6 ? 7 : 6);
		}
		zonas.put("descenso", puesto >= descenso ? descenso - 1 : descenso);
		if (p.containsKey("puesto")) {
			int otro = Integer.parseInt(p.get("puesto"));
			zonas = otro > filas.size() ? zonas
					: new LinkedHashMap<>(Map.of("puesto", otro != puesto ? otro : otro < filas.size() ? otro + 1 : otro - 1));
		}
		else if (zonas.containsKey(p.get("respecto_a"))) {
			zonas = new LinkedHashMap<>(Map.of(p.get("respecto_a"), zonas.get(p.get("respecto_a"))));
		}
		zonas.values().removeIf(otro -> otro < 1 || otro > filas.size());
		if (zonas.isEmpty()) {
			return Optional.empty();
		}
		Hoja hoja = new Hoja();
		hoja.equipos.add(id);
		if (puesto == 1) {
			hoja.hechos.lideres().put(id, liga(tabla.liga()));
		}
		hoja.dato(puesto(puesto) + " · " + mia.equipo().nombre(), puntos(mia.puntos()) + " · " + partidos(mia.jugados()));
		boolean varias = zonas.size() > 1;
		zonas.forEach((zona, otro) -> {
			FilaClasificacion suya = filas.get(otro - 1);
			hoja.equipos.add(suya.equipo().id());
			int diferencia = mia.puntos() - suya.puntos();
			String quien = puesto(otro) + ", " + el(suya.equipo());
			String frase = el(mia.equipo()) + (diferencia == 0 ? " está igualado a puntos con el " + quien
					: diferencia < 0 ? " está a " + puntos(-diferencia) + " del " + quien
							: " le saca " + puntos(diferencia) + " al " + quien);
			hoja.dato(puesto(otro) + " · " + suya.equipo().nombre(), puntos(suya.puntos()) + " · "
					+ partidos(suya.jugados()) + " · diferencia de " + puntos(Math.abs(diferencia)));
			hoja.lineas.add(hoja.hueco(id + ".comparacion.distancia_" + zona, frase) + (varias ? " (" + zona + ")" : ""));
		});
		return Optional.of(resultado(llamada, nombres, hoja, false, List.of(origen(tabla.datos())),
				enlaceLiga(tabla.liga())));
	}

	private Optional<Resultado> racha(Llamada llamada, Nombres nombres) {
		String id = llamada.parametros().get("equipo");
		var lista = consultas.partidosDeEquipo(id);
		if (lista.partidos().isEmpty()) {
			return Optional.empty();
		}
		Rachas r = Rachas.de(lista.partidos().stream().map(p -> como(p, id).charAt(0)).toList());
		Equipo equipo = nombres.equipo(id);
		String el = el(equipo);
		String balance = cuenta(r.ganados(), "victoria", "victorias") + ", " + cuenta(r.empatados(), "empate", "empates")
				+ " y " + cuenta(r.perdidos(), "derrota", "derrotas");
		// Si abarca toda la temporada, puede venir de la anterior, que no la tenemos.
		java.util.function.IntFunction<String> toda = n -> n == r.partidos() ? " esta temporada" : "";
		Map<String, String> frases = new LinkedHashMap<>();
		frases.put("sin_perder", r.sinPerder() == 0 ? el + " perdió su último partido"
				: el + " lleva " + partidos(r.sinPerder()) + " sin perder" + toda.apply(r.sinPerder()));
		frases.put("sin_ganar", r.sinGanar() == 0 ? el + " ganó su último partido"
				: el + " lleva " + partidos(r.sinGanar()) + " sin ganar" + toda.apply(r.sinGanar()));
		frases.put("victorias_seguidas", r.victorias() == 0 ? el + " no ganó su último partido"
				: el + " lleva " + cuenta(r.victorias(), "victoria seguida", "victorias seguidas")
						+ toda.apply(r.victorias()));
		frases.put("derrotas_seguidas", r.derrotas() == 0 ? el + " no perdió su último partido"
				: el + " lleva " + cuenta(r.derrotas(), "derrota seguida", "derrotas seguidas")
						+ toda.apply(r.derrotas()));
		frases.put("ultimos_cinco", el + " suma " + puntos(r.puntos()) + (r.ultimos() == 1 ? " en su único partido"
				: " en sus últimos " + partidos(r.ultimos())) + ": " + balance);
		Hoja hoja = new Hoja();
		hoja.equipos.add(id);
		hoja.dato("Sin perder", partidos(r.sinPerder()));
		hoja.dato("Sin ganar", partidos(r.sinGanar()));
		hoja.dato("Victorias seguidas", cuenta(r.victorias(), "victoria", "victorias"));
		hoja.dato("Derrotas seguidas", cuenta(r.derrotas(), "derrota", "derrotas"));
		hoja.dato("Últimos " + partidos(r.ultimos()), balance + " · " + puntos(r.puntos()));
		String que = llamada.parametros().get("que");
		List<String> cuales = que != null ? List.of(que)
				: List.of("ultimos_cinco", r.sinPerder() > 0 ? "sin_perder" : "sin_ganar");
		cuales.forEach(cual -> hoja.comparacion(id + ".comparacion.racha_" + cual, frases.get(cual)));
		return Optional.of(resultado(llamada, nombres, hoja, false, List.of(origen(lista.datos())),
				enlaceEquipo(equipo, lista.liga())));
	}

	/** El modelo no ve a los jugadores: la frase es nuestra. */
	private Resultado goleadores(Llamada llamada, Nombres nombres) {
		Goleadores g = consultas.goleadores(llamada.parametros().get("equipo"));
		String del = del(g.equipo());
		Hoja hoja = new Hoja();
		if (g.completos() < g.jugados()) {
			// Una suma a medias señalaría a quien no es.
			hoja.dato("Partidos con sus goles", g.completos() + " de " + partidos(g.jugados()));
			hoja.frase = "Solo sé quién marcó en " + g.completos() + " de los " + partidos(g.jugados()) + " " + del
					+ ", así que no puedo decir quién es su máximo goleador.";
		}
		else {
			for (Goleador j : g.jugadores()) {
				hoja.dato(j.nombre(), goles(j.goles()) + (j.penaltis() > 0 ? " (" + j.penaltis() + " de penalti)" : ""));
			}
			if (g.propiaPuerta() > 0) {
				hoja.dato("Del rival, en propia puerta", goles(g.propiaPuerta()));
			}
			if (g.sinIdentificar() > 0) {
				hoja.dato("Sin identificar", goles(g.sinIdentificar()));
			}
			hoja.frase = maximos(g, del);
		}
		List<Origen> origenes = new ArrayList<>(List.of(origen(g.datos())));
		if (g.consultado() != null) {
			origenes.add(new Origen("Highlightly", null, g.consultado(), false, null));
		}
		return resultado(llamada, nombres, hoja, true, origenes, enlaceEquipo(g.equipo(), g.liga()));
	}

	private static String maximos(Goleadores g, String del) {
		if (g.jugadores().isEmpty()) {
			return g.propiaPuerta() + g.sinIdentificar() > 0 ? "Los goles " + del + " se enseñan debajo."
					: "No hay goles " + del + " esta temporada.";
		}
		int tope = g.jugadores().get(0).goles();
		int segundo = g.jugadores().stream().mapToInt(Goleador::goles).filter(n -> n < tope).findFirst().orElse(0);
		// Con goles sin nombre, el primero podría ser otro.
		if (g.sinIdentificar() > 0 && segundo + g.sinIdentificar() >= tope) {
			return "Los goleadores " + del + " se enseñan debajo; hay goles sin identificar.";
		}
		List<String> primeros = g.jugadores().stream().filter(j -> j.goles() == tope).map(Goleador::nombre).toList();
		if (primeros.size() == 1) {
			return "El máximo goleador " + del + " es " + primeros.get(0) + ", con " + goles(tope)
					+ ". Debajo están todos.";
		}
		return "Los máximos goleadores " + del + " son "
				+ String.join(", ", primeros.subList(0, primeros.size() - 1)) + " y " + primeros.getLast()
				+ ", empatados con " + goles(tope) + ". Debajo están todos.";
	}

	private Optional<Resultado> ultimos(Llamada llamada, Nombres nombres) {
		String id = llamada.parametros().get("equipo");
		var lista = consultas.partidosDeEquipo(id);
		List<PartidoJugado> todos = lista.partidos();
		if (todos.isEmpty()) {
			return Optional.empty();
		}
		Hoja hoja = new Hoja();
		hoja.equipos.add(id);
		hoja.lineas.add("Últimos partidos, del más reciente al más antiguo:");
		for (int i = 0; i < Math.min(5, todos.size()); i++) {
			PartidoJugado partido = todos.get(todos.size() - 1 - i);
			boolean enCasa = partido.local().equipo().id().equals(id);
			Equipo rival = (enCasa ? partido.visitante() : partido.local()).equipo();
			String clave = id + (enCasa ? ".casa" : ".fuera") + ".partido_" + (i + 1) + ".";
			String marcador = marcador(partido.local().goles(), partido.visitante().goles());
			String fecha = dia(partido.inicio());
			hoja.equipos.add(rival.id());
			for (String k : List.of("marcador", "fecha")) {
				hoja.delPartido(clave + k, partido.local().equipo().id(), partido.visitante().equipo().id(),
						partido.local().goles(), partido.visitante().goles());
			}
			hoja.dato((enCasa ? "En casa contra " : "Fuera contra ") + rival.nombre(), marcador + " · " + fecha);
			hoja.lineas.add(como(partido, id) + " " + del(nombres.equipo(id)) + " contra " + rival.nombre()
					+ (enCasa ? ", en casa" : ", fuera") + ": marcador " + hoja.hueco(clave + "marcador", marcador)
					+ ", fecha " + hoja.hueco(clave + "fecha", fecha));
		}
		return Optional.of(resultado(llamada, nombres, hoja, true, List.of(origen(lista.datos())),
				enlaceEquipo(nombres.equipo(id), lista.liga())));
	}

	private Optional<Resultado> proximo(Llamada llamada, Nombres nombres) {
		FichaEquipo ficha = consultas.equipo(llamada.parametros().get("equipo"));
		var calendario = ficha.calendario();
		var proximo = calendario.proximo();
		if (proximo == null) {
			return Optional.empty();
		}
		boolean enCasa = proximo.local().id().equals(ficha.equipo().id());
		Equipo rival = enCasa ? proximo.visitante() : proximo.local();
		String clave = ficha.equipo().id() + (enCasa ? ".casa" : ".fuera") + ".proximo.fecha";
		String fecha = dia(proximo.inicio()) + " a las " + HORA.format(proximo.inicio().atZone(MADRID));
		Hoja hoja = new Hoja();
		hoja.equipos.add(ficha.equipo().id());
		hoja.equipos.add(rival.id());
		hoja.hechos.duenos().put(clave, List.of(ficha.equipo().id(), rival.id()));
		hoja.dato((enCasa ? "En casa contra " : "Fuera contra ") + rival.nombre(), fecha);
		hoja.lineas.add("Próximo partido " + del(ficha.equipo()) + (enCasa ? ", en casa" : ", fuera")
				+ ", contra " + rival.nombre() + ": " + hoja.hueco(clave, fecha));
		Origen origen = new Origen(calendario.fuente(), null, calendario.ultimaComprobacion(), calendario.antiguo(),
				calendario.aviso());
		return Optional.of(resultado(llamada, nombres, hoja, true, List.of(origen),
				enlaceEquipo(ficha.equipo(), ficha.liga())));
	}

	private Optional<Resultado> ficha(Llamada llamada, Nombres nombres) {
		Map<String, String> p = llamada.parametros();
		String id = p.get("equipo");
		List<PartidoJugado> candidatos = consultas.partidosDeEquipo(id).partidos().stream().filter(partido -> {
			boolean enCasa = partido.local().equipo().id().equals(id);
			String rival = (enCasa ? partido.visitante() : partido.local()).equipo().id();
			return (!p.containsKey("rival") || rival.equals(p.get("rival")))
					&& (!p.containsKey("sede") || p.get("sede").equals(enCasa ? "casa" : "fuera"));
		}).toList();
		if (candidatos.isEmpty()) {
			return Optional.empty();
		}
		PartidoJugado elegido = candidatos.get(candidatos.size() - 1);
		FichaPartido partido = consultas.partido(elegido.local().equipo().id(), elegido.visitante().equipo().id());
		LadoPartido local = partido.local().cifras();
		LadoPartido visitante = partido.visitante().cifras();
		Equipo uno = local.equipo();
		Equipo otro = visitante.equipo();
		String clave = "ficha." + uno.id() + "-" + otro.id() + ".";
		String fecha = dia(partido.inicio());
		Hoja hoja = new Hoja();
		hoja.equipos.add(uno.id());
		hoja.equipos.add(otro.id());
		hoja.lineas.add("Partido: " + uno.nombre() + " (en casa) contra " + otro.nombre() + " (fuera). "
				+ como(elegido, id) + " " + del(nombres.equipo(id)));
		hoja.fila(null, "Marcador", "marcador", clave + "marcador", marcador(local.goles(), visitante.goles()));
		hoja.fila(null, "Fecha", "fecha", clave + "fecha", fecha);
		String detalle = p.get("detalle");
		List<Origen> origenes = new ArrayList<>(List.of(origen(partido.datos())));
		switch (detalle) {
			case "goles", "alineaciones" -> {
				// El modelo no ve a los jugadores: la frase es nuestra.
				String resultado = mayuscula(el(uno)) + " y " + el(otro) + " quedaron "
						+ marcador(local.goles(), visitante.goles()) + " el " + fecha + ". ";
				hoja.frase = resultado + (detalle.equals("goles") ? goles(hoja, partido) : alineaciones(hoja, partido));
			}
			default -> {
				if (local.golesDescanso() != null && visitante.golesDescanso() != null) {
					hoja.fila(null, "Al descanso", "marcador al descanso", clave + "descanso",
							marcador(local.golesDescanso(), visitante.golesDescanso()));
				}
				else {
					hoja.fila(null, "Al descanso", "marcador al descanso", clave + "descanso", null);
				}
				lado(hoja, clave + "local.", local);
				lado(hoja, clave + "visitante.", visitante);
			}
		}
		for (String k : hoja.huecos.keySet()) {
			hoja.delPartido(k, uno.id(), otro.id(), local.goles(), visitante.goles());
			// Las cifras de un lado son solo suyas.
			if (k.startsWith(clave + "local.")) {
				hoja.hechos.duenos().put(k, List.of(uno.id()));
			}
			if (k.startsWith(clave + "visitante.")) {
				hoja.hechos.duenos().put(k, List.of(otro.id()));
			}
		}
		if (!detalle.equals("resumen")) {
			Instant consultado = partido.detalle().consultado();
			origenes.add(new Origen(partido.detalle().fuente(), null, consultado, false, null));
		}
		String pagina = juega(uno, otro, "oviedo") ? "/oviedo"
				: juega(uno, otro, "real-madrid") ? "/real-madrid" : "/liga/" + partido.liga();
		Enlace enlace = new Enlace("Ficha del partido", pagina + "/partido/" + uno.id() + "/" + otro.id());
		Consulta consulta = new Consulta(llamada.herramienta(), p, uno.nombre() + " - " + otro.nombre() + " · " + fecha,
				partido.temporada(), !detalle.equals("resumen"), hoja.datos, origenes, enlace);
		return Optional.of(new Resultado(consulta, hoja.lineas, hoja.huecos, hoja.equipos, hoja.frase, hoja.hechos));
	}

	/** Devuelve lo que decimos de ellos. */
	private static String goles(Hoja hoja, FichaPartido partido) {
		var cronologia = partido.detalle().cronologia();
		if (!DetallePartido.DISPONIBLE.equals(cronologia.estado())) {
			String aviso = SIN_CRONOLOGIA.get(cronologia.estado());
			hoja.dato("Goles", aviso);
			return aviso;
		}
		int antes = hoja.datos.size();
		Map<String, Map<String, Integer>> marcaron = new LinkedHashMap<>(); // equipo → jugador → goles
		for (var evento : cronologia.eventos()) {
			String tipo = switch (evento.tipo()) {
				case "gol" -> "";
				case "penalti" -> " (de penalti)";
				case "propia" -> " (en propia puerta)";
				default -> null;
			};
			if (tipo != null) {
				Equipo equipo = (evento.lado().equals("local") ? partido.local() : partido.visitante()).cifras().equipo();
				hoja.dato("Minuto " + evento.minuto() + " · " + equipo.nombre(), evento.jugador().nombre() + tipo);
				marcaron.computeIfAbsent(el(equipo), e -> new LinkedHashMap<>())
					.merge(evento.jugador().nombre() + tipo, 1, Integer::sum);
			}
		}
		if (hoja.datos.size() == antes) {
			hoja.dato("Goles", "No hubo goles");
			return "No hubo goles.";
		}
		return "Goles: " + String.join("; ", marcaron.entrySet()
			.stream()
			.map(e -> "para " + e.getKey() + ", " + enumerados(e.getValue()
				.entrySet()
				.stream()
				.map(j -> j.getKey() + switch (j.getValue()) {
					case 1 -> "";
					case 2 -> " (dos goles)";
					case 3 -> " (tres goles)";
					default -> " (varios goles)";
				})
				.toList()))
			.toList()) + ".";
	}

	private static String enumerados(List<String> cosas) {
		int ultima = cosas.size() - 1;
		return ultima == 0 ? cosas.get(0) : String.join(", ", cosas.subList(0, ultima)) + " y " + cosas.get(ultima);
	}

	private static String alineaciones(Hoja hoja, FichaPartido partido) {
		var alineaciones = partido.detalle().alineaciones();
		if (!DetallePartido.DISPONIBLE.equals(alineaciones.estado())) {
			hoja.dato("Alineaciones", SIN_ALINEACIONES.get(alineaciones.estado()));
			return SIN_ALINEACIONES.get(alineaciones.estado());
		}
		alineacion(hoja, partido.local().cifras().equipo(), alineaciones.local());
		alineacion(hoja, partido.visitante().cifras().equipo(), alineaciones.visitante());
		return "Las alineaciones se enseñan debajo.";
	}

	private static void alineacion(Hoja hoja, Equipo equipo, Alineacion alineacion) {
		String once = nombres(alineacion.titulares().stream().flatMap(List::stream).toList());
		hoja.dato("Once · " + equipo.nombre()
				+ (alineacion.sistema() == null ? "" : " (" + alineacion.sistema() + ")"), once);
		hoja.dato("Banquillo · " + equipo.nombre(), nombres(alineacion.banquillo()));
	}

	private static String nombres(List<Jugador> jugadores) {
		return jugadores.isEmpty() ? null : String.join(", ", jugadores.stream().map(Jugador::nombre).toList());
	}

	private static void lado(Hoja hoja, String clave, LadoPartido lado) {
		String nombre = lado.equipo().nombre();
		String del = " " + del(lado.equipo());
		hoja.fila(null, "Goles esperados · " + nombre, "goles esperados" + del, clave + "xg",
				decimal(lado.xg(), "goles esperados"));
		hoja.fila(null, "Tiros · " + nombre, "tiros" + del, clave + "tiros", cuenta(lado.tiros(), "tiro", "tiros"));
		hoja.fila(null, "Tiros a puerta · " + nombre, "tiros a puerta" + del, clave + "tiros_puerta",
				cuenta(lado.tirosPuerta(), "tiro a puerta", "tiros a puerta"));
		hoja.fila(null, "Córners · " + nombre, "córners" + del, clave + "corners", cuenta(lado.corners(), "córner", "córners"));
		hoja.fila(null, "Faltas · " + nombre, "faltas" + del, clave + "faltas", cuenta(lado.faltas(), "falta", "faltas"));
		hoja.fila(null, "Amarillas · " + nombre, "tarjetas amarillas" + del, clave + "amarillas",
				cuenta(lado.amarillas(), "amarilla", "amarillas"));
		hoja.fila(null, "Rojas · " + nombre, "tarjetas rojas" + del, clave + "rojas", cuenta(lado.rojas(), "roja", "rojas"));
	}

	private Resultado resultado(Llamada llamada, Nombres nombres, Hoja hoja, boolean abierta, List<Origen> origenes,
			Enlace enlace) {
		Consulta consulta = new Consulta(llamada.herramienta(), llamada.parametros(), titulo(llamada, nombres),
				temporada, abierta, hoja.datos, origenes, enlace);
		return new Resultado(consulta, hoja.lineas, hoja.huecos, hoja.equipos, hoja.frase, hoja.hechos);
	}

	private static boolean juega(Equipo local, Equipo visitante, String id) {
		return local.id().equals(id) || visitante.id().equals(id);
	}

	private static Origen origen(Datos d) {
		return new Origen(d.fuente(), d.datosHasta(), d.ultimaComprobacion(), d.antiguo(), d.aviso());
	}

	private static Enlace enlaceLiga(String liga) {
		return new Enlace("Clasificación de " + liga(liga), "/liga/" + liga);
	}

	private static Enlace enlaceEquipo(Equipo equipo, String liga) {
		return equipo.id().equals("oviedo") || equipo.id().equals("real-madrid")
				? new Enlace("Página del " + equipo.nombre(), "/" + equipo.id())
				: enlaceLiga(liga);
	}

	private static String liga(String id) {
		return id.equals("primera") ? "Primera" : "Segunda";
	}

	private static String como(PartidoJugado partido, String equipoId) {
		int diferencia = partido.local().goles() - partido.visitante().goles();
		if (diferencia == 0) {
			return "Empate";
		}
		return (diferencia > 0) == partido.local().equipo().id().equals(equipoId) ? "Victoria" : "Derrota";
	}

	private static String cuenta(Integer n, String uno, String varios) {
		return n == null ? null : n + " " + (n == 1 ? uno : varios);
	}

	private static String goles(int n) {
		return cuenta(n, "gol", "goles");
	}

	private static String puntos(int n) {
		return cuenta(n, "punto", "puntos");
	}

	private static String partidos(int n) {
		return cuenta(n, "partido", "partidos");
	}

	private static String puesto(Integer n) {
		return n == null ? null : n + ".º";
	}

	/** Coma y dos cifras. */
	private static String decimal(BigDecimal n, String unidad) {
		return n == null ? null : n.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',') + " " + unidad;
	}

	private static String marcador(int local, int visitante) {
		return local + "-" + visitante;
	}

	private static String dia(LocalDate dia) {
		return DIA.format(dia);
	}

	private static String dia(Instant momento) {
		return DIA.format(momento.atZone(MADRID));
	}

}
