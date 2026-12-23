// Cuentas pequeñas sobre un partido que comparten varias pantallas.
import { PartidoJugado } from './api';

export type Resultado = 'V' | 'E' | 'D';

export const RESULTADOS = { V: 'Victoria', E: 'Empate', D: 'Derrota' } as const;
export const PUNTOS = { V: 3, E: 1, D: 0 } as const;

export const resultado = (favor: number, contra: number): Resultado =>
  favor > contra ? 'V' : favor < contra ? 'D' : 'E';

/** El partido visto desde un equipo. */
export function visto(p: PartidoJugado, equipoId: string) {
  const casa = p.local.equipo.id === equipoId;
  const yo = casa ? p.local : p.visitante;
  const rival = casa ? p.visitante : p.local;
  return { casa, yo, rival, r: resultado(yo.goles, rival.goles) };
}

export const marcador = (p: PartidoJugado): string => `${p.local.goles}–${p.visitante.goles}`;

export const cruce = (p: PartidoJugado): string =>
  `${p.local.equipo.nombre} ${marcador(p)} ${p.visitante.equipo.nombre}`;

export const clave = (p: PartidoJugado): string => `${p.local.equipo.id}/${p.visitante.equipo.id}`;

/** Con dos apellidos se queda el nombre y el primer apellido. */
export function corto(nombre: string): string {
  const w = nombre.split(/\s+/);
  if (w.length < 3 || /^(de|del|la|van|der|ter|di|da|dos)$/i.test(w[1])) return nombre;
  return w[0].length < 3 || w[0].endsWith('.') ? w.slice(0, 3).join(' ') : w.slice(0, 2).join(' ');
}
