package com.futbolrag.api.futbol;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Cifras;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Intento;
import com.futbolrag.api.Liga;
import com.futbolrag.api.futbol.Respuestas.Calendario;
import com.futbolrag.api.futbol.Respuestas.Datos;
import com.futbolrag.api.futbol.Respuestas.Equipo;
import com.futbolrag.api.futbol.Respuestas.Evolucion;
import com.futbolrag.api.futbol.Respuestas.FichaEquipo;
import com.futbolrag.api.futbol.Respuestas.FilaClasificacion;
import com.futbolrag.api.futbol.Respuestas.LadoPartido;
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

	public TablaLiga clasificacion(String idLiga) {
		Liga liga = Liga.de(idLiga).orElseThrow(() -> new NoEncontrado("No existe la liga «" + idLiga + "»"));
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
		String estadio = jdbc.sql("SELECT estadio FROM equipo WHERE id = :id")
			.param("id", id)
			.query((rs, n) -> Optional.ofNullable(rs.getString("estadio")))
			.single()
			.orElse(null);
		List<PartidoJugado> ultimos = propios.stream()
			.sorted(Comparator.comparing(Partido::inicio).reversed())
			.limit(5)
			.map(p -> new PartidoJugado(resultado(p, id), p.inicio(), lado(equipos.get(p.localId()), p.local()),
					lado(equipos.get(p.visitanteId()), p.visitante())))
			.toList();

		return new FichaEquipo(equipos.get(id), estadio, liga.id(), ajustes.temporada(), posicion,
				datos(liga, partidos), resumen(propios, id),
				resumen(propios.stream().filter(p -> p.localId().equals(id)).toList(), id),
				resumen(propios.stream().filter(p -> p.visitanteId().equals(id)).toList(), id), ultimos,
				calendario(partidos.stream().filter(p -> !p.jugado() && p.juega(id)).toList(), equipos));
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
