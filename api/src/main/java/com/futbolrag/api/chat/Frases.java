package com.futbolrag.api.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Junta los trozos que llegan y da las frases enteras. */
class Frases {

	/** «.», «!» o «?» seguido de espacio. Un salto de línea solo no corta: serviría para esquivar el filtro. */
	private static final Pattern FINAL = Pattern.compile("[.!?](?=\\s)");

	private final StringBuilder resto = new StringBuilder();

	List<String> sumar(String trozo) {
		resto.append(trozo);
		List<String> frases = new ArrayList<>();
		Matcher fin = FINAL.matcher(resto);
		while (fin.find()) {
			String frase = resto.substring(0, fin.end()).strip();
			resto.delete(0, fin.end());
			if (!frase.isEmpty()) {
				frases.add(frase);
			}
			fin.reset();
		}
		return frases;
	}

	/** Lo que queda al acabar el texto. Si venía cortado, solo vale si la frase estaba terminada. */
	List<String> acabar(boolean cortado) {
		String frase = resto.toString().strip();
		resto.setLength(0);
		return frase.isEmpty() || (cortado && !frase.matches("(?s).*[.!?]")) ? List.of() : List.of(frase);
	}

	int pendiente() {
		return resto.length();
	}

}
