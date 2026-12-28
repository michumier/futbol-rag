package com.futbolrag.api.importar;

import java.time.Clock;
import java.time.Duration;

import com.futbolrag.api.Ajustes;
import com.futbolrag.api.Importaciones;
import com.futbolrag.api.Importaciones.Intento;
import com.futbolrag.api.Importaciones.Resultado;
import com.futbolrag.api.Liga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Importa lo que toque: Primera, Segunda, TheSportsDB, Wikipedia y Highlightly, cada una por su cuenta. */
@Service
public class Importador {

	private static final Logger log = LoggerFactory.getLogger(Importador.class);

	private static final Duration REINTENTO = Duration.ofHours(3);

	/** Los artículos cambian poco. */
	private static final Duration TEXTOS = Duration.ofDays(7);

	private final Ajustes ajustes;

	private final Importaciones importaciones;

	private final ImportadorFootballData footballData;

	private final ImportadorTheSportsDb sportsDb;

	private final ImportadorWikipedia wikipedia;

	private final ImportadorHighlightly highlightly;

	private final Clock reloj;

	Importador(Ajustes ajustes, Importaciones importaciones, ImportadorFootballData footballData,
			ImportadorTheSportsDb sportsDb, ImportadorWikipedia wikipedia, ImportadorHighlightly highlightly, Clock reloj) {
		this.ajustes = ajustes;
		this.importaciones = importaciones;
		this.footballData = footballData;
		this.sportsDb = sportsDb;
		this.wikipedia = wikipedia;
		this.highlightly = highlightly;
		this.reloj = reloj;
	}

	private interface Paso {

		void ejecutar() throws InterruptedException;

	}

	public synchronized void importarLoQueToque() {
		for (Liga liga : Liga.values()) {
			siToca(Importaciones.FOOTBALL_DATA, liga.id(), () -> footballData.importar(liga));
		}
		siToca(Importaciones.THESPORTSDB, null, sportsDb::importar);
		siToca(Importaciones.WIKIPEDIA, null, wikipedia::importar);
		if (highlightly.activo()) {
			var pasada = new ImportadorHighlightly.Pasada();
			for (Liga liga : Liga.values()) {
				siToca(Importaciones.HIGHLIGHTLY, liga.id(), () -> highlightly.importarLista(pasada, liga));
			}
			siToca(Importaciones.HIGHLIGHTLY, null, () -> highlightly.importarFichas(pasada));
		}
	}

	/** El fallo de una fuente, incluso al anotarlo, no para las demás. */
	private void siToca(String fuente, String liga, Paso paso) {
		if (Thread.currentThread().isInterrupted()) {
			return;
		}
		try {
			if (toca(fuente, liga)) {
				paso.ejecutar();
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		catch (RuntimeException ex) {
			log.error("No se pudo importar {} {}", fuente, liga == null ? "" : liga, ex);
		}
	}

	/** Sin intentos, siempre; tras uno bueno, cada {@code IMPORTAR_CADA} (los textos, 7 días); tras uno malo, a las 3 h. */
	boolean toca(String fuente, String liga) {
		return importaciones.ultimo(fuente, ajustes.temporada(), liga)
			.map(ultimo -> haPasadoLaEspera(ultimo,
					fuente.equals(Importaciones.WIKIPEDIA) ? TEXTOS : ajustes.importar().cada()))
			.orElse(true);
	}

	private boolean haPasadoLaEspera(Intento ultimo, Duration cada) {
		Duration espera = ultimo.resultado() == Resultado.OK || cada.compareTo(REINTENTO) < 0 ? cada : REINTENTO;
		return Duration.between(ultimo.terminada(), reloj.instant()).compareTo(espera) >= 0;
	}

}
