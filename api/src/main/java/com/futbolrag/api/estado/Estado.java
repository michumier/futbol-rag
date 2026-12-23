package com.futbolrag.api.estado;

/** {@code pgvector} es la versión instalada, o {@code null} si la base de datos no responde;
 * {@code chat} dice si hay clave del modelo, no si es válida. */
public record Estado(boolean baseDatos, String pgvector, boolean chat) {
}
