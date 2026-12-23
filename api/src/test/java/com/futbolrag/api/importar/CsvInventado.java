package com.futbolrag.api.importar;

/** Ficheros con la forma de football-data y partidos INVENTADOS. */
final class CsvInventado {

	static final String CABECERA = "Div,Date,Time,HomeTeam,AwayTeam,FTHG,FTAG,FTR,HTHG,HTAG,HTR,HxG,AxG,HS,AS,HST,"
			+ "AST,HF,AF,HC,AC,HY,AY,HR,AR,CUOTA";

	private CsvInventado() {
	}

	static String fila(String div, String fecha, String hora, String local, String visitante, int gl, int gv) {
		String ftr = gl > gv ? "H" : gl < gv ? "A" : "D";
		return String.join(",", div, fecha, hora, local, visitante, "" + gl, "" + gv, ftr, "0", "0", "D", "1.50",
				"0.80", "10", "8", "5", "3", "12", "14", "4", "3", "2", "3", "0", "0", "1.9");
	}

	static String csv(String... filas) {
		return "\uFEFF" + CABECERA + "\r\n" + String.join("\r\n", filas) + "\r\n";
	}

}
