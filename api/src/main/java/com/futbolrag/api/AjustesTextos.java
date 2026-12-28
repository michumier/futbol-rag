package com.futbolrag.api;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Los textos de Wikipedia y el modelo que los lee en este ordenador ({@code url}, compatible con la
 * API de OpenAI). Esos textos hablan de personas: no se envían a ningún servicio de fuera.
 */
@ConfigurationProperties("futbol.textos")
public record AjustesTextos(String wikipediaUrl, String url, String modelo) {
}
