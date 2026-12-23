import { FilaClasificacion } from './api';
import { dibujarCampo } from './campo-dibujo';
import { enElCampo } from './alineaciones';
import { detalleCompleto, equipo, ficha, partido } from './ejemplos';
import { agrupar } from './grupos';
import { lema } from './lema';
import { relato } from './relato';
import { lineas } from './cronologia';

describe('agrupar los partidos', () => {
  it('por jornada si todos la tienen, con los adelantados en su sitio', () => {
    const grupos = agrupar([
      partido('a', 'b', { jornada: 3 }),
      partido('c', 'd', { jornada: 2, inicio: '2026-08-22T17:00:00Z' }),
    ]);

    expect(grupos.map((g) => g.nombre)).toEqual(['Jornada 2', 'Jornada 3']);
  });

  it('por día de Madrid si falta la jornada en alguno', () => {
    const grupos = agrupar([
      partido('a', 'b', { jornada: 1, inicio: '2026-08-15T17:00:00Z' }),
      partido('c', 'd', { jornada: null, inicio: '2026-08-15T22:30:00Z' }),
    ]);

    expect(grupos.map((g) => g.clave)).toEqual(['2026-08-15', '2026-08-16']);
  });
});

describe('el campo', () => {
  const temporada = (n: number) =>
    Array.from({ length: n }, (_, i) => partido('oviedo', `rival-${i}`));

  it.each([1, 21, 42])('con %i partidos, en móvil y en escritorio, no sale ningún NaN', (n) => {
    for (const ancho of [375, 1280]) {
      const d = dibujarCampo(temporada(n), 'oviedo', ancho, 900);

      expect(d.jugadas).toHaveLength(n);
      expect(JSON.stringify(d)).not.toMatch(/NaN|null|Infinity/);
    }
  });

  it('en móvil reparte en 5, 6 o 7 columnas y crece con las filas', () => {
    const columnas = (n: number) =>
      new Set(dibujarCampo(temporada(n), 'oviedo', 375, 900).jugadas.map((j) => j.u)).size;

    expect([columnas(20), columnas(21), columnas(42)]).toEqual([5, 6, 7]);
    expect(dibujarCampo(temporada(19), 'oviedo', 375, 900).h).toBe(430);
    expect(dibujarCampo(temporada(42), 'oviedo', 375, 900).h).toBe(550);
  });

  it.each([1, 19, 20, 21, 30, 31, 42])(
    'a 375 px, con %i partidos, las zonas de toque miden 44 px y no se pisan',
    (n) => {
      const zonas = dibujarCampo(temporada(n), 'oviedo', 375, 900).jugadas.map((j) => j.toque);

      for (const [i, a] of zonas.entries()) {
        expect(a.w).toBeGreaterThanOrEqual(43.9);
        for (const b of zonas.slice(i + 1)) {
          const ancho = Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x);
          const alto = Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y);
          expect(Math.min(ancho, alto)).toBeLessThan(0.1);
        }
      }
    },
  );

  it('un partido sin xG no pinta barra', () => {
    const d = dibujarCampo([partido('oviedo', 'b', {}, [1, 0], [null, null])], 'oviedo', 1280, 900);

    expect(d.jugadas[0].alto).toBeNull();
  });
});

