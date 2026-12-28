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

export interface Media {
  xg: number | null;
  tiros: number | null;
  tirosPuerta: number | null;
  corners: number | null;
}

export interface PartidoJugado {
  jornada: number | null;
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
  media: Media;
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

export interface ListaPartidos {
  liga: Liga;
  temporada: string;
  datos: Datos;
  partidos: PartidoJugado[];
}

export interface LadoFicha {
  cifras: LadoPartido;
  posicionAntes: number | null;
  posicionDespues: number;
  media: Media;
}

export type EstadoDetalle = 'disponible' | 'pendiente' | 'no-disponible';

export interface Persona {
  id: number | null;
  nombre: string;
}

export interface Evento {
  minuto: string;
  lado: 'local' | 'visitante';
  tipo:
    | 'gol'
    | 'penalti'
    | 'propia'
    | 'penalti-fallado'
    | 'gol-anulado'
    | 'amarilla'
    | 'roja'
    | 'cambio';
  jugador: Persona;
  asistencia: Persona | null;
  entra: Persona | null;
}

export interface Jugador {
  id: number | null;
  nombre: string;
  dorsal: number | null;
}

export interface Alineacion {
  sistema: string | null;
  titulares: Jugador[][];
  banquillo: Jugador[];
}

export interface Alineaciones {
  estado: EstadoDetalle;
  local: Alineacion | null;
  visitante: Alineacion | null;
}

export interface Detalle {
  fuente: 'Highlightly';
  consultado: string | null;
  cronologia: { estado: EstadoDetalle; faltanTarjetas: boolean; eventos: Evento[] };
  alineaciones: Alineaciones;
}

export interface FichaPartido {
  liga: Liga;
  temporada: string;
  jornada: number | null;
  inicio: string;
  estadio: string | null;
  datos: Datos;
  local: LadoFicha;
  visitante: LadoFicha;
  detalle: Detalle;
}

export interface EstadoApi {
  baseDatos: boolean;
  pgvector: string | null;
  /** Hay clave del modelo puesta. */
  chat: boolean;
}

export interface ChatLlamada {
  herramienta:
    | 'clasificacion'
    | 'cifras_equipo'
    | 'evolucion'
    | 'distancia'
    | 'racha'
    | 'goleadores'
    | 'partidos_equipo'
    | 'ficha_partido'
    | 'comparar'
    | 'textos';
  parametros: Record<string, string>;
}

export interface ChatPeticion {
  pregunta: string;
  equipo: string | null;
  historial: { pregunta: string; consultas: ChatLlamada[] }[];
}

export interface ChatOrigen {
  fuente: 'football-data.co.uk' | 'TheSportsDB' | 'Highlightly' | 'Wikipedia';
  datosHasta: string | null;
  ultimaComprobacion: string | null;
  antiguo: boolean;
  aviso: string | null;
}

export interface ChatConsulta extends ChatLlamada {
  titulo: string;
  /** null en los textos, igual que el enlace. */
  temporada: string | null;
  abierta: boolean;
  datos: { etiqueta: string; valor: string }[];
  origenes: ChatOrigen[];
  enlace: { texto: string; ruta: string } | null;
  /** Solo en los textos: la versión exacta que se cita. */
  articulo: { titulo: string; url: string; licencia: string } | null;
}

export interface ChatFin {
  resultado: 'respondida' | 'solo-datos' | 'cortada' | 'aclarar' | 'sin-datos';
  opciones: string[];
  /** Por cada opción, la pregunta entera con ese equipo. */
  preguntas: string[];
  modelo: string;
}

export interface ChatError {
  codigo:
    | 'sin-clave'
    | 'clave-rechazada'
    | 'cuota'
    | 'tiempo'
    | 'modelo-no-disponible'
    | 'base-de-datos'
    | 'interno';
  mensaje: string;
}
