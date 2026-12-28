// Ejemplos INVENTADOS para los tests: no son datos de ninguna fuente.
import {
  ChatConsulta,
  ChatFin,
  Clasificacion,
  Datos,
  Equipo,
  Evento,
  Evolucion,
  FichaEquipo,
  FichaPartido,
  LadoPartido,
  Liga,
  ListaPartidos,
  PartidoJugado,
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

const media = { xg: 1.2, tiros: 9, tirosPuerta: 4, corners: null };

export const ficha = (cambios: Partial<FichaEquipo> = {}): FichaEquipo => ({
  equipo: equipo('oviedo', 'Ejemplo Azul'),
  estadio: null,
  liga: 'segunda',
  temporada: '2026-27',
  posicion: 1,
  datos: datos(),
  total: resumen,
  casa: resumen,
  fuera: resumen,
  media,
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

export const partido = (
  local: string,
  visitante: string,
  cambios: Partial<PartidoJugado> = {},
  goles: [number, number] = [2, 1],
  xg: [number | null, number | null] = [1.5, 0.8],
): PartidoJugado => ({
  jornada: 1,
  inicio: '2026-08-15T17:30:00Z',
  local: lado(equipo(local, `Equipo ${local}`), goles[0], xg[0]),
  visitante: lado(equipo(visitante, `Equipo ${visitante}`), goles[1], xg[1]),
  ...cambios,
});

export const lista = (partidos: PartidoJugado[], liga: Liga = 'segunda'): ListaPartidos => ({
  liga,
  temporada: '2026-27',
  datos: datos(),
  partidos,
});

export const fichaPartido = (
  local = 'oviedo',
  visitante = 'ejemplo-b',
  cambios: Partial<FichaPartido> = {},
): FichaPartido => {
  const p = partido(local, visitante);
  return {
    liga: 'segunda',
    temporada: '2026-27',
    jornada: 1,
    inicio: p.inicio,
    estadio: null,
    datos: datos(),
    local: { cifras: p.local, posicionAntes: null, posicionDespues: 1, media },
    visitante: { cifras: p.visitante, posicionAntes: 3, posicionDespues: 5, media },
    detalle: {
      fuente: 'Highlightly',
      consultado: null,
      cronologia: { estado: 'pendiente', faltanTarjetas: false, eventos: [] },
      alineaciones: { estado: 'no-disponible', local: null, visitante: null },
    },
    ...cambios,
  };
};

export const detalleCompleto = (): FichaPartido['detalle'] => {
  const jugador = (id: number, nombre: string) => ({ id, nombre, dorsal: id });
  const once = (base: number) => [
    [jugador(base, `Portero ${base}`)],
    [2, 3, 4, 5, 6].map((i) => jugador(base + i, `Ana Defensa Larga${base + i}`)),
    [7, 8, 9].map((i) => jugador(base + i, `Medio ${base + i}`)),
    [10, 11].map((i) => jugador(base + i, `Punta ${base + i}`)),
  ];
  const evento = (
    minuto: string,
    tipo: Evento['tipo'],
    id: number,
    nombre: string,
    lado: Evento['lado'] = 'local',
  ): Evento => ({ minuto, lado, tipo, jugador: { id, nombre }, asistencia: null, entra: null });
  return {
    fuente: 'Highlightly',
    consultado: '2026-08-16T07:01:00Z',
    cronologia: {
      estado: 'disponible',
      faltanTarjetas: true,
      eventos: [
        evento('23', 'gol', 110, 'Punta 110'),
        evento('45+2', 'amarilla', 107, 'Medio 107'),
        evento('60', 'penalti', 110, 'Punta 110'),
        { ...evento('70', 'cambio', 111, 'Punta 111'), entra: { id: 120, nombre: 'Suplente 120' } },
        evento('80', 'propia', 204, 'Zaguero 204', 'visitante'),
      ],
    },
    alineaciones: {
      estado: 'disponible',
      local: { sistema: '5-3-2', titulares: once(100), banquillo: [jugador(120, 'Suplente 120')] },
      visitante: { sistema: null, titulares: once(200), banquillo: [] },
    },
  };
};

export const evolucion = (cambios: Partial<Evolucion> = {}): Evolucion => ({
  equipo: equipo('oviedo', 'Ejemplo Azul'),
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
      equipo: equipo('oviedo', 'Ejemplo Azul', 'https://ejemplo.test/a.png'),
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

export const consulta = (cambios: Partial<ChatConsulta> = {}): ChatConsulta => ({
  herramienta: 'cifras_equipo',
  parametros: { equipo: 'oviedo', ambito: 'casa' },
  titulo: 'Ejemplo Azul · cifras en casa',
  temporada: '2026-27',
  abierta: false,
  datos: [{ etiqueta: 'Goles a favor en casa', valor: '2 goles' }],
  origenes: [
    {
      fuente: 'football-data.co.uk',
      datosHasta: '2026-08-15',
      ultimaComprobacion: '2026-08-16T07:00:00Z',
      antiguo: false,
      aviso: null,
    },
  ],
  enlace: { texto: 'Página del Ejemplo Azul', ruta: '/oviedo' },
  articulo: null,
  ...cambios,
});

/** Un evento tal como llega por el flujo. */
export const evento = (nombre: string, datos: object): string =>
  `event: ${nombre}\ndata: ${JSON.stringify(datos)}\n\n`;

export const fin = (cambios: Partial<ChatFin> = {}): string =>
  evento('fin', { resultado: 'respondida', opciones: [], preguntas: [], modelo: 'ejemplo/modelo', ...cambios });
