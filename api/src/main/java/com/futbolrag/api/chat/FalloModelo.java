package com.futbolrag.api.chat;

/** El modelo no ha dado una respuesta que sirva. {@code codigo} es uno de los de {@code ChatError}. */
class FalloModelo extends RuntimeException {

	static final String SIN_CLAVE = "sin-clave";

	static final String CLAVE_RECHAZADA = "clave-rechazada";

	static final String CUOTA = "cuota";

	static final String TIEMPO = "tiempo";

	static final String NO_DISPONIBLE = "modelo-no-disponible";

	private final String codigo;

	/** El detalle va al log: nunca la clave ni la pregunta. */
	FalloModelo(String codigo, String detalle) {
		super(detalle);
		this.codigo = codigo;
	}

	String codigo() {
		return codigo;
	}

}
