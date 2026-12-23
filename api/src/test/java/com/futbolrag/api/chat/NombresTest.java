package com.futbolrag.api.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.futbolrag.api.futbol.Respuestas.Equipo;

import org.junit.jupiter.api.Test;

/** Con los nombres de {@code V3}, que son nuestros. */
class NombresTest {

	private static final Nombres NOMBRES = new Nombres(List.of(equipo("real-madrid", "Real Madrid"),
			equipo("atletico-madrid", "Atlético de Madrid"), equipo("betis", "Real Betis"),
			equipo("real-sociedad", "Real Sociedad"), equipo("real-sociedad-b", "Real Sociedad B"),
			equipo("oviedo", "Real Oviedo"), equipo("valladolid", "Real Valladolid"),
			equipo("sporting", "Sporting de Gijón"), equipo("barcelona", "FC Barcelona"),
			equipo("celta", "Celta de Vigo"), equipo("celta-fortuna", "Celta Fortuna"),
			equipo("deportivo", "Deportivo de A Coruña"), equipo("alaves", "Deportivo Alavés"),
			equipo("athletic", "Athletic Club"), equipo("rayo", "Rayo Vallecano"),
			equipo("racing", "Racing de Santander")));

	private static Equipo equipo(String id, String nombre) {
		return new Equipo(id, nombre, null);
	}

	@Test
	void losNombresCorrientesSeReconocen() {
		assertThat(NOMBRES.resolver("el Madrid")).containsExactly("real-madrid");
		assertThat(NOMBRES.resolver("Oviedo")).containsExactly("oviedo");
		assertThat(NOMBRES.resolver("Atleti")).containsExactly("atletico-madrid");
		assertThat(NOMBRES.resolver("Sporting")).containsExactly("sporting");
		assertThat(NOMBRES.resolver("la Real")).containsExactly("real-sociedad");
		assertThat(NOMBRES.resolver("Barça")).containsExactly("barcelona");
		assertThat(NOMBRES.resolver("el Betis")).containsExactly("betis");
		assertThat(NOMBRES.resolver("Vallecano")).containsExactly("rayo");
		assertThat(NOMBRES.resolver("el Deportivo")).containsExactly("deportivo");
		assertThat(NOMBRES.menciones("¿Cómo van el Barça y la Real?").exactas()).containsExactlyInAnyOrder("real-sociedad",
				"barcelona");
	}

	@Test
	void realEsAmbiguoYLoQueNoExisteNoSeAdivina() {
		assertThat(NOMBRES.resolver("Real")).hasSizeGreaterThan(1).contains("real-madrid", "oviedo");
		assertThat(NOMBRES.resolver("el Real")).hasSizeGreaterThan(1);
		assertThat(NOMBRES.resolver("Manchester City")).isEmpty();
		assertThat(NOMBRES.resolver("Madird")).isEmpty();
		assertThat(NOMBRES.menciones("¿Cuántos puntos lleva el Real?").exactas()).isEmpty();
		assertThat(NOMBRES.menciones("¿Cuántos puntos lleva el Real?").ambiguas()).singleElement()
			.satisfies(a -> assertThat(a).contains("real-madrid", "real-sociedad", "oviedo"));
	}

	@Test
	void unNombreLargoNoMencionaAlCortoQueLlevaDentro() {
		assertThat(NOMBRES.menciones("Puntos de la Real Sociedad B").exactas()).containsExactly("real-sociedad-b");
		assertThat(NOMBRES.menciones("Goles del Atlético de Madrid").exactas()).containsExactly("atletico-madrid");
		assertThat(NOMBRES.menciones("Goles del Atlético de Madrid").ambiguas()).isEmpty();
	}


	@Test
	void elFilialNoEsElPrimerEquipo() {
		for (String nombre : List.of("Sociedad B", "la Real B", "el filial de la Real", "el filial de la Real Sociedad")) {
			assertThat(NOMBRES.resolver(nombre)).as(nombre).containsExactly("real-sociedad-b");
			assertThat(NOMBRES.menciones("¿Cómo va " + nombre + "?").exactas()).as(nombre)
				.containsExactly("real-sociedad-b");
			assertThat(NOMBRES.menciones("¿Cómo va " + nombre + "?").ambiguas()).as(nombre).isEmpty();
		}
		assertThat(NOMBRES.menciones("Goles del filial del Celta").exactas()).containsExactly("celta-fortuna");
	}

	@Test
	void unaPalabraQueSoloLlevaUnEquipoLoNombra() {
		assertThat(NOMBRES.menciones("¿Puntos del Santander?").exactas()).containsExactly("racing");
		assertThat(NOMBRES.menciones("¿Y el Vallecano?").exactas()).containsExactly("rayo");
		assertThat(NOMBRES.menciones("¿Va a ganar el Real B?").exactas()).containsExactly("real-sociedad-b");
		assertThat(NOMBRES.menciones("Ha ido a ver a la plantilla").exactas()).isEmpty();
	}


	@Test
	void apodosLargosYFortunaSuelta() {
		Nombres nombres = new Nombres(List.of(equipo("espanyol", "Espanyol"), equipo("celta", "Celta de Vigo"),
				equipo("celta-fortuna", "Celta Fortuna"), equipo("sporting", "Sporting de Gijón"),
				equipo("barcelona", "FC Barcelona")));

		assertThat(nombres.menciones("¿El Espanyol de Barcelona?").exactas()).containsExactly("espanyol");
		assertThat(nombres.menciones("¿El Real Celta?").exactas()).containsExactly("celta");
		assertThat(nombres.menciones("¿El Real Sporting?").exactas()).containsExactly("sporting");
		assertThat(nombres.menciones("Por fortuna ganó").exactas()).isEmpty();
		assertThat(nombres.resolver("fortuna")).isEmpty();
		assertThat(nombres.resolver("Celta Fortuna")).containsExactly("celta-fortuna");
	}

}
