package com.futbolrag.api.futbol;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class Errores {

	private static final Logger log = LoggerFactory.getLogger(Errores.class);

	@ExceptionHandler(NoEncontrado.class)
	ProblemDetail noEncontrado(NoEncontrado ex) {
		return problema(HttpStatus.NOT_FOUND, "No encontrado", ex.getMessage());
	}

	@ExceptionHandler(DataAccessException.class)
	ProblemDetail sinBaseDeDatos(DataAccessException ex) {
		log.error("Fallo al consultar la base de datos", ex);
		return problema(HttpStatus.SERVICE_UNAVAILABLE, "Datos no disponibles", "La base de datos no responde");
	}

	private static ProblemDetail problema(HttpStatus estado, String titulo, String detalle) {
		ProblemDetail problema = ProblemDetail.forStatusAndDetail(estado, detalle);
		problema.setTitle(titulo);
		return problema;
	}

}
