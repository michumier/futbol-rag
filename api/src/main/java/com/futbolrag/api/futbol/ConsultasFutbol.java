package com.futbolrag.api.futbol;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Cifras;
import com.futbolrag.api.DetallePartido;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Intento;
import com.futbolrag.api.Liga;
import com.futbolrag.api.futbol.Respuestas.Calendario;
import com.futbolrag.api.futbol.Respuestas.Datos;
import com.futbolrag.api.futbol.Respuestas.Detalle;
import com.futbolrag.api.futbol.Respuestas.Equipo;
import com.futbolrag.api.futbol.Respuestas.Evolucion;
import com.futbolrag.api.futbol.Respuestas.FichaEquipo;
import com.futbolrag.api.futbol.Respuestas.FichaPartido;
import com.futbolrag.api.futbol.Respuestas.FilaClasificacion;
import com.futbolrag.api.futbol.Respuestas.Goleador;
import com.futbolrag.api.futbol.Respuestas.Goleadores;
import com.futbolrag.api.futbol.Respuestas.LadoFicha;
import com.futbolrag.api.futbol.Respuestas.LadoPartido;
import com.futbolrag.api.futbol.Respuestas.ListaPartidos;
import com.futbolrag.api.futbol.Respuestas.Media;
import com.futbolrag.api.futbol.Respuestas.PartidoJugado;
import com.futbolrag.api.futbol.Respuestas.ProximoPartido;
import com.futbolrag.api.futbol.Respuestas.PuntoEvolucion;
import com.futbolrag.api.futbol.Respuestas.Resumen;
import com.futbolrag.api.futbol.Respuestas.TablaLiga;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** La única puerta a las cifras: la usa la API y la usará el chat. Todo se calcula al pedirlo. */
@Service
public class ConsultasFutbol {

	private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

	private static final Duration CADUCIDAD = Duration.ofHours(36);

	/** {@code local} y {@code visitante} sin goles = partido sin resultado. */
	private record Partido(String localId, String visitanteId, Instant inicio, Cifras local, Cifras visitante) {

		boolean jugado() {
			return local.goles() != null;
		}

		boolean juega(String equipoId) {
			return localId.equals(equipoId) || visitanteId.equals(equipoId);
		}

		LocalDate dia() {
			return LocalDate.ofInstant(inicio, MADRID);
		}

		Clasificacion.Marcador marcador() {
			return new Clasificacion.Marcador(localId, visitanteId, local.goles(), visitante.goles());
		}

	}

	private final Ajustes ajustes;

	private final JdbcClient jdbc;

	private final Importaciones importaciones;

	private final Clock reloj;

	ConsultasFutbol(Ajustes ajustes, JdbcClient jdbc, Importaciones importaciones, Clock reloj) {
		this.ajustes = ajustes;
		this.jdbc = jdbc;
		this.importaciones = importaciones;
		this.reloj = reloj;
	}

	/** Los de las dos ligas. */
	public List<Equipo> equipos() {
		return Arrays.stream(Liga.values()).flatMap(liga -> equipos(liga).values().stream()).toList();
	}

	public TablaLiga clasificacion(String idLiga) {
		Liga liga = liga(idLiga);
		Map<String, Equipo> equipos = equipos(liga);
		List<Partido> partidos = partidos(liga);
		List<FilaClasificacion> filas = tabla(equipos, jugados(partidos)).stream()
			.map(f -> new FilaClasificacion(f.posicion(), equipos.get(f.equipoId()), f.jugados(), f.puntos(),
					f.golesFavor(), f.golesContra(), f.diferencia(), f.desempatePendiente()))
			.toList();
		return new TablaLiga(liga.id(), ajustes.temporada(), datos(liga, partidos), filas);
	}

	public FichaEquipo equipo(String id) {
		Liga liga = ligaDe(id);
		Map<String, Equipo> equipos = equipos(liga);
		List<Partido> partidos = partidos(liga);
		List<Partido> jugados = jugados(partidos);
		List<Partido> propios = jugados.stream().filter(p -> p.juega(id)).toList();

		Integer posicion = jugados.isEmpty() ? null : fila(tabla(equipos, jugados), id).posicion();

		return new FichaEquipo(equipos.get(id), estadio(id), liga.id(), ajustes.temporada(), posicion,
				datos(liga, partidos), resumen(propios, id),
				resumen(propios.stream().filter(p -> p.localId().equals(id)).toList(), id),
				resumen(propios.stream().filter(p -> p.visitanteId().equals(id)).toList(), id), media(propios, id),
				calendario(partidos.stream().filter(p -> !p.jugado() && p.juega(id)).toList(), equipos));
	}

