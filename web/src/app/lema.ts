import { FilaClasificacion, FichaEquipo } from './api';

const puntos = (n: number) => `${n} ${n === 1 ? 'punto' : 'puntos'}`;

/** La frase de la cabecera: solo hechos de la tabla, sin deducir reglas de ascenso. */
export function lema(f: FichaEquipo, tabla: FilaClasificacion[] | undefined): string {
  const base = `${f.liga === 'primera' ? 'Primera' : 'Segunda'}, ${puntos(f.total.puntos)} en ${f.total.jugados} ${f.total.jugados === 1 ? 'partido' : 'partidos'}.`;
  const yo = tabla?.find((x) => x.equipo.id === f.equipo.id);
  if (!tabla || !yo) return base;
  const en = (pos: number) => tabla.find((x) => x.posicion === pos);
  const frase = f.liga === 'primera' ? primera(yo, en(1), en(2)) : segunda(yo, en);
  return frase ? `${base} ${frase}.` : base;
}

function primera(yo: FilaClasificacion, lider?: FilaClasificacion, segundo?: FilaClasificacion) {
  if (yo.posicion === 1) {
    if (!segundo) return '';
    const d = yo.puntos - segundo.puntos;
    return d === 0 ? 'Igualado a puntos con el 2.º' : `Líder, con ${puntos(d)} más que el 2.º`;
  }
  if (!lider) return '';
  const d = lider.puntos - yo.puntos;
  return d === 0
    ? `Igualado a puntos con el ${lider.equipo.nombre}, que es líder`
    : `A ${d} del ${lider.equipo.nombre}, que es líder`;
}

function segunda(yo: FilaClasificacion, en: (pos: number) => FilaClasificacion | undefined) {
  if (yo.posicion <= 6) {
    const septimo = en(7);
    if (!septimo) return '';
    const d = yo.puntos - septimo.puntos;
    return d === 0
      ? 'Igualado a puntos con el 7.º'
      : `En el ${yo.posicion}.º puesto, con ${puntos(d)} más que el 7.º`;
  }
  if (yo.posicion >= 19) {
    const salvado = en(18);
    if (!salvado) return '';
    const d = salvado.puntos - yo.puntos;
    return d === 0 ? 'Igualado a puntos con el 18.º' : `A ${d} del 18.º`;
  }
  const sexto = en(6);
  const diecinueve = en(19);
  if (!sexto || !diecinueve) return '';
  const a = sexto.puntos - yo.puntos;
  const b = yo.puntos - diecinueve.puntos;
  const arriba = a === 0 ? 'Igualado a puntos con el 6.º puesto' : `A ${a} del 6.º puesto`;
  const abajo = b === 0 ? 'igualado a puntos con el 19.º' : `${b} por encima del 19.º`;
  return `${arriba} ${b === 0 ? 'e' : 'y'} ${abajo}`;
}
