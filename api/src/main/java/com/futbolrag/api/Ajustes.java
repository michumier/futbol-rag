package com.futbolrag.api;

import java.time.Duration;
import java.time.LocalDate;
import java.time.Month;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Lo que se puede cambiar sin tocar código. {@code temporada} es como «2026-27»; {@code seguidos}
 * son los equipos de los que se pide próximo partido y estadio.
 */
@ConfigurationProperties("futbol")
public record Ajustes(String temporada, List<String> seguidos, Importar importar, String footballDataUrl,
		String thesportsdbUrl, Duration pausaSportsdb) {

	public record Importar(boolean activo, Duration cada) {
	}

	/** «2026-27» → «2627». */
	public String temporadaFootballData() {
		int inicio = anioInicial();
		return "%02d%02d".formatted(inicio % 100, (inicio + 1) % 100);
	}

	/** «2026-27» → «2026-2027». */
	public String temporadaSportsDb() {
		int inicio = anioInicial();
		return inicio + "-" + (inicio + 1);
	}

	/** 1 de julio del año en que empieza: ningún partido de la temporada es anterior. */
	public LocalDate inicioTemporada() {
		return LocalDate.of(anioInicial(), Month.JULY, 1);
	}

	private int anioInicial() {
		return Integer.parseInt(temporada.substring(0, 4));
	}

}