	public ListaPartidos partidosDeEquipo(String id) {
		Liga liga = ligaDe(id);
		return lista(liga, p -> p.juega(id));
	}

	public ListaPartidos partidosDeLiga(String idLiga) {
		return lista(liga(idLiga), p -> true);
	}

	/** La ficha de un partido jugado, sin tomar partido por ninguno de los dos. */
	public FichaPartido partido(String local, String visitante) {
		Liga liga = ligaDe(local);
		Map<String, Equipo> equipos = equipos(liga);
		List<Partido> partidos = partidos(liga);
		List<Partido> jugados = jugados(partidos);
		Partido partido = jugados.stream()
			.filter(p -> p.localId().equals(local) && p.visitanteId().equals(visitante))
			.findFirst()
			.orElseThrow(() -> new NoEncontrado("No hay partido jugado de «" + local + "» contra «" + visitante + "»"));

		List<Partido> hastaAyer = jugados.stream().filter(p -> p.dia().isBefore(partido.dia())).toList();
		var antes = tabla(equipos, hastaAyer);
		var despues = tabla(equipos, jugados.stream().filter(p -> !p.dia().isAfter(partido.dia())).toList());
		Function<String, LadoFicha> ladoFicha = id -> new LadoFicha(
				lado(equipos.get(id), id.equals(local) ? partido.local() : partido.visitante()),
				hastaAyer.stream().anyMatch(p -> p.juega(id)) ? fila(antes, id).posicion() : null,
				fila(despues, id).posicion(), media(jugados.stream().filter(p -> p.juega(id)).toList(), id));

		Guardado guardado = guardado(local, visitante);
		DetallePartido detalle = DetallePartido.de(guardado.eventos(), guardado.alineacion(), highlightlyId(local),
				highlightlyId(visitante), partido.local(), partido.visitante(), guardado.intentos());

		return new FichaPartido(liga.id(), ajustes.temporada(), guardado.jornada(), partido.inicio(), estadio(local),
				datos(liga, partidos), ladoFicha.apply(local), ladoFicha.apply(visitante),
				new Detalle("Highlightly", guardado.ultimoIntento(), detalle.cronologia(), detalle.alineaciones()));
	}

	public Evolucion evolucion(String id) {
		Liga liga = ligaDe(id);
		Map<String, Equipo> equipos = equipos(liga);
		List<Partido> partidos = partidos(liga);
		List<Partido> jugados = jugados(partidos);

		List<PuntoEvolucion> puntos = new ArrayList<>();
		Optional<LocalDate> debut = jugados.stream().filter(p -> p.juega(id)).map(Partido::dia).findFirst();
		if (debut.isPresent()) {
			List<LocalDate> dias = jugados.stream()
				.map(Partido::dia)
				.filter(dia -> !dia.isBefore(debut.get()))
				.distinct()
				.toList();
			for (LocalDate dia : dias) {
				var fila = fila(tabla(equipos, jugados.stream().filter(p -> !p.dia().isAfter(dia)).toList()), id);
				puntos.add(new PuntoEvolucion(dia, fila.posicion(), fila.jugados(), fila.puntos()));
			}
		}
		return new Evolucion(equipos.get(id), liga.id(), ajustes.temporada(), datos(liga, partidos), puntos);
	}

	/** Lo que se va sumando de un jugador. Su nombre cambia de un partido a otro («P. Saenz», «Pablo Sáenz»). */
	private static final class Cuenta {

		String nombre;

		int goles;

		int penaltis;

		void sumar(String otroNombre, boolean penalti) {
			// Mejor sin iniciales y, si no, el más largo.
			if (nombre == null || Comparator.comparing((String n) -> !n.contains("."))
				.thenComparing(String::length)
				.compare(otroNombre, nombre) > 0) {
				nombre = otroNombre;
			}
			goles++;
			penaltis += penalti ? 1 : 0;
		}

	}

