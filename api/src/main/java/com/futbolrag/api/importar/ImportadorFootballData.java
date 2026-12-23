package com.futbolrag.api.importar;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Cifras;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Resultado;
import com.futbolrag.api.Liga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Descarga el CSV de una liga, lo revisa entero y lo guarda en una sola transacción. */
@Component
class ImportadorFootballData {

	private static final Logger log = LoggerFactory.getLogger(ImportadorFootballData.class);

	private final Ajustes ajustes;

	private final Descarga descarga;

	private final JdbcClient jdbc;

	private final TransactionTemplate transaccion;

	private final Importaciones importaciones;

	private final Plantilla plantilla;

	private final Clock reloj;

	ImportadorFootballData(Ajustes ajustes, Descarga descarga, JdbcClient jdbc, TransactionTemplate transaccion,
			Importaciones importaciones, Plantilla plantilla, Clock reloj) {
		this.ajustes = ajustes;
		this.descarga = descarga;
		this.jdbc = jdbc;
		this.transaccion = transaccion;
		this.importaciones = importaciones;
		this.plantilla = plantilla;
		this.reloj = reloj;
	}

	void importar(Liga liga) throws InterruptedException {
		Instant empezada = reloj.instant();
		int leidos = 0;
		try {
			plantilla.comprobar();
			String url = "%s/mmz4281/%s/%s.csv".formatted(ajustes.footballDataUrl(), ajustes.temporadaFootballData(),
					liga.codigoFootballData());
			List<CsvFootballData.Fila> filas = CsvFootballData.leer(descarga.texto(url), liga.codigoFootballData(),
					equipos(liga), ajustes.inicioTemporada(), reloj.instant());
			leidos = filas.size();
			guardar(liga, filas, empezada);
		}
		catch (FicheroRechazado ex) {
			log.warn("football-data ({}): fichero rechazado. {}", liga.id(), ex.getMessage());
			registrarFallo(liga, empezada, Resultado.RECHAZADA, ex.getMessage(), leidos);
		}
		catch (IOException | RuntimeException ex) {
			log.error("football-data ({}): la importación ha fallado", liga.id(), ex);
			registrarFallo(liga, empezada, Resultado.ERROR, ex.toString(), leidos);
		}
	}

	private void registrarFallo(Liga liga, Instant empezada, Resultado resultado, String motivo, int leidos) {
		importaciones.registrar(Importaciones.FOOTBALL_DATA, ajustes.temporada(), liga.id(), empezada, reloj.instant(),
				resultado, motivo, leidos, 0, 0);
	}

