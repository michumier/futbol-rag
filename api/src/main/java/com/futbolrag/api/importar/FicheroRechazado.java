package com.futbolrag.api.importar;

/** Los datos recibidos no pasan la revisión: no se guarda nada de ellos. */
class FicheroRechazado extends RuntimeException {

	FicheroRechazado(String motivo) {
		super(motivo);
	}

}