	/** Quién ha marcado los goles de un equipo. Solo suma partidos cuyos goles cuadran con el marcador. */
	public Goleadores goleadores(String id) {
		Liga liga = ligaDe(id);
		List<Partido> partidos = partidos(liga);
		List<Partido> propios = jugados(partidos).stream().filter(p -> p.juega(id)).toList();
		Map<String, Cuenta> cuentas = new LinkedHashMap<>();
		int completos = 0;
		int propiaPuerta = 0;
		int sinIdentificar = 0;
		Instant consultado = null;
		for (Partido partido : propios) {
			boolean enCasa = partido.localId().equals(id);
			// Sin goles suyos no hay nada que saber.
			if ((enCasa ? partido.local() : partido.visitante()).goles() == 0) {
				completos++;
				continue;
			}
			Guardado guardado = guardado(partido.localId(), partido.visitanteId());
			var cronologia = DetallePartido
				.de(guardado.eventos(), guardado.alineacion(), highlightlyId(partido.localId()),
						highlightlyId(partido.visitanteId()), partido.local(), partido.visitante(), guardado.intentos())
				.cronologia();
			if (!DetallePartido.DISPONIBLE.equals(cronologia.estado())) {
				continue;
			}
			completos++;
			Instant ultimo = guardado.ultimoIntento();
			consultado = consultado == null || (ultimo != null && ultimo.isAfter(consultado)) ? ultimo : consultado;
			for (var evento : cronologia.eventos()) {
				if (!evento.lado().equals(enCasa ? "local" : "visitante")) {
					continue;
				}
				boolean penalti = evento.tipo().equals("penalti");
				if (evento.tipo().equals("propia")) {
					propiaPuerta++;
				}
				else if (penalti || evento.tipo().equals("gol")) {
					var jugador = evento.jugador();
					if (jugador.id() == null && jugador.nombre().equals("Sin identificar")) {
						sinIdentificar++;
					}
					else {
						cuentas.computeIfAbsent(jugador.id() == null ? jugador.nombre() : "#" + jugador.id(),
								k -> new Cuenta()).sumar(jugador.nombre(), penalti);
					}
				}
			}
		}
		List<Goleador> jugadores = cuentas.values()
			.stream()
			.map(c -> new Goleador(c.nombre, c.goles, c.penaltis))
			.sorted(Comparator.comparingInt(Goleador::goles).reversed().thenComparing(Goleador::nombre))
			.toList();
		return new Goleadores(equipos(liga).get(id), liga.id(), ajustes.temporada(), datos(liga, partidos),
				propios.size(), completos, consultado, propiaPuerta, sinIdentificar, jugadores);
	}

	private static Liga liga(String id) {
		return Liga.de(id).orElseThrow(() -> new NoEncontrado("No existe la liga «" + id + "»"));
	}

	private ListaPartidos lista(Liga liga, Predicate<Partido> cuales) {
		Map<String, Equipo> equipos = equipos(liga);
		List<Partido> partidos = partidos(liga);
		Map<String, Integer> jornadas = jdbc.sql("""
				SELECT local_id, visitante_id, jornada FROM partido_highlightly
				WHERE temporada = :temporada AND liga = :liga
				""")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query((rs, n) -> Map.entry(rs.getString("local_id") + "|" + rs.getString("visitante_id"),
					rs.getInt("jornada")))
			.list()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
		List<PartidoJugado> jugados = jugados(partidos).stream()
			.filter(cuales)
			.map(p -> new PartidoJugado(jornadas.get(p.localId() + "|" + p.visitanteId()), p.inicio(),
					lado(equipos.get(p.localId()), p.local()), lado(equipos.get(p.visitanteId()), p.visitante())))
			.toList();
		return new ListaPartidos(liga.id(), ajustes.temporada(), datos(liga, partidos), jugados);
	}

	/** Lo guardado de Highlightly de un partido; todo vacío si aún no se sabe nada de él. */
	private record Guardado(Integer jornada, String eventos, String alineacion, int intentos, Instant ultimoIntento) {
	}