	private Map<String, String> equipos(Liga liga) {
		return jdbc.sql("""
				SELECT e.nombre_fd, e.id FROM equipo e JOIN equipo_temporada t ON t.equipo_id = e.id
				WHERE t.temporada = :temporada AND t.liga = :liga
				""")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query((rs, n) -> Map.entry(rs.getString("nombre_fd"), rs.getString("id")))
			.list()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** Todo o nada: compara con lo guardado y escribe solo los partidos nuevos o que cambian. */
	private void guardar(Liga liga, List<CsvFootballData.Fila> filas, Instant empezada) {
		transaccion.executeWithoutResult(estado -> {
			Map<String, CsvFootballData.Fila> guardados = guardados(liga);
			comprobarQueNoFaltan(guardados, filas);
			int nuevos = 0;
			int actualizados = 0;
			for (CsvFootballData.Fila fila : filas) {
				CsvFootballData.Fila anterior = guardados.get(clave(fila));
				if (anterior == null) {
					insertar(liga, fila);
					nuevos++;
					continue;
				}
				CsvFootballData.Fila completa = new CsvFootballData.Fila(fila.localId(), fila.visitanteId(),
						fila.inicio(), sinHuecos(fila.local(), anterior.local()),
						sinHuecos(fila.visitante(), anterior.visitante()));
				if (!completa.equals(anterior)) {
					actualizar(completa);
					actualizados++;
				}
			}
			importaciones.registrar(Importaciones.FOOTBALL_DATA, ajustes.temporada(), liga.id(), empezada,
					reloj.instant(), Resultado.OK, null, filas.size(), nuevos, actualizados);
			log.info("football-data ({}): {} partidos leídos, {} nuevos, {} actualizados", liga.id(), filas.size(),
					nuevos, actualizados);
		});
	}

	/** Los partidos de la liga que ya están en la base de datos, con o sin resultado, por fecha. */
	private Map<String, CsvFootballData.Fila> guardados(Liga liga) {
		return jdbc.sql("SELECT * FROM partido WHERE temporada = :temporada AND liga = :liga ORDER BY inicio")
			.param("temporada", ajustes.temporada())
			.param("liga", liga.id())
			.query((rs, n) -> new CsvFootballData.Fila(rs.getString("local_id"), rs.getString("visitante_id"),
					rs.getObject("inicio", OffsetDateTime.class).toInstant(), Cifras.de(rs, "local"),
					Cifras.de(rs, "visitante")))
			.list()
			.stream()
			.collect(Collectors.toMap(ImportadorFootballData::clave, Function.identity(), (a, b) -> a,
					LinkedHashMap::new));
	}

	private static String clave(CsvFootballData.Fila fila) {
		return fila.localId() + " - " + fila.visitanteId();
	}

	private static void comprobarQueNoFaltan(Map<String, CsvFootballData.Fila> guardados,
			List<CsvFootballData.Fila> filas) {
		Set<String> recibidos = filas.stream().map(ImportadorFootballData::clave).collect(Collectors.toSet());
		List<String> faltan = guardados.values()
			.stream()
			.filter(partido -> partido.local().goles() != null)
			.map(ImportadorFootballData::clave)
			.filter(partido -> !recibidos.contains(partido))
			.toList();
		if (!faltan.isEmpty()) {
			throw new FicheroRechazado("Faltan " + faltan.size() + " partidos que ya tenían resultado, como "
					+ faltan.getFirst());
		}
	}

	/** Lo recibido manda, pero una cifra que ahora llega vacía no borra la que ya se tenía. */
	private static Cifras sinHuecos(Cifras nueva, Cifras anterior) {
		return new Cifras(oAnterior(nueva.goles(), anterior.goles()),
				oAnterior(nueva.golesDescanso(), anterior.golesDescanso()), oAnterior(nueva.xg(), anterior.xg()),
				oAnterior(nueva.tiros(), anterior.tiros()), oAnterior(nueva.tirosPuerta(), anterior.tirosPuerta()),
				oAnterior(nueva.faltas(), anterior.faltas()), oAnterior(nueva.corners(), anterior.corners()),
				oAnterior(nueva.amarillas(), anterior.amarillas()), oAnterior(nueva.rojas(), anterior.rojas()));
	}

	private static <T> T oAnterior(T nuevo, T anterior) {
		return nuevo != null ? nuevo : anterior;
	}

	private void insertar(Liga liga, CsvFootballData.Fila fila) {
		escribir("""
				INSERT INTO partido (temporada, liga, local_id, visitante_id, inicio,
				    goles_local, goles_descanso_local, xg_local, tiros_local, tiros_puerta_local,
				    faltas_local, corners_local, amarillas_local, rojas_local,
				    goles_visitante, goles_descanso_visitante, xg_visitante, tiros_visitante,
				    tiros_puerta_visitante, faltas_visitante, corners_visitante, amarillas_visitante,
				    rojas_visitante)
				VALUES (:temporada, :liga, :local, :visitante, :inicio,
				    :goles_local, :goles_descanso_local, :xg_local, :tiros_local, :tiros_puerta_local,
				    :faltas_local, :corners_local, :amarillas_local, :rojas_local,
				    :goles_visitante, :goles_descanso_visitante, :xg_visitante, :tiros_visitante,
				    :tiros_puerta_visitante, :faltas_visitante, :corners_visitante, :amarillas_visitante,
				    :rojas_visitante)
				""", fila).param("liga", liga.id()).update();
	}

	private void actualizar(CsvFootballData.Fila fila) {
		escribir("""
				UPDATE partido SET inicio = :inicio,
				    goles_local = :goles_local, goles_descanso_local = :goles_descanso_local,
				    xg_local = :xg_local, tiros_local = :tiros_local, tiros_puerta_local = :tiros_puerta_local,
				    faltas_local = :faltas_local, corners_local = :corners_local,
				    amarillas_local = :amarillas_local, rojas_local = :rojas_local,
				    goles_visitante = :goles_visitante, goles_descanso_visitante = :goles_descanso_visitante,
				    xg_visitante = :xg_visitante, tiros_visitante = :tiros_visitante,
				    tiros_puerta_visitante = :tiros_puerta_visitante, faltas_visitante = :faltas_visitante,
				    corners_visitante = :corners_visitante, amarillas_visitante = :amarillas_visitante,
				    rojas_visitante = :rojas_visitante
				WHERE temporada = :temporada AND local_id = :local AND visitante_id = :visitante
				""", fila).update();
	}

	private JdbcClient.StatementSpec escribir(String sql, CsvFootballData.Fila fila) {
		var consulta = jdbc.sql(sql)
			.param("temporada", ajustes.temporada())
			.param("local", fila.localId())
			.param("visitante", fila.visitanteId())
			.param("inicio", fila.inicio().atOffset(ZoneOffset.UTC));
		return conCifras(conCifras(consulta, "local", fila.local()), "visitante", fila.visitante());
	}

	private static JdbcClient.StatementSpec conCifras(JdbcClient.StatementSpec consulta, String lado, Cifras cifras) {
		return consulta.param("goles_" + lado, cifras.goles())
			.param("goles_descanso_" + lado, cifras.golesDescanso())
			.param("xg_" + lado, cifras.xg())
			.param("tiros_" + lado, cifras.tiros())
			.param("tiros_puerta_" + lado, cifras.tirosPuerta())
			.param("faltas_" + lado, cifras.faltas())
			.param("corners_" + lado, cifras.corners())
			.param("amarillas_" + lado, cifras.amarillas())
			.param("rojas_" + lado, cifras.rojas());
	}

}
