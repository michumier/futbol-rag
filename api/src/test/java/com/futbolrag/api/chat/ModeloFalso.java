package com.futbolrag.api.chat;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Un modelo que hace lo que cada test le diga, y apunta todo lo que recibe. */
class ModeloFalso implements Modelo {

	final List<Entrada> elegidas = new CopyOnWriteArrayList<>();

	final List<Entrada> redactadas = new CopyOnWriteArrayList<>();

	final List<Herramienta> declaradas = new CopyOnWriteArrayList<>();

	/** Una respuesta por llamada, en orden; sin ninguna, se pide nada y se copian las líneas. */
	final ConcurrentLinkedQueue<Mono<List<Pedida>>> elecciones = new ConcurrentLinkedQueue<>();

	final ConcurrentLinkedQueue<Function<Entrada, Flux<String>>> redacciones = new ConcurrentLinkedQueue<>();

	void limpiar() {
		elegidas.clear();
		redactadas.clear();
		declaradas.clear();
		elecciones.clear();
		redacciones.clear();
	}

	@Override
	public Mono<List<Pedida>> elegir(Entrada entrada, List<Herramienta> herramientas) {
		elegidas.add(entrada);
		declaradas.addAll(herramientas);
		Mono<List<Pedida>> respuesta = elecciones.poll();
		return respuesta == null ? Mono.just(List.of()) : respuesta;
	}

	@Override
	public Flux<String> redactar(Entrada entrada) {
		redactadas.add(entrada);
		Function<Entrada, Flux<String>> respuesta = redacciones.poll();
		return respuesta == null ? Flux.just(copia(entrada)) : respuesta.apply(entrada);
	}

	/** Las líneas de datos, con sus huecos, en una sola frase. */
	static String copia(Entrada entrada) {
		String frase = entrada.usuario()
			.lines()
			.filter(linea -> linea.contains("{"))
			.collect(Collectors.joining("; "));
		if (frase.isEmpty()) {
			return "Se enseña debajo.";
		}
		while (frase.length() > 600) {
			frase = frase.substring(0, frase.lastIndexOf("; "));
		}
		return frase + ".";
	}

}
