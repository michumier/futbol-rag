import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { App } from './app';
import { routes } from './app.routes';
import {
  clasificacion,
  consulta,
  datos,
  detalleCompleto,
  equipo,
  evento,
  evolucion,
  ficha,
  fichaPartido,
  fin,
  lista,
  partido,
} from './ejemplos';

const FALLA = Symbol('falla');
/** Se pide pero no se contesta: la pantalla se queda cargando. */
const PENDIENTE = Symbol('pendiente');
type Respuestas = Record<string, object | typeof FALLA | typeof PENDIENTE>;

const PARTIDOS = [
  partido('oviedo', 'ejemplo-b', { jornada: 1 }),
  partido('ejemplo-c', 'oviedo', { jornada: 2, inicio: '2026-08-22T17:30:00Z' }, [0, 3]),
];

const respuestas = (cambios: Respuestas = {}): Respuestas => ({
  '/api/estado': { baseDatos: true, pgvector: '0.8', chat: true },
  '/api/equipos/oviedo': ficha(),
  '/api/equipos/real-madrid': ficha({
    equipo: equipo('real-madrid', 'Ejemplo Blanco'),
    liga: 'primera',
  }),
  '/api/equipos/oviedo/partidos': lista(PARTIDOS),
  '/api/equipos/real-madrid/partidos': lista([], 'primera'),
  '/api/equipos/oviedo/evolucion': evolucion(),
  '/api/equipos/real-madrid/evolucion': evolucion({ liga: 'primera', puntos: [] }),
  '/api/clasificacion/segunda': clasificacion('segunda'),
  '/api/clasificacion/primera': clasificacion('primera'),
  '/api/clasificacion/segunda/partidos': lista(PARTIDOS),
  '/api/clasificacion/primera/partidos': lista([], 'primera'),
  '/api/partidos/oviedo/ejemplo-b': fichaPartido(),
  '/api/partidos/ejemplo-c/oviedo': fichaPartido('ejemplo-c', 'oviedo', {
    detalle: detalleCompleto(),
  }),
  ...cambios,
});

