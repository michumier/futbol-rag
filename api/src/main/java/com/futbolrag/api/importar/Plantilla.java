package com.futbolrag.api.importar;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Liga;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** No se importa nada de una temporada que no tenga todos sus equipos cargados. */
@Component
class Plantilla {

	private final Ajustes ajustes;

	private final JdbcClient jdbc;

	Plantilla(Ajustes ajustes, JdbcClient jdbc) {
		this.ajustes = ajustes;
		this.jdbc = jdbc;
	}

	void comprobar() {
		for (Liga liga : Liga.values()) {
			int cargados = jdbc.sql("SELECT count(*) FROM equipo_temporada WHERE temporada = :temporada AND liga = :liga")
				.param("temporada", ajustes.temporada())
				.param("liga", liga.id())
				.query(Integer.class)
				.single();
			if (cargados != liga.equipos()) {
				throw new FicheroRechazado("La temporada " + ajustes.temporada() + " tiene " + cargados
						+ " equipos en " + liga.id() + " y deben ser " + liga.equipos());
			}
		}
	}

}
