package com.futbolrag.api.estado;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Arranca la aplicación entera contra un Postgres real, con las migraciones aplicadas. */
@SpringBootTest
class EstadoIntegracionTest {

	@Autowired
	private EstadoController controlador;

	@Test
	void conectaConLaBaseDeDatosYTienePgvector() {
		Estado estado = controlador.estado();

		assertThat(estado.baseDatos()).isTrue();
		assertThat(estado.pgvector()).isNotBlank();
	}

}
