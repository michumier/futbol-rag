package com.futbolrag.api;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Cifras de un equipo en un partido; {@code null} significa que no se tiene. */
public record Cifras(Integer goles, Integer golesDescanso, BigDecimal xg, Integer tiros, Integer tirosPuerta,
		Integer faltas, Integer corners, Integer amarillas, Integer rojas) {

	/** Las de un lado («local» o «visitante») de una fila de la tabla {@code partido}. */
	public static Cifras de(ResultSet rs, String lado) throws SQLException {
		return new Cifras(entero(rs, "goles_" + lado), entero(rs, "goles_descanso_" + lado),
				rs.getBigDecimal("xg_" + lado), entero(rs, "tiros_" + lado), entero(rs, "tiros_puerta_" + lado),
				entero(rs, "faltas_" + lado), entero(rs, "corners_" + lado), entero(rs, "amarillas_" + lado),
				entero(rs, "rojas_" + lado));
	}

	private static Integer entero(ResultSet rs, String columna) throws SQLException {
		int valor = rs.getInt(columna);
		return rs.wasNull() ? null : valor;
	}

}
