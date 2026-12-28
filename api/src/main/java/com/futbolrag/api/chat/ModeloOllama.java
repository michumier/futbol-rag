package com.futbolrag.api.chat;

import com.futbolrag.api.AjustesTextos;
import com.futbolrag.api.chat.Modelo.Entrada;

import org.springframework.stereotype.Component;

import reactor.core.publisher.Flux;

/** Ollama habla como la API de OpenAI y no mira la clave, pero la librería pide una. */
@Component
class ModeloOllama implements ModeloLocal {

	private final ModeloNvidia cliente;

	ModeloOllama(AjustesTextos ajustes) {
		this.cliente = new ModeloNvidia(ajustes.url(), "ollama", ajustes.modelo());
	}

	@Override
	public Flux<String> redactar(Entrada entrada) {
		return cliente.redactar(entrada);
	}

}