	private Guardado guardado(String local, String visitante) {
		return jdbc.sql("""
				SELECT jornada, eventos::text AS eventos, alineacion::text AS alineacion, intentos, ultimo_intento
				FROM partido_highlightly
				WHERE temporada = :temporada AND local_id = :local AND visitante_id = :visitante
				""")
			.param("temporada", ajustes.temporada())
			.param("local", local)
			.param("visitante", visitante)
			.query((rs, n) -> {
				OffsetDateTime ultimo = rs.getObject("ultimo_intento", OffsetDateTime.class);
				return new Guardado(rs.getInt("jornada"), rs.getString("eventos"), rs.getString("alineacion"),
						rs.getInt("intentos"), ultimo == null ? null : ultimo.toInstant());
			})
			.optional()
			.orElse(new Guardado(null, null, null, 0, null));
	}

	private long highlightlyId(String equipoId) {
		return jdbc.sql("SELECT highlightly_id FROM equipo WHERE id = :id")
			.param("id", equipoId)
			.query(Long.class)
			.single();
	}

	private String estadio(String equipoId) {
		return jdbc.sql("SELECT estadio FROM equipo WHERE id = :id")
			.param("id", equipoId)
			.query((rs, n) -> Optional.ofNullable(rs.getString("estadio")))
			.single()
			.orElse(null);
	}

	private static Media media(List<Partido> partidos, String equipoId) {
		List<Cifras> propias = partidos.stream()
			.map(p -> p.localId().equals(equipoId) ? p.local() : p.visitante())
			.toList();
		return new Media(media(propias, Cifras::xg), media(propias, Cifras::tiros), media(propias, Cifras::tirosPuerta),
				media(propias, Cifras::corners));
	}

	/** Con hasta 4 decimales; null si no lo tiene ningún partido. */
	private static BigDecimal media(List<Cifras> partidos, Function<Cifras, Number> dato) {
		List<BigDecimal> valores = partidos.stream()
			.map(dato)
			.filter(Objects::nonNull)
			.map(valor -> new BigDecimal(valor.toString()))
			.toList();
		if (valores.isEmpty()) {
			return null;
		}
		BigDecimal media = valores.stream()
			.reduce(BigDecimal.ZERO, BigDecimal::add)
			.divide(BigDecimal.valueOf(valores.size()), 4, RoundingMode.HALF_UP)
			.stripTrailingZeros();
		// Sin esto, un 10 saldría como 1E+1.
		return media.scale() < 0 ? media.setScale(0) : media;
	}

	private Liga ligaDe(String equipoId) {
		return jdbc.sql("SELECT liga FROM equipo_temporada WHERE temporada = :temporada AND equipo_id = :id")
			.param("temporada", ajustes.temporada())
			.param("id", equipoId)
			.query(String.class)
			.optional()
			.flatMap(Liga::de)
			.orElseThrow(() -> new NoEncontrado("No existe el equipo «" + equipoId + "»"));
	}

	private Map<String, Equipo> equipos(Liga liga) {
		return jdbc.sql("""
				SELECT e.id, e.nombre, e.escudo_url FROM equipo e JOIN equipo_temporada t ON t.equipo_id = e.id
				WHERE t.temporada = :temporada AND t.liga = :liga
				""")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query((rs, n) -> new Equipo(rs.getString("id"), rs.getString("nombre"), rs.getString("escudo_url")))
			.list()
			.stream()
			.collect(Collectors.toMap(Equipo::id, Function.identity()));
	}

	/** Todos los de la liga, con y sin resultado, por fecha. */
	private List<Partido> partidos(Liga liga) {
		return jdbc.sql("SELECT * FROM partido WHERE temporada = :temporada AND liga = :liga ORDER BY inicio, id")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query((rs, n) -> new Partido(rs.getString("local_id"), rs.getString("visitante_id"),
					rs.getObject("inicio", OffsetDateTime.class).toInstant(), Cifras.de(rs, "local"),
					Cifras.de(rs, "visitante")))
			.list();
	}

	private static List<Partido> jugados(List<Partido> partidos) {
		return partidos.stream().filter(Partido::jugado).toList();
	}

