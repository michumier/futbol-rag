// Ejemplos INVENTADOS para los tests: no son datos de ninguna fuente.
import {
  Clasificacion,
  Datos,
  Equipo,
  Evolucion,
  FichaEquipo,
  LadoPartido,
  Liga,
  Resumen,
} from './api';

export const equipo = (id: string, nombre: string, escudo: string | null = null): Equipo => ({
  id,
  nombre,
  escudo,
});

export const datos = (cambios: Partial<Datos> = {}): Datos => ({
  fuente: 'football-data.co.uk',
  datosHasta: '2026-08-15',
  ultimaComprobacion: '2026-08-16T07:00:00Z',
  antiguo: false,
  aviso: null,
  ...cambios,
});

const resumen: Resumen = {
  jugados: 1,
  ganados: 1,
  empatados: 0,
  perdidos: 0,
  puntos: 3,
  golesFavor: 2,
  golesContra: 1,
  xgFavor: 1.5,
  xgContra: null,
};

const lado = (e: Equipo, goles: number, xg: number | null): LadoPartido => ({
  equipo: e,
  goles,
  golesDescanso: null,
  xg,
  tiros: 10,
  tirosPuerta: 5,
  faltas: 12,
  corners: 4,
  amarillas: 2,
  rojas: 0,
});

export const ficha = (cambios: Partial<FichaEquipo> = {}): FichaEquipo => ({
  equipo: equipo('ejemplo-a', 'Ejemplo A'),
  estadio: null,
  liga: 'segunda',
  temporada: '2026-27',
  posicion: 1,
  datos: datos(),
  total: resumen,
  casa: resumen,
  fuera: resumen,
  ultimosPartidos: [
    {
      resultado: 'V',
      inicio: '2026-08-15T17:30:00Z',
      local: lado(equipo('ejemplo-a', 'Ejemplo A'), 2, 1.5),
      visitante: lado(equipo('ejemplo-b', 'Ejemplo B'), 1, null),
    },
  ],
  calendario: {
    fuente: 'TheSportsDB',
    ultimaComprobacion: '2026-08-16T07:00:20Z',
    antiguo: false,
    aviso: null,
    proximo: null,
    sinResultado: [],
  },
  ...cambios,
});

export const evolucion = (cambios: Partial<Evolucion> = {}): Evolucion => ({
  equipo: equipo('ejemplo-a', 'Ejemplo A'),
  liga: 'segunda',
  temporada: '2026-27',
  datos: datos(),
  puntos: [{ fecha: '2026-08-15', posicion: 1, jugados: 1, puntos: 3 }],
  ...cambios,
});

export const clasificacion = (liga: Liga, cambios: Partial<Clasificacion> = {}): Clasificacion => ({
  liga,
  temporada: '2026-27',
  datos: datos(),
  equipos: [
    {
      posicion: 1,
      equipo: equipo('ejemplo-a', 'Ejemplo A', 'https://ejemplo.test/a.png'),
      jugados: 1,
      puntos: 3,
      golesFavor: 2,
      golesContra: 1,
      diferencia: 1,
      desempatePendiente: false,
    },
  ],
  ...cambios,
});
