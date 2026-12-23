package com.futbolrag.api.estado;

import com.futbolrag.api.Ajustes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class EstadoController {

	private static final Logger log = LoggerFactory.getLogger(EstadoController.class);

	private final JdbcClient jdbc;

	private final boolean chat;

	EstadoController(JdbcClient jdbc, Ajustes ajustes) {
		this.jdbc = jdbc;
		this.chat = ajustes.chat().conClave();
	}

	@GetMapping("/api/estado")
	Estado estado() {
		try {
			String version = jdbc.sql("SELECT extversion FROM pg_extension WHERE extname = 'vector'")
				.query(String.class)
				.single();
			return new Estado(true, version, chat);
		}
		catch (DataAccessException ex) {
			log.error("La base de datos no responde", ex);
			return new Estado(false, null, chat);
		}
	}

}
