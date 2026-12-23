package com.futbolrag.api.estado;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.futbolrag.api.Ajustes;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(EstadoController.class)
@EnableConfigurationProperties(Ajustes.class)
class EstadoControllerTest {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private JdbcClient jdbc;

	@Test
	void siLaBaseDeDatosCaeLaApiLoDiceEnVezDeFallar() throws Exception {
		when(jdbc.sql(anyString())).thenThrow(new DataAccessResourceFailureException("caída"));

		mvc.perform(get("/api/estado"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.baseDatos").value(false))
			.andExpect(jsonPath("$.pgvector").isEmpty())
			// Sin clave en los tests.
			.andExpect(jsonPath("$.chat").value(false));
	}

}
