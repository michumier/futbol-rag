package com.futbolrag.api;

import java.util.Arrays;
import java.util.Optional;

/** Las dos ligas y cómo las llama cada fuente. */
public enum Liga {

	PRIMERA("primera", "SP1", "4335", 119924, 20), SEGUNDA("segunda", "SP2", "4400", 120775, 22);

	private final String id;

	private final String codigoFootballData;

	private final String idSportsDb;

	private final int idHighlightly;

	private final int equipos;

	Liga(String id, String codigoFootballData, String idSportsDb, int idHighlightly, int equipos) {
		this.id = id;
		this.codigoFootballData = codigoFootballData;
		this.idSportsDb = idSportsDb;
		this.idHighlightly = idHighlightly;
		this.equipos = equipos;
	}

	public String id() {
		return id;
	}

	public String codigoFootballData() {
		return codigoFootballData;
	}

	public String idSportsDb() {
		return idSportsDb;
	}

	public int idHighlightly() {
		return idHighlightly;
	}

	public int equipos() {
		return equipos;
	}

	/** Todos contra todos, ida y vuelta: 38 o 42. */
	public int jornadas() {
		return (equipos - 1) * 2;
	}

	public static Optional<Liga> de(String id) {
		return Arrays.stream(values()).filter(liga -> liga.id.equals(id)).findFirst();
	}

}
