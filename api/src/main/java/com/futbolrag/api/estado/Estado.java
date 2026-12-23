package com.futbolrag.api.estado;

/** {@code pgvector} es la versión instalada, o {@code null} si la base de datos no responde. */
public record Estado(boolean baseDatos, String pgvector) {
}