describe('App', () => {
  let http: HttpTestingController;

  beforeAll(() => {
    // jsdom no siempre trae los métodos de <dialog>.
    HTMLDialogElement.prototype.showModal ??= function (this: HTMLDialogElement) {
      this.open = true;
    };
    HTMLDialogElement.prototype.close ??= function (this: HTMLDialogElement) {
      this.open = false;
    };
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes, withComponentInputBinding()),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function abrir(url: string, cambios: Respuestas = {}) {
    const fixture = TestBed.createComponent(App);
    const router = TestBed.inject(Router);
    const todas = respuestas(cambios);
    const raiz = fixture.nativeElement as HTMLElement;

    /** Contesta lo que se vaya pidiendo hasta que no quede nada. */
    async function contestar() {
      for (let vuelta = 0; vuelta < 6; vuelta++) {
        await new Promise((listo) => setTimeout(listo));
        fixture.detectChanges();
        for (const peticion of http.match(() => true)) {
          if (peticion.cancelled || todas[peticion.request.url] === PENDIENTE) continue;
          const cuerpo = todas[peticion.request.url];
          if (cuerpo === FALLA) {
            peticion.flush(
              { detail: 'La base de datos no responde' },
              { status: 503, statusText: 'Service Unavailable' },
            );
          } else {
            expect(cuerpo, peticion.request.url).toBeDefined();
            peticion.flush(cuerpo as object);
          }
        }
      }
      fixture.detectChanges();
    }

    // Como al arrancar de verdad: el router escucha «atrás».
    router.setUpLocationChangeListener();
    await router.navigateByUrl(url);
    await contestar();

    const uno = (s: string) => raiz.querySelector(s) as HTMLElement;
    const todos = (s: string) => [...raiz.querySelectorAll<HTMLElement>(s)];
    const texto = () => (raiz.textContent ?? '').replace(/\s+/g, ' ');
    const pulsar = async (el: HTMLElement) => {
      el.click();
      await contestar();
    };
    return { fixture, router, raiz, uno, todos, texto, pulsar, contestar };
  }

  it('la raíz lleva al Oviedo, con sus colores y el menú marcado', async () => {
    const { router, uno, texto, todos } = await abrir('/');

    expect(router.url).toBe('/oviedo');
    expect(document.documentElement.dataset['eq']).toBe('oviedo');
    expect(uno('[aria-current=page]').textContent?.trim()).toBe('Oviedo');
    expect(texto()).toContain('Segunda, 3 puntos en 1 partido.');
    expect(todos('.buf a')).toHaveLength(2);
    expect(todos('.par')).toHaveLength(2);
    expect(texto()).toContain('Partido 2 de 2');
    expect(texto()).toContain('Falta el dato de xG');
    expect(texto()).toContain('No se conoce el próximo partido');
  });

  it('el ratón no descubre partidos que aún no están pintados', async () => {
    const { uno, texto, contestar } = await abrir('/oviedo');
    const rango = uno('input[type=range]') as HTMLInputElement;
    rango.value = '1';
    rango.dispatchEvent(new Event('input'));
    await contestar();
    const segundo = uno('.par[data-i="1"]');
    const encima = new MouseEvent('pointerenter') as PointerEvent;
    Object.defineProperty(encima, 'pointerType', { value: 'mouse' });
    segundo.dispatchEvent(encima);
    await contestar();

    expect(texto()).toContain('Partido 1 de 2');
    expect(segundo.classList).toContain('off');
  });

  it('cambia de equipo sin dejar el círculo de color puesto', async () => {
    const { router, uno, pulsar, texto } = await abrir('/oviedo');

    await pulsar(uno('.sel a[href="/real-madrid"]'));

    expect(router.url).toBe('/real-madrid');
    expect(document.documentElement.dataset['eq']).toBe('real-madrid');
    expect(uno('#tinta').getAttribute('style')).toBeFalsy();
    expect(texto()).toContain('Todavía no ha jugado');
  });

  it.each([
    ['/oviedo', ['Cargando la ficha', 'Cargando los partidos', 'Cargando la evolución']],
    ['/liga/segunda', ['Cargando la clasificación', 'Cargando los partidos']],
    ['/comparador', ['Cargando las cifras del Oviedo', 'Cargando las cifras del Madrid']],
    ['/oviedo/partido/oviedo/ejemplo-b', ['Cargando el partido']],
  ])('%s dice que está cargando', async (url, textos) => {
    const fixture = TestBed.createComponent(App);
    await TestBed.inject(Router).navigateByUrl(url);
    fixture.detectChanges();
    const texto = (fixture.nativeElement as HTMLElement).textContent;

    for (const t of textos) expect(texto).toContain(t);
  });

  it('enseña cada error por separado, con Reintentar', async () => {
    const { texto, uno } = await abrir('/oviedo', {
      '/api/equipos/oviedo': FALLA,
      '/api/equipos/oviedo/evolucion': FALLA,
    });

    expect(texto()).toContain('No se ha podido cargar la ficha del equipo');
    expect(texto()).toContain('No se ha podido cargar la evolución');
    expect(texto()).toContain('Reintentar');
    expect(uno('.buf a')).toBeTruthy();
  });

  it.each([
    ['/liga/segunda', '/api/clasificacion/segunda/partidos', 'No se ha podido cargar los partidos'],
    ['/comparador', '/api/equipos/oviedo', 'No se ha podido cargar las cifras del Oviedo'],
    [
      '/oviedo/partido/oviedo/ejemplo-b',
      '/api/partidos/oviedo/ejemplo-b',
      'No se ha podido cargar el partido',
    ],
  ])('%s avisa si falla', async (url, peticion, aviso) => {
    const { texto } = await abrir(url, { [peticion]: FALLA });

    expect(texto()).toContain(aviso);
    expect(texto()).toContain('La base de datos no responde');
  });

  it('no enseña ceros si todavía no hay datos', async () => {
    const sin = datos({ datosHasta: null, antiguo: true });
    const { texto, raiz } = await abrir('/oviedo', {
      '/api/equipos/oviedo': ficha({ datos: sin, posicion: null }),
      '/api/equipos/oviedo/partidos': { ...lista([]), datos: sin },
      '/api/equipos/oviedo/evolucion': evolucion({ datos: sin, puntos: [] }),
    });

    expect(texto()).toContain('Todavía no hay datos');
    expect(texto()).toContain('Dato antiguo');
    expect(raiz.querySelector('.cifras')).toBeNull();
    expect(raiz.querySelector('table')).toBeNull();
  });

  it('la liga vacía lo dice', async () => {
    const { texto } = await abrir('/liga/primera');

    expect(texto()).toContain('Todavía no se ha jugado ningún partido');
    expect(document.documentElement.dataset['eq']).toBe('real-madrid');
  });

  it('el comparador avisa y pone rayas, no ceros, sin partidos', async () => {
    const total = { ...ficha().total, jugados: 0, xgFavor: null };
    const { texto, todos } = await abrir('/comparador', {
      '/api/equipos/oviedo': ficha({ total }),
      '/api/equipos/real-madrid': ficha({ total }),
    });

    expect(texto()).toContain('no quién es mejor');
    expect(todos('.cmp i')).toHaveLength(0);
    expect(texto()).toContain('Oviedo: —');
  });

  it('una dirección que no existe, o una liga inventada, lo dice', async () => {
    const { texto, router, contestar } = await abrir('/liga/tercera');
    expect(texto()).toContain('Esta página no existe');

    await router.navigateByUrl('/nada');
    await contestar();
    expect(texto()).toContain('Esta página no existe');
  });

  it('abre la ficha desde la bufanda, pasa al siguiente y la cierra', async () => {
    const { router, uno, texto, pulsar, contestar } = await abrir('/oviedo');

    await pulsar(uno('.buf a'));
    expect(router.url).toBe('/oviedo/partido/oviedo/ejemplo-b');
    expect((uno('dialog') as HTMLDialogElement).open).toBe(true);
    expect(texto()).toContain('Partido 1 de 2');
    expect(texto()).toContain('Ganó y generó más');
    expect(texto()).toContain('El Oviedo tuvo ocasiones por valor de 1,50 goles');
    expect(texto()).toContain('Todavía no tenemos el minuto a minuto');
    expect(texto()).toContain('La fuente no trae bien las alineaciones');
    expect((uno('[aria-label="Partido anterior"]') as HTMLButtonElement).disabled).toBe(true);

    await pulsar(uno('[aria-label="Partido siguiente"]'));
    expect(router.url).toBe('/oviedo/partido/ejemplo-c/oviedo');
    expect(texto()).toContain('Partido 2 de 2');
    expect(document.activeElement).toBe(uno('dialog .x'));

    await pulsar(uno('dialog .x'));
    await contestar();
    expect(TestBed.inject(Location).path()).toBe('/oviedo');
    expect(uno('dialog')).toBeNull();
  });

  it('por dirección directa cierra hacia la página padre', async () => {
    const { router, uno, pulsar } = await abrir('/oviedo/partido/oviedo/ejemplo-b');

    await pulsar(uno('dialog .x'));

    expect(router.url).toBe('/oviedo');
    expect(uno('dialog')).toBeNull();
  });

  it('pinta goles, cronología y alineaciones', async () => {
    const { uno, todos, texto } = await abrir('/oviedo/partido/ejemplo-c/oviedo');

    expect(uno('.fg').textContent).toContain('Punta 110 23′, 60′ (p)');
    expect(todos('.cr li.gl')).toHaveLength(3);
    expect(
      todos('.cr li')
        .map((li) => li.textContent?.trim())
        .join('|'),
    ).toContain('Descanso');
    expect(texto()).toContain('Entra Suplente 120');
    expect(texto()).toContain('no trae todas las tarjetas');
    expect(texto()).toContain('consultado el 16 ago 2026');
    expect(todos('.cp .ju')).toHaveLength(22);
  });

  it('con cuatro goles se ve «×4» y se lee el número', async () => {
    const detalle = detalleCompleto();
    const gol = detalle.cronologia.eventos[0];
    detalle.cronologia.eventos = [gol, gol, gol, gol];
    const { todos } = await abrir('/oviedo/partido/ejemplo-c/oviedo', {
      '/api/partidos/ejemplo-c/oviedo': fichaPartido('ejemplo-c', 'oviedo', { detalle }),
    });
    const jugador = todos('.cp .ju').find((j) => j.textContent?.includes('×4'))!;

    expect(jugador.querySelectorAll('svg')).toHaveLength(3);
    expect(jugador.querySelector('.oculto')?.textContent).toContain('4 goles');
  });

  it('desde la liga la ficha es neutral', async () => {
    const { uno, texto, todos } = await abrir('/liga/segunda/partido/oviedo/ejemplo-b');

    expect(uno('.fc h2').textContent).toContain('Equipo oviedo ganó y generó más');
    expect(texto()).toContain('Ocasiones por valor de 1,50 goles para Equipo oviedo y 0,80');
    expect(texto()).toContain('Jornada 1');
    expect(texto()).toContain('3.º → 5.º');
    expect(todos('.mdd > section')).toHaveLength(3);
  });

  it('la liga se abre en el último partido y recuerda el grupo elegido', async () => {
    const { router, uno, todos, texto, pulsar } = await abrir('/liga/segunda');
    expect(uno('select').textContent).toContain('Jornada 2');
    expect(todos('.partidos a')).toHaveLength(1);
    expect(texto()).toContain('0–3');

    await pulsar(uno('.elige [aria-label=Anterior]'));
    expect(router.url).toBe('/liga/segunda?ver=1');
    expect(texto()).toContain('2–1');

    await pulsar(uno('.partidos a'));
    expect(router.url).toBe('/liga/segunda/partido/oviedo/ejemplo-b?ver=1');
  });

  const teclear = (el: HTMLElement, key: string, mas: KeyboardEventInit = {}) =>
    el.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, ...mas }));

  it('el globo se abre con foco de teclado, no con el que devuelve la ficha', async () => {
    const { uno, pulsar, contestar } = await abrir('/oviedo');
    const franja = uno('.buf a');
    // jsdom no sabe si el foco es de teclado: se le dice que sí.
    const original = franja.matches.bind(franja);
    franja.matches = ((s: string) =>
      s === ':focus-visible' || original(s)) as typeof franja.matches;

    franja.focus();
    await contestar();
    expect(uno('#globo').classList).toContain('ver');

    await pulsar(franja);
    await pulsar(uno('dialog .x'));
    await contestar();

    expect(uno('dialog')).toBeNull();
    expect(document.activeElement).toBe(franja);
    expect(uno('#globo').classList).not.toContain('ver');
  });

  it('el globo no se abre con el foco que deja el ratón', async () => {
    const { uno, contestar } = await abrir('/oviedo');
    const franja = uno('.buf a');
    const original = franja.matches.bind(franja);
    franja.matches = ((s: string) =>
      s === ':focus-visible' ? false : original(s)) as typeof franja.matches;

    franja.focus();
    await contestar();

    expect(uno('#globo').classList).not.toContain('ver');
  });

  it('el error de un partido no se enseña mientras carga otro', async () => {
    const { texto, uno, pulsar } = await abrir('/oviedo/partido/oviedo/ejemplo-b', {
      '/api/partidos/oviedo/ejemplo-b': FALLA,
      '/api/partidos/ejemplo-c/oviedo': PENDIENTE,
    });
    expect(texto()).toContain('No se ha podido cargar el partido');

    await pulsar(uno('[aria-label="Partido siguiente"]'));

    expect(texto()).toContain('Cargando el partido');
    expect(texto()).not.toContain('No se ha podido');
  });

  it('el error de una liga no se enseña mientras carga la otra', async () => {
    const { texto, router, contestar } = await abrir('/liga/segunda', {
      '/api/clasificacion/segunda/partidos': FALLA,
      '/api/clasificacion/primera/partidos': PENDIENTE,
    });
    expect(texto()).toContain('No se ha podido cargar los partidos');

    await router.navigateByUrl('/liga/primera');
    await contestar();

    expect(texto()).toContain('Cargando los partidos');
    expect(texto()).not.toContain('No se ha podido');
  });

  it('Escape cierra la ficha y las flechas cambian de partido, salvo con modificadores', async () => {
    const { router, uno, contestar } = await abrir('/oviedo/partido/oviedo/ejemplo-b');

    for (const mas of [
      { altKey: true },
      { ctrlKey: true },
      { metaKey: true },
      { shiftKey: true },
    ]) {
      teclear(uno('dialog'), 'ArrowRight', mas);
      await contestar();
      expect(router.url).toBe('/oviedo/partido/oviedo/ejemplo-b');
    }
    teclear(uno('dialog'), 'ArrowRight');
    await contestar();
    expect(router.url).toBe('/oviedo/partido/ejemplo-c/oviedo');
    teclear(uno('dialog'), 'ArrowLeft');
    await contestar();
    expect(router.url).toBe('/oviedo/partido/oviedo/ejemplo-b');

    const escape = new Event('cancel', { cancelable: true });
    uno('dialog').dispatchEvent(escape);
    await contestar();
    expect(escape.defaultPrevented).toBe(true);
    expect(router.url).toBe('/oviedo');
    expect(uno('dialog')).toBeNull();
  });

  it('en el extremo de la liga el foco pasa al selector', async () => {
    const { uno, pulsar } = await abrir('/liga/segunda');
    const anterior = uno('.elige [aria-label=Anterior]');
    anterior.focus();

    await pulsar(anterior);

    expect((anterior as HTMLButtonElement).disabled).toBe(true);
    expect(document.activeElement).toBe(uno('select'));
  });

  it.each([
    [{ golesFavor: 2, xgFavor: 1.96, xgContra: 1 }, 'Marca lo esperado'],
    [{ golesFavor: 2, xgFavor: 1.5, xgContra: 1 }, 'Marca 0,5 goles más de lo esperado'],
  ])('el titular de goles frente a xG: %o', async (cambios, titular) => {
    const { texto } = await abrir('/oviedo', {
      '/api/equipos/oviedo': ficha({ total: { ...ficha().total, ...cambios } }),
    });

    expect(texto()).toContain(titular);
  });

  it('sin partidos no hay titular de goles frente a xG', async () => {
    const total = { ...ficha().total, jugados: 0, golesFavor: 0, xgFavor: 0, xgContra: 0 };
    const { texto } = await abrir('/oviedo', { '/api/equipos/oviedo': ficha({ total }) });

    expect(texto()).not.toContain('de lo esperado');
    expect(texto()).not.toContain('Marca lo esperado');
  });

  it('la gráfica de evolución se pinta con un solo punto', async () => {
    const { uno } = await abrir('/oviedo');

    expect(uno('.evd')).toBeTruthy();
    expect(uno('.evz').innerHTML).not.toContain('NaN');
    expect(uno('.evz svg').getAttribute('aria-label')).toContain('empieza 1.º y va 1.º');
  });

  it('al mover el puntero por la gráfica cambia el día que se lee', async () => {
    const { uno, contestar } = await abrir('/oviedo', {
      '/api/equipos/oviedo/evolucion': evolucion({
        puntos: [
          { fecha: '2026-08-15', posicion: 9, jugados: 1, puntos: 1 },
          { fecha: '2026-08-22', posicion: 4, jugados: 2, puntos: 4 },
        ],
      }),
    });
    const zona = uno('.evz');
    zona.getBoundingClientRect = () => ({ left: 0, width: 200 }) as DOMRect;
    expect(uno('.evl').textContent).toContain('22 ago 2026');

    zona.dispatchEvent(new MouseEvent('pointermove', { clientX: 10 }));
    await contestar();
    expect(uno('.evl').textContent).toContain('15 ago 2026');
    expect(uno('.evl').textContent).toContain('9.º');

    zona.dispatchEvent(new MouseEvent('pointerleave'));
    await contestar();
    expect(uno('.evl').textContent).toContain('22 ago 2026');
  });

  it('el chat está en las páginas de equipo, liga y comparador, con sus ejemplos', async () => {
    const { router, uno, todos, contestar } = await abrir('/oviedo');
    const ejemplos = () => todos('.sug button').map((b) => b.textContent);
    expect(uno('.fin h2').textContent).toBe('Lo siguiente');
    expect(ejemplos()).toContain('¿Por qué casi desaparece el Oviedo en 2003?');
    expect(uno('.flota')).not.toBeNull();

    await router.navigateByUrl('/real-madrid');
    await contestar();
    expect(ejemplos()).toContain('¿Cuándo se inauguró el Bernabéu?');

    for (const url of ['/liga/segunda', '/comparador']) {
      await router.navigateByUrl(url);
      await contestar();
      expect(ejemplos()).toContain('¿Cómo va el Oviedo comparado con el Madrid?');
    }
  });

  it('el enlace del chat abre la ficha encima y al cerrarla se vuelve', async () => {
    const enlace = { texto: 'Ver el partido', ruta: '/oviedo/partido/oviedo/ejemplo-b' };
    const flujo = evento('fuentes', { consultas: [consulta({ enlace })] }) + fin();
    vi.stubGlobal('fetch', async () => new Response(flujo));
    try {
      const { router, uno, pulsar, contestar } = await abrir('/oviedo');
      await pulsar(uno('.sug button'));
      await pulsar(uno('.el .ir'));
      expect(router.url).toBe(enlace.ruta);
      expect(TestBed.inject(Location).getState()).toMatchObject({ panel: true });
      await pulsar(uno('dialog .x'));
      expect(router.url).toBe('/oviedo');
      // La conversación sigue ahí, y también en otra página.
      await router.navigateByUrl('/comparador');
      await contestar();
      expect(uno('.yo').textContent).toContain('goles');
    } finally {
      vi.unstubAllGlobals();
    }
  });

  describe('con el círculo de color animándose', () => {
    beforeEach(() =>
      vi.stubGlobal('matchMedia', () => ({
        matches: false,
        addEventListener: () => undefined,
        removeEventListener: () => undefined,
      })),
    );
    afterEach(() => vi.unstubAllGlobals());

    /** Animaciones de mentira en #tinta: se acaban cuando el test lo dice. */
    function animar(tinta: HTMLElement) {
      const vivas: { acabar: () => void; cancel: () => void }[] = [];
      const hechas: unknown[] = [];
      tinta.animate = ((fotogramas: unknown) => {
        hechas.push(fotogramas);
        let acabar!: () => void;
        let cortar!: (e: Error) => void;
        const finished = new Promise<void>((bien, mal) => {
          acabar = bien;
          cortar = mal;
        });
        finished.catch(() => undefined);
        const animacion = {
          finished,
          acabar,
          cancel: () => {
            vivas.splice(vivas.indexOf(animacion), 1);
            cortar(new Error('cancelada'));
          },
        };
        vivas.push(animacion);
        return animacion;
      }) as unknown as HTMLElement['animate'];
      tinta.getAnimations = () => [...vivas] as unknown as Animation[];
      return { vivas, hechas };
    }

    it('crece, cambia de página, se desvanece y se quita', async () => {
      const { router, uno, contestar } = await abrir('/oviedo');
      const { vivas, hechas } = animar(uno('#tinta'));

      uno('.sel a[href="/real-madrid"]').click();
      await contestar();
      expect(router.url).toBe('/oviedo');
      expect(vivas).toHaveLength(1);

      vivas[0].acabar();
      await contestar();
      expect(router.url).toBe('/real-madrid');
      vivas.at(-1)!.acabar();
      await contestar();

      expect(hechas).toHaveLength(2);
      expect(vivas).toHaveLength(0);
    });

    it('si mientras crece se abre un partido, manda el partido', async () => {
      const { router, uno, contestar } = await abrir('/oviedo');
      const { vivas, hechas } = animar(uno('#tinta'));

      uno('.sel a[href="/real-madrid"]').click();
      await contestar();
      uno('.buf a').click();
      await contestar();

      // Pasado el tope de la animación, el cambio pendiente sigue olvidado.
      await new Promise((listo) => setTimeout(listo, 750));
      await contestar();

      expect(router.url).toBe('/oviedo/partido/oviedo/ejemplo-b');
      expect(hechas).toHaveLength(1);
      expect(vivas).toHaveLength(0);
    });

    it('si mientras crece se va atrás, manda atrás', async () => {
      const { router, uno, pulsar, contestar } = await abrir('/liga/segunda');
      await pulsar(uno('.elige [aria-label=Anterior]'));
      await router.navigateByUrl('/comparador');
      await contestar();
      const { vivas } = animar(uno('#tinta'));

      uno('.sel a[href="/real-madrid"]').click();
      await contestar();
      TestBed.inject(Location).back();
      await contestar();

      expect(router.url).toBe('/liga/segunda?ver=1');
      expect(vivas).toHaveLength(0);
    });
  });
});
