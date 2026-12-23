import { PartidoJugado } from './api';
import { diaIso, diaSemana } from './formato';

export interface Grupo {
  clave: string;
  nombre: string;
  partidos: PartidoJugado[];
}

/** Por jornada si todos la tienen; si falta en alguno, por día de Madrid. Nunca se deduce. */
export function agrupar(partidos: PartidoJugado[]): Grupo[] {
  const porJornada = partidos.every((p) => p.jornada !== null);
  const grupos = new Map<string, Grupo>();
  for (const p of partidos) {
    const clave = porJornada ? String(p.jornada) : diaIso(p.inicio);
    const grupo = grupos.get(clave) ?? {
      clave,
      nombre: porJornada ? `Jornada ${clave}` : diaSemana(p.inicio),
      partidos: [],
    };
    grupo.partidos.push(p);
    grupos.set(clave, grupo);
  }
  return [...grupos.values()].sort((a, b) =>
    porJornada ? Number(a.clave) - Number(b.clave) : a.clave.localeCompare(b.clave),
  );
}
