package com.futbolrag.api.futbol;

import com.futbolrag.api.futbol.Respuestas.Evolucion;
import com.futbolrag.api.futbol.Respuestas.FichaEquipo;
import com.futbolrag.api.futbol.Respuestas.TablaLiga;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class FutbolController {

	private final ConsultasFutbol consultas;

	FutbolController(ConsultasFutbol consultas) {
		this.consultas = consultas;
	}

	@GetMapping("/api/clasificacion/{liga}")
	TablaLiga clasificacion(@PathVariable String liga) {
		return consultas.clasificacion(liga);
	}

	@GetMapping("/api/equipos/{id}")
	FichaEquipo equipo(@PathVariable String id) {
		return consultas.equipo(id);
	}

	@GetMapping("/api/equipos/{id}/evolucion")
	Evolucion evolucion(@PathVariable String id) {
		return consultas.evolucion(id);
	}

}