describe('el lema', () => {
  /** 22 equipos con 3 puntos menos cada puesto; el nuestro, en `posicion` con `puntos`. */
  const tabla = (id: string, posicion: number, puntos: number): FilaClasificacion[] =>
    Array.from({ length: 22 }, (_, i) => ({
      posicion: i + 1,
      equipo: i + 1 === posicion ? equipo(id, 'Yo') : equipo(`e${i + 1}`, `Equipo ${i + 1}`),
      jugados: 19,
      puntos: i + 1 === posicion ? puntos : 70 - 3 * i,
      golesFavor: 0,
      golesContra: 0,
      diferencia: 0,
      desempatePendiente: false,
    }));
  const frase = (liga: 'primera' | 'segunda', posicion: number, puntos: number) => {
    const id = liga === 'primera' ? 'real-madrid' : 'oviedo';
    const f = ficha({
      equipo: equipo(id, 'Yo'),
      liga,
      total: { ...ficha().total, puntos, jugados: 19 },
    });
    return lema(f, tabla(id, posicion, puntos));
  };

  it.each([
    [
      'segunda',
      10,
      43,
      'Segunda, 43 puntos en 19 partidos. A 12 del 6.º puesto y 27 por encima del 19.º.',
    ],
    ['segunda', 3, 64, 'En el 3.º puesto, con 12 puntos más que el 7.º.'],
    ['segunda', 6, 52, 'Igualado a puntos con el 7.º.'],
    ['segunda', 20, 10, 'A 9 del 18.º.'],
    ['segunda', 7, 55, 'Igualado a puntos con el 6.º puesto y 39 por encima del 19.º.'],
    ['primera', 2, 67, 'A 3 del Equipo 1, que es líder.'],
    ['primera', 2, 70, 'Igualado a puntos con el Equipo 1, que es líder.'],
    ['primera', 1, 70, 'Líder, con 3 puntos más que el 2.º.'],
  ] as const)('%s, %i.º con %i puntos', (liga, posicion, puntos, esperado) => {
    expect(frase(liga, posicion, puntos)).toContain(esperado);
  });

  it('sin tabla se queda en los hechos del equipo', () => {
    expect(lema(ficha(), undefined)).toBe('Segunda, 3 puntos en 1 partido.');
  });
});

describe('el relato', () => {
  const de = (
    goles: [number, number],
    xg: [number | null, number | null],
    equipoId: string | null,
  ) => {
    const p = partido('oviedo', 'b', {}, goles, xg);
    return relato(p.local, p.visitante, equipoId).titulo;
  };

  it('en neutral y desde un equipo', () => {
    expect(de([1, 0], [1, 1.1], null)).toBe('Equipo oviedo ganó con ocasiones parejas');
    expect(de([1, 0], [0.5, 2], null)).toBe('Equipo oviedo ganó generando menos');
    expect(de([1, 1], [0.5, 2], null)).toBe('Empate, y Equipo b generó más');
    expect(de([0, 1], [2, 0.5], 'oviedo')).toBe('Perdió generando más');
    expect(de([1, 1], [null, 1], 'oviedo')).toBe('Empate');
    expect(de([0, 1], [null, 1], null)).toBe('Ganó Equipo b');
  });
});

describe('cronología y alineaciones', () => {
  it('pone el descanso al final si no hubo nada en la segunda parte', () => {
    const [gol] = detalleCompleto().cronologia.eventos;

    expect(lineas([gol], 'Descanso 1–0').final).toBe('Descanso 1–0');
    expect(lineas(detalleCompleto().cronologia.eventos, 'Descanso').filas[2].descanso).toBe(
      'Descanso',
    );
  });

  it('en móvil, en las líneas de 5 va solo el apellido', () => {
    const local = detalleCompleto().alineaciones.local!;
    local.titulares[1][0].nombre = 'Ana Luisa Prueba Inventada';

    expect(enElCampo(local, 0, true, [])[1].nombre).toBe('Luisa');
    expect(enElCampo(local, 0, false, [])[1].nombre).toBe('Ana Luisa');
  });

  it('dos jugadores sin id no son la misma persona', () => {
    const local = detalleCompleto().alineaciones.local!;
    local.titulares[0][0].id = null;
    const [gol] = detalleCompleto().cronologia.eventos;

    expect(
      enElCampo(local, 0, false, [{ ...gol, jugador: { id: null, nombre: 'X' } }])[0].goles,
    ).toBe(0);
  });

  it('a quien marca cuatro le pinta tres balones y dice cuatro', () => {
    const local = detalleCompleto().alineaciones.local!;
    const [gol] = detalleCompleto().cronologia.eventos;
    const portero = local.titulares[0][0];
    const goles = Array.from({ length: 4 }, () => ({
      ...gol,
      jugador: { id: portero.id, nombre: portero.nombre },
    }));

    const [primero] = enElCampo(local, 0, false, goles);

    expect(primero.balones).toHaveLength(3);
    expect(primero.goles).toBe(4);
  });
});
