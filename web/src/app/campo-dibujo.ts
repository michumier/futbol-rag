// La geometría del campo de la maqueta. No sabe nada de Angular ni del DOM.
import { PartidoJugado } from './api';
import { num } from './formato';
import { cruce, visto } from './partido';

export function dibujarCampo(
  partidos: PartidoJugado[],
  equipoId: string,
  w: number,
  alturaVentana: number,
) {
  const n = partidos.length;
  const mv = w < 700;
  const columnas = n <= 20 ? 5 : n <= 30 ? 6 : 7;
  const filas = Math.ceil(n / columnas);
  const h = mv
    ? 430 + 60 * Math.max(0, filas - 4)
    : Math.max(400, Math.min(600, w * 0.41, alturaVentana * 0.6));
  const top = h * (mv ? 0.3 : 0.32);
  const bot = h - 14;
  const cx = w / 2;
  const wt = w * (mv ? 0.8 : 0.6);
  const wb = w * (mv ? 1.12 : 1.02);

  /** De coordenadas del césped (0 a 1) a la pantalla, con perspectiva. */
  const P = (u: number, v: number): [number, number] => {
    const q = v * v * 0.35 + v * 0.65;
    return [cx + (u - 0.5) * (wt + (wb - wt) * q), top + (bot - top) * q];
  };
  const pt = (u: number, v: number) =>
    P(u, v)
      .map((x) => x.toFixed(1))
      .join(' ');
  const poli = (puntos: [number, number][]) => puntos.map((q) => pt(...q)).join(' ');
  const area = (a: number, b: number, c: number, d: number) =>
    poli([
      [a, c],
      [b, c],
      [b, d],
      [a, d],
    ]);

  const publico: { x: number; y: number; color: string }[] = [];
  for (let r = 0; r < 4; r++) {
    for (let i = 0; i < w / 11; i++) {
      if ((i * 7 + r * 13) % 5 < 3) {
        publico.push({
          x: i * 11 + r * 4,
          y: top - h * 0.11 + r * h * 0.026 - Math.sin(((i * 11) / w) * Math.PI) * h * 0.022,
          color: (i * 3 + r) % 4 ? 'var(--f)' : 'var(--ac)',
        });
      }
    }
  }

  const [ex, ey] = P(0.5, 0.48);
  const rx = P(0.58, 0.48)[0] - ex;

  // En móvil no se estrechan más a partir de 20 partidos: hay más filas, no más columnas finas.
  const cel = (wb / (mv ? Math.min(n, 20) : n)) * 0.42;
  const esc = mv ? 430 * 0.052 : h * 0.07;

  // En móvil las columnas se abren lo justo para que cada una mida al menos 44 px (en la fila de
  // arriba, la más estrecha), sin salirse del césped.
  const anchoFila = (v: number) => P(1, v)[0] - P(0, v)[0];
  const vFila = (fila: number) => (filas === 1 ? 0.5 : 0.12 + fila * (0.76 / (filas - 1)));
  const abertura = Math.min(0.9, Math.max(0.66, (44 * (columnas - 1)) / anchoFila(vFila(0))));
  const paso = abertura / (columnas - 1);

  const jugadas = partidos
    .map((p, i) => {
      const { casa, yo, rival } = visto(p, equipoId);
      let u: number;
      let v: number;
      if (mv) {
        u = 0.5 - abertura / 2 + (i % columnas) * paso;
        v = vFila(Math.floor(i / columnas));
      } else {
        // En casa en la banda de abajo, fuera en la de arriba.
        u = n === 1 ? 0.5 : 0.055 + (i / (n - 1)) * 0.89;
        v = casa ? 0.84 : 0.34;
      }
      const [x, y] = P(u, v);
      const z = 0.72 + v * 0.36;
      const a = Math.min(13, cel * 0.6) * z * (mv ? 1.25 : 1);
      const alto = yo.xg === null ? null : Math.max(3, yo.xg * esc * z);
      const goles = yo.goles * esc * z;
      const br = Math.max(6.5, a * 0.8);
      const yb = y - goles - br * 0.4;
      const tope = Math.max(alto ?? 0, goles);
      let toque = { x: x - a * 1.5, y: y - tope - 20, w: a * 3, h: tope + 30 };
      if (mv) {
        // Una columna entera de ancho y sin invadir la fila de arriba.
        const fila = Math.floor(i / columnas);
        const techo = fila ? P(0.5, vFila(fila - 1))[1] + 10 : 0;
        const arriba = Math.max(techo, y - Math.max(tope + 20, 34));
        const ancho = paso * anchoFila(v);
        toque = { x: x - ancho / 2, y: arriba, w: ancho, h: y + 10 - arriba };
      }
      return {
        i,
        u,
        v,
        x,
        y,
        a,
        br,
        yb,
        alto,
        rival: rival.equipo.id,
        toque,
        pico: `M${x} ${y - goles - br * 0.85}l${br * 0.42} ${br * 0.31}-${br * 0.16} ${br * 0.5}h-${br * 0.52}l-${br * 0.16}-${br * 0.5}z`,
        texto: `${cruce(p)}. ${yo.xg === null ? 'Sin dato de xG' : `${num(yo.xg, 2)} goles esperados`}`,
      };
    })
    // Primero las de arriba, para que las de delante las tapen.
    .sort((a, b) => a.v - b.v);

  let rotulos: { x: number; y: number; texto: string }[] = [];
  if (!mv) {
    const [ax, ay] = P(0.03, 0.17);
    const [bx, by] = P(0.03, 0.94);
    rotulos = [
      { x: ax + 8, y: ay - 2, texto: 'Fuera' },
      { x: bx + 14, y: by - 6, texto: 'En casa' },
    ];
  }

  return {
    w,
    h,
    vista: `0 0 ${w} ${h}`,
    grada: `M0 ${top - h * 0.13}Q${cx} ${top - h * 0.2} ${w} ${top - h * 0.13}V${top + 8}H0Z`,
    publico,
    franjas: Array.from({ length: 10 }, (_, i) => ({
      puntos: area(i / 10, (i + 1) / 10, 0, 1),
      color: `var(--c${(i % 2) + 1})`,
    })),
    lineas: [
      area(0.02, 0.98, 0.04, 0.95),
      area(0.02, 0.16, 0.24, 0.75),
      area(0.98, 0.84, 0.24, 0.75),
    ],
    medio: `M${pt(0.5, 0.04)}L${pt(0.5, 0.95)}`,
    circulo: { x: ex, y: ey, rx, ry: rx * (mv ? 0.75 : 0.36) },
    jugadas,
    rotulos,
  };
}
