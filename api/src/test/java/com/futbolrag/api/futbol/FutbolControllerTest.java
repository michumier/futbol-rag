package com.futbolrag.api.futbol;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(FutbolController.class)
class FutbolControllerTest {

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private ConsultasFutbol consultas;

	@Test
	void conLaBaseDeDatosCaidaResponde503() throws Exception {
		when(consultas.clasificacion("primera")).thenThrow(new DataAccessResourceFailureException("caída"));

		mvc.perform(get("/api/clasificacion/primera"))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.title").value("Datos no disponibles"))
			.andExpect(jsonPath("$.detail").value("La base de datos no responde"));
	}

}
