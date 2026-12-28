package com.futbolrag.api;

import java.util.Set;

/** Los artículos de Wikipedia en español que lee el chat, y de qué equipos hablan. */
public enum Articulo {

	OVIEDO("Real Oviedo", Set.of("oviedo")),

	TARTIERE("Estadio Carlos Tartiere (2000)", Set.of("oviedo")),

	DERBI("Derbi asturiano", Set.of("oviedo", "sporting")),

	MADRID("Real Madrid Club de Fútbol", Set.of("real-madrid")),

	HISTORIA_MADRID("Historia del Real Madrid Club de Fútbol", Set.of("real-madrid")),

	BERNABEU("Estadio Santiago Bernabéu", Set.of("real-madrid"));

	private final String titulo;

	private final Set<String> equipos;

	Articulo(String titulo, Set<String> equipos) {
		this.titulo = titulo;
		this.equipos = equipos;
	}

	public String titulo() {
		return titulo;
	}

	public Set<String> equipos() {
		return equipos;
	}

}
