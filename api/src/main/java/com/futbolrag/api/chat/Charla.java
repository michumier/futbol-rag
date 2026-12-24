package com.futbolrag.api.chat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.futbolrag.api.chat.Contrato.Llamada;

/** Lo que no pide datos: un saludo, dar las gracias, otro tema. Aquí no puede salir ningún dato. */
final class Charla {

	/** La herramienta con la que el modelo dice que no hay nada que consultar. */
	static final String HERRAMIENTA = "conversar";

	static final int FRASES_MAXIMO = 3;

	private static final String PUEDO = "Puedo contarte resultados, clasificación, rachas y goleadores de los equipos "
			+ "de Primera y Segunda.";

	/** Por si el modelo falla o cuenta lo que no debe. */
	private static final Map<String, String> NUESTRAS = Map.of("saludo", "¡Hola! ¿Qué te apetece saber de fútbol?",
			"gracias", "¡De nada! Si quieres saber algo más, aquí estoy.", "despedida", "¡Hasta luego!", "ayuda", PUEDO,
			"comentario", "Te escucho. ¿Quieres que mire algún dato?");

	static final String OTRO_TEMA = "De eso no sé, lo mío es el fútbol. " + PUEDO;

	/** Equipos de los que puede ofrecerse a hablar. */
	private static final Set<String> NUESTROS = Set.of("oviedo", "real-madrid");

	/** Con mayúscula en mitad de una frase: solo esto. Otro nombre propio sería un dato. */
	private static final Pattern NOMBRE_AJENO = Pattern
		.compile("(?<=[\\p{L},] )(?!(Primera|Segunda|Liga|División|Real|Oviedo|Madrid)\\b)\\p{Lu}");

	/** Corriente al charlar, y el filtro de los datos lo tomaría por una cuenta o una comparación. */
	private static final Pattern CORRIENTE = Pattern
		.compile("(?iu)(?<=\\b(algo|nada|cosa|cosas) )más\\b|\\bun (?=partido\\b)|\\b(los )?dos (?=equipos\\b)");

	static boolean es(Llamada llamada) {
		return llamada.herramienta().equals(HERRAMIENTA);
	}

	/** De otro tema, o de algo que no tenemos, la frase es siempre nuestra. */
	static boolean laEscribeElModelo(String motivo) {
		return NUESTRAS.containsKey(motivo);
	}

	static String nuestra(String motivo) {
		return NUESTRAS.get(motivo);
	}

	/** Las frases si valen todas. Un equipo solo se nombra preguntando: afirmar algo de él sería un dato. */
	static Optional<String> revisar(List<String> frases, Nombres nombres) {
		if (frases.isEmpty() || frases.size() > FRASES_MAXIMO) {
			return Optional.empty();
		}
		for (String frase : frases) {
			boolean pregunta = frase.startsWith("¿") && frase.endsWith("?");
			Filtro filtro = new Filtro(Map.of(), pregunta ? NUESTROS : Set.of(), nombres);
			if (frase.contains("{") || NOMBRE_AJENO.matcher(frase).find()
					|| filtro.revisar(CORRIENTE.matcher(frase).replaceAll("")).isEmpty()) {
				return Optional.empty();
			}
		}
		return Optional.of(String.join(" ", frases));
	}

	private Charla() {
	}

}
