// El titular y el texto de un partido, contados desde un equipo o en neutral.
import { LadoPartido } from './api';
import { num } from './formato';
import { resultado } from './partido';

const ARTICULO: Record<string, string> = { oviedo: 'El Oviedo', 'real-madrid': 'El Madrid' };

export function relato(local: LadoPartido, visitante: LadoPartido, equipoId: string | null) {
  const ganador =
    local.goles > visitante.goles ? local : local.goles < visitante.goles ? visitante : null;
  if (local.xg === null || visitante.xg === null) {
    return { titulo: ganador ? `Ganó ${ganador.equipo.nombre}` : 'Empate', texto: '' };
  }
  const parejas = Math.abs(local.xg - visitante.xg) < 0.15;

  if (equipoId === null) {
    const texto = `Ocasiones por valor de ${num(local.xg, 2)} goles para ${local.equipo.nombre} y ${num(visitante.xg, 2)} para ${visitante.equipo.nombre}.`;
    let titulo: string;
    if (!ganador) {
      const mas = local.xg > visitante.xg ? local : visitante;
      titulo = parejas
        ? 'Empate con ocasiones parejas'
        : `Empate, y ${mas.equipo.nombre} generó más`;
    } else {
      const otro = ganador === local ? visitante : local;
      const n = ganador.equipo.nombre;
      titulo = parejas
        ? `${n} ganó con ocasiones parejas`
        : ganador.xg! > otro.xg!
          ? `${n} ganó y generó más`
          : `${n} ganó generando menos`;
    }
    return { titulo, texto };
  }

  const yo = local.equipo.id === equipoId ? local : visitante;
  const rival = yo === local ? visitante : local;
  const dx = yo.xg! - rival.xg!;
  const r = resultado(yo.goles, rival.goles);
  const v = { V: 'Ganó', E: 'Empató', D: 'Perdió' }[r];
  const titulo = parejas
    ? `${v} con ocasiones parejas`
    : r === 'E' || (r === 'V') !== dx > 0
      ? `${v} generando ${dx > 0 ? 'más' : 'menos'}`
      : `${v} y generó ${dx > 0 ? 'más' : 'menos'}`;
  const tiros =
    yo.tiros === null
      ? ''
      : yo.goles
        ? ` Marcó ${yo.goles} con ${yo.tiros} tiros.`
        : ` Tiró ${yo.tiros} veces y no marcó.`;
  return {
    titulo,
    texto: `${ARTICULO[equipoId] ?? yo.equipo.nombre} tuvo ocasiones por valor de ${num(yo.xg, 2)} goles y su rival, de ${num(rival.xg, 2)}.${tiros}`,
  };
}
