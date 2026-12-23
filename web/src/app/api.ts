// Tipos de app/openapi.yaml. Las horas llegan en UTC.
export type Liga = 'primera' | 'segunda';

export interface Equipo {
  id: string;
  nombre: string;
  escudo: string | null;
}

export interface Datos {
  fuente: 'football-data.co.uk';
  datosHasta: string | null;
  ultimaComprobacion: string | null;
  antiguo: boolean;
  aviso: string | null;
}

export interface FilaClasificacion {
  posicion: number;
  equipo: Equipo;
  jugados: number;
  puntos: number;
  golesFavor: number;
  golesContra: number;
  diferencia: number;
  desempatePendiente: boolean;
}

export interface Clasificacion {
  liga: Liga;
  temporada: string;
  datos: Datos;
  equipos: FilaClasificacion[];
}

export interface Resumen {
  jugados: number;
  ganados: number;
  empatados: number;
  perdidos: number;
  puntos: number;
  golesFavor: number;
  golesContra: number;
  xgFavor: number | null;
  xgContra: number | null;
}

export interface LadoPartido {
  equipo: Equipo;
  goles: number;
  golesDescanso: number | null;
  xg: number | null;
  tiros: number | null;
  tirosPuerta: number | null;
  faltas: number | null;
  corners: number | null;
  amarillas: number | null;
  rojas: number | null;
}

export interface PartidoJugado {
  resultado: 'V' | 'E' | 'D';
  inicio: string;
  local: LadoPartido;
  visitante: LadoPartido;
}

export interface ProximoPartido {
  inicio: string;
  local: Equipo;
  visitante: Equipo;
}

export interface Calendario {
  fuente: 'TheSportsDB';
  ultimaComprobacion: string | null;
  antiguo: boolean;
  aviso: string | null;
  proximo: ProximoPartido | null;
  sinResultado: ProximoPartido[];
}

export interface FichaEquipo {
  equipo: Equipo;
  estadio: string | null;
  liga: Liga;
  temporada: string;
  posicion: number | null;
  datos: Datos;
  total: Resumen;
  casa: Resumen;
  fuera: Resumen;
  ultimosPartidos: PartidoJugado[];
  calendario: Calendario;
}

export interface PuntoEvolucion {
  fecha: string;
  posicion: number;
  jugados: number;
  puntos: number;
}

export interface Evolucion {
  equipo: Equipo;
  liga: Liga;
  temporada: string;
  datos: Datos;
  puntos: PuntoEvolucion[];
}
