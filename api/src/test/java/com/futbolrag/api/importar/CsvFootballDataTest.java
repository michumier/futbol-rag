package com.futbolrag.api.importar;

import static com.futbolrag.api.importar.CsvInventado.csv;
import static com.futbolrag.api.importar.CsvInventado.fila;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;

class CsvFootballDataTest {

	@Test
	void laHoraBritanicaPasaAUtcEnVeranoYEnInvierno() {
		var filas = CsvFootballData.leer(
				csv(fila("SP1", "15/08/2026", "18:30", "A", "B", 1, 0), fila("SP1", "20/12/2026", "15:15", "B", "A", 1, 0)),
				"SP1", Map.of("A", "a", "B", "b"), LocalDate.of(2026, 7, 1), Instant.parse("2027-01-01T00:00:00Z"));

		assertThat(filas).extracting(CsvFootballData.Fila::inicio)
			.containsExactly(Instant.parse("2026-08-15T17:30:00Z"), Instant.parse("2026-12-20T15:15:00Z"));
	}

}
