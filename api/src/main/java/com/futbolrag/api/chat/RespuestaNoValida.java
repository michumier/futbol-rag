package com.futbolrag.api.chat;

/** El modelo contestó, pero mal: en el segundo intento se le dice por qué. */
class RespuestaNoValida extends FalloModelo {

	private final String motivo;

	RespuestaNoValida(String detalle, String motivo) {
		super(NO_DISPONIBLE, detalle);
		this.motivo = motivo;
	}

	String motivo() {
		return motivo;
	}

}
