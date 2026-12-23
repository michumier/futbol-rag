package com.futbolrag.api.chat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** El modelo de lenguaje: elige consultas y redacta. No ejecuta nada. */
interface Modelo {

	/** Todo lo que sale hacia el modelo en una llamada. */
	record Entrada(String modelo, Map<String, Object> extra, String sistema, String usuario, Duration espera,
			double temperatura) {
	}

	/** {@code parametros} es un objeto JSON. */
	record Herramienta(String nombre, String descripcion, String parametros) {
	}

	/** Lo que pide el modelo, sin comprobar. */
	record Pedida(String herramienta, String argumentos) {
	}

	/** Las consultas que quiere; vacía si ninguna. Cancelar la suscripción corta la petición. */
	Mono<List<Pedida>> elegir(Entrada entrada, List<Herramienta> herramientas);

	/** El texto según llega, sin el razonamiento. */
	Flux<String> redactar(Entrada entrada);

}
