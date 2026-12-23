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

	@Test
	void laFichaYLasListasTambienRespondenConUn503() throws Exception {
		var caida = new DataAccessResourceFailureException("caída");
		when(consultas.partido("a", "b")).thenThrow(caida);
		when(consultas.partidosDeEquipo("a")).thenThrow(caida);
		when(consultas.partidosDeLiga("primera")).thenThrow(caida);

		for (String ruta : new String[] { "/api/partidos/a/b", "/api/equipos/a/partidos",
				"/api/clasificacion/primera/partidos" }) {
			mvc.perform(get(ruta)).andExpect(status().isServiceUnavailable());
		}
	}

}
