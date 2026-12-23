package com.futbolrag.api;

import java.time.Duration;
import java.time.LocalDate;
import java.time.Month;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Lo que se puede cambiar sin tocar código. {@code temporada} es como «2026-27»; {@code seguidos}
 * son los equipos de los que se pide próximo partido y estadio, y los primeros en pedir goles y
 * alineaciones.
 */
@ConfigurationProperties("futbol")
public record Ajustes(String temporada, List<String> seguidos, Importar importar, String footballDataUrl,
		String thesportsdbUrl, Duration pausaSportsdb, Highlightly highlightly, Chat chat) {

	public record Importar(boolean activo, Duration cada) {
	}

	/** Goles y alineaciones. Sin clave no se pide nada. */
	public record Highlightly(String apiKey, String url, Duration pausa) {

		public boolean conClave() {
			return apiKey != null && !apiKey.isBlank();
		}

		/** La clave no sale en ningún texto. */
		@Override
		public String toString() {
			return "Highlightly[url=" + url + ", conClave=" + conClave() + "]";
		}

	}

	/**
	 * El chat. Sin clave no llama a nadie. Los «extra» son JSON que se añade a la petición al modelo;
	 * vacíos, se usa el de por defecto, y {@code {}} es no añadir nada.
	 */
	public record Chat(String apiKey, String url, String modelo, String reserva, String modeloExtra,
			String reservaExtra, Duration esperaElegir, Duration esperaFrase, Duration esperaTotal, Duration latido,
			List<String> anfitriones) {

		public boolean conClave() {
			return apiKey != null && !apiKey.isBlank();
		}

		/** La clave no sale en ningún texto. */
		@Override
		public String toString() {
			return "Chat[url=" + url + ", modelo=" + modelo + ", reserva=" + reserva + ", conClave=" + conClave() + "]";
		}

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

	/** «2026-27» → 2026. */
	public int anioInicial() {
		return Integer.parseInt(temporada.substring(0, 4));
	}

}
