package com.futbolrag.api.chat;

import com.futbolrag.api.chat.Modelo.Entrada;

import reactor.core.publisher.Flux;

/** El modelo de este ordenador: el único que ve los textos. */
interface ModeloLocal {

	Flux<String> redactar(Entrada entrada);

}
