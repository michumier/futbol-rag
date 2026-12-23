package com.futbolrag.api.chat;

/** El modelo llegó a su tope de tokens: lo último que escribió puede estar a medias. */
class RespuestaCortada extends RespuestaNoValida {

	RespuestaCortada() {
		super("cortada por el tope de tokens", "la respuesta era demasiado larga");
	}

}