	private static List<Clasificacion.Fila> tabla(Map<String, Equipo> equipos, List<Partido> jugados) {
		return Clasificacion.calcular(
				equipos.values().stream().map(e -> new Clasificacion.Participante(e.id(), e.nombre())).toList(),
				jugados.stream().map(Partido::marcador).toList());
	}

	private static Clasificacion.Fila fila(List<Clasificacion.Fila> tabla, String equipoId) {
		return tabla.stream().filter(f -> f.equipoId().equals(equipoId)).findFirst().orElseThrow();
	}

	private static String resultado(Partido partido, String equipoId) {
		int diferencia = partido.local().goles() - partido.visitante().goles();
		if (diferencia == 0) {
			return "E";
		}
		return (diferencia > 0) == partido.localId().equals(equipoId) ? "V" : "D";
	}

	private static Resumen resumen(List<Partido> partidos, String equipoId) {
		int ganados = 0;
		int empatados = 0;
		int perdidos = 0;
		int favor = 0;
		int contra = 0;
		BigDecimal xgFavor = BigDecimal.ZERO;
		BigDecimal xgContra = BigDecimal.ZERO;
		for (Partido partido : partidos) {
			boolean enCasa = partido.localId().equals(equipoId);
			Cifras propias = enCasa ? partido.local() : partido.visitante();
			Cifras rivales = enCasa ? partido.visitante() : partido.local();
			switch (resultado(partido, equipoId)) {
				case "V" -> ganados++;
				case "E" -> empatados++;
				default -> perdidos++;
			}
			favor += propias.goles();
			contra += rivales.goles();
			// Si falta en algún partido, null: una suma incompleta engaña.
			xgFavor = xgFavor == null || propias.xg() == null ? null : xgFavor.add(propias.xg());
			xgContra = xgContra == null || rivales.xg() == null ? null : xgContra.add(rivales.xg());
		}
		return new Resumen(partidos.size(), ganados, empatados, perdidos, ganados * 3 + empatados, favor, contra,
				xgFavor, xgContra);
	}

	private static LadoPartido lado(Equipo equipo, Cifras c) {
		return new LadoPartido(equipo, c.goles(), c.golesDescanso(), c.xg(), c.tiros(), c.tirosPuerta(), c.faltas(),
				c.corners(), c.amarillas(), c.rojas());
	}

	private Datos datos(Liga liga, List<Partido> partidos) {
		LocalDate hasta = jugados(partidos).stream().map(Partido::dia).max(Comparator.naturalOrder()).orElse(null);
		Comprobacion c = comprobacion(Importaciones.FOOTBALL_DATA, liga.id());
		return new Datos("football-data.co.uk", hasta, c.ultima(), c.antiguo(), c.aviso());
	}

	private Calendario calendario(List<Partido> pendientes, Map<String, Equipo> equipos) {
		Instant ahora = reloj.instant();
		Function<Partido, ProximoPartido> proximo = p -> new ProximoPartido(p.inicio(), equipos.get(p.localId()),
				equipos.get(p.visitanteId()));
		Comprobacion c = comprobacion(Importaciones.THESPORTSDB, null);
		return new Calendario("TheSportsDB", c.ultima(), c.antiguo(), c.aviso(),
				pendientes.stream().filter(p -> p.inicio().isAfter(ahora)).findFirst().map(proximo).orElse(null),
				pendientes.stream().filter(p -> !p.inicio().isAfter(ahora)).map(proximo).toList());
	}

	private record Comprobacion(Instant ultima, boolean antiguo, String aviso) {
	}

	private Comprobacion comprobacion(String fuente, String liga) {
		Instant ultima = importaciones.ultimoCorrecto(fuente, ajustes.temporada(), liga)
			.map(Intento::terminada)
			.orElse(null);
		String aviso = importaciones.ultimo(fuente, ajustes.temporada(), liga)
			.map(Intento::resultado)
			.map(r -> switch (r) {
				case OK -> null;
				case RECHAZADA -> "Lo último recibido no pasó la revisión; se muestran los datos guardados.";
				case ERROR -> "No se pudo actualizar en el último intento; se muestran los datos guardados.";
			})
			.orElse(null);
		boolean antiguo = ultima == null || Duration.between(ultima, reloj.instant()).compareTo(CADUCIDAD) > 0;
		return new Comprobacion(ultima, antiguo, aviso);
	}

}
