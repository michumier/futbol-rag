import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ChatPeticion } from './api';
import { Chat } from './chat';
import { CORTADA, SIN_CLAVE, SOLO_DATOS, SOLO_TEXTOS } from './conversacion';
import { consulta, evento, fin } from './ejemplos';

interface Pedida {
  cuerpo: ChatPeticion;
  signal: AbortSignal;
  llega: (texto: string) => void;
  cierra: () => void;
}

describe('Chat', () => {
  let pedidas: Pedida[];
  /** La siguiente petición contesta esto en vez de un flujo. */
  let fallo: Response | Error | null;

  beforeEach(() => {
    pedidas = [];
    fallo = null;
    vi.stubGlobal('fetch', async (url: string, opciones: RequestInit) => {
      expect(url).toBe('/api/chat');
      let control!: ReadableStreamDefaultController<Uint8Array>;
      const cuerpo = new ReadableStream<Uint8Array>({ start: (c) => void (control = c) });
      const signal = opciones.signal!;
      signal.addEventListener('abort', () => control.error(new Error('cancelada')));
      pedidas.push({
        cuerpo: JSON.parse(opciones.body as string),
        signal,
        llega: (t) => control.enqueue(new TextEncoder().encode(t)),
        cierra: () => control.close(),
      });
      if (fallo instanceof Error) throw fallo;
      return fallo ?? new Response(cuerpo);
    });
    TestBed.configureTestingModule({
      imports: [Chat],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  async function montar(chat: boolean | 'falla' = true, equipo: string | null = 'oviedo') {
    const fixture = TestBed.createComponent(Chat);
    fixture.componentRef.setInput('equipo', equipo);
    const raiz = fixture.nativeElement as HTMLElement;
    document.body.append(raiz);

    async function esperar() {
      for (let i = 0; i < 4; i++) await new Promise((listo) => setTimeout(listo));
      fixture.detectChanges();
    }

    fixture.detectChanges();
    await esperar();
    const estado = TestBed.inject(HttpTestingController).expectOne('/api/estado');
    if (chat === 'falla') estado.flush(null, { status: 500, statusText: 'Error' });
    else estado.flush({ baseDatos: true, pgvector: null, chat });
    await esperar();

    const uno = (s: string) => raiz.querySelector(s) as HTMLElement;
    const todos = (s: string) => [...raiz.querySelectorAll<HTMLElement>(s)];
    const texto = () => (raiz.textContent ?? '').replace(/\s+/g, ' ');
    const cuadro = () => uno('input') as HTMLInputElement;
    const boton = () => uno('.preg button');
    const anuncio = () => uno('[role=status]').textContent;
    const pulsar = async (el: HTMLElement) => {
      el.click();
      await esperar();
    };
    const preguntar = async (pregunta: string) => {
      cuadro().value = pregunta;
      uno('form').dispatchEvent(new Event('submit', { cancelable: true }));
      await esperar();
    };
    const llega = async (...trozos: string[]) => {
      for (const t of trozos) pedidas.at(-1)!.llega(t);
      await esperar();
    };
    return {
      ...{ raiz, uno, todos, texto, cuadro, boton, anuncio },
      ...{ pulsar, preguntar, llega, esperar },
    };
  }

  it('vacío: tres ejemplos, el aviso y el cuadro con etiqueta', async () => {
    const { uno, todos, texto, cuadro } = await montar();
    expect(todos('.sug button')).toHaveLength(3);
    expect(texto()).toContain('si la reconozco como de historia, se queda en este ordenador');
    expect(uno('label').getAttribute('for')).toBe(cuadro().id);
    expect(cuadro().maxLength).toBe(300);
  });

  it('pensando, buscando y respondida, con datos, origen y enlace', async () => {
    const t = await montar();
    await t.pulsar(t.todos('.sug button')[0]);
    expect(t.texto()).toContain('Pensando…');
    expect(t.boton().textContent?.trim()).toBe('Parar');
    expect(t.todos('.sug')).toHaveLength(0);
    expect(document.activeElement).toBe(t.cuadro());
    expect(pedidas[0].cuerpo).toEqual({
      pregunta: '¿Cuántos goles lleva el Oviedo en casa?',
      equipo: 'oviedo',
      historial: [],
    });

    await t.llega(evento('buscando', { titulos: ['Ejemplo Azul · cifras en casa'] }));
    expect(t.texto()).toContain('Buscando: Ejemplo Azul · cifras en casa');
    expect(t.anuncio()).toBe('Buscando: Ejemplo Azul · cifras en casa');

    await t.llega(
      evento('fuentes', { consultas: [consulta()] }),
      evento('otra-cosa', {}),
      evento('texto', { texto: 'Lleva 2 goles en casa.' }),
    );
    // Mientras llega, el lector de pantalla no repite cada frase.
    expect(t.anuncio()).toBe('Buscando: Ejemplo Azul · cifras en casa');

    await t.llega(evento('texto', { texto: 'En 1 partido.' }) + fin());
    expect(t.uno('.el > p').textContent).toContain('Lleva 2 goles en casa. En 1 partido.');
    expect(t.anuncio()).toContain('Lleva 2 goles en casa. En 1 partido.');
    expect(t.uno('summary').textContent).toBe('He consultado: Ejemplo Azul · cifras en casa');
    expect((t.uno('details') as HTMLDetailsElement).open).toBe(false);
    expect(t.texto()).toContain('Temporada 2026-27');
    expect(t.uno('dt').textContent).toBe('Goles a favor en casa');
    expect(t.uno('dd').textContent).toBe('2 goles');
    expect(t.texto()).toContain('Fuente: football-data.co.uk');
    expect(t.uno('.el .ir').getAttribute('href')).toBe('/oviedo');
    expect(t.boton().textContent?.trim()).toBe('Preguntar');
    expect(t.cuadro().value).toBe('');
  });

  it('el historial lleva preguntas y consultas, nunca respuestas; como mucho 4', async () => {
    const t = await montar(true, null);
    for (let i = 1; i <= 6; i++) {
      await t.preguntar(`pregunta ${i}`);
      await t.llega(
        evento('fuentes', { consultas: [consulta()] }),
        evento('texto', { texto: `secreto ${i}` }),
        // La quinta falla: no entra en el historial.
        i === 5 ? evento('error', { codigo: 'tiempo', mensaje: 'Tarde.' }) : fin(),
      );
    }
    const { historial, equipo } = pedidas[5].cuerpo;
    expect(equipo).toBeNull();
    expect(historial.map((h) => h.pregunta)).toEqual([1, 2, 3, 4].map((i) => `pregunta ${i}`));
    expect(historial[0].consultas).toEqual([
      { herramienta: 'cifras_equipo', parametros: { equipo: 'oviedo', ambito: 'casa' } },
    ]);
    expect(JSON.stringify(historial)).not.toContain('secreto');
  });

  it('solo-datos y abierta salen desplegados', async () => {
    const t = await montar();
    await t.preguntar('a');
    await t.llega(evento('fuentes', { consultas: [consulta()] }), fin({ resultado: 'solo-datos' }));
    expect(t.texto()).toContain(SOLO_DATOS);
    expect((t.uno('details') as HTMLDetailsElement).open).toBe(true);
    expect(t.anuncio()).toContain('Goles a favor en casa: 2 goles.');

    await t.preguntar('b');
    await t.llega(evento('fuentes', { consultas: [consulta({ abierta: true })] }), fin());
    expect((t.todos('details')[1] as HTMLDetailsElement).open).toBe(true);
  });

  it('cortada enseña el texto y avisa', async () => {
    const t = await montar();
    await t.preguntar('a');
    await t.llega(
      evento('fuentes', { consultas: [consulta()] }),
      evento('texto', { texto: 'Frase buena.' }),
      fin({ resultado: 'cortada' }),
    );
    expect(t.texto()).toContain('Frase buena.');
    expect(t.texto()).toContain(CORTADA);
    expect(t.texto()).toContain('2 goles');
  });

  it('aclarar da botones con los nombres, y al pulsar no se pierde la pregunta', async () => {
    const t = await montar();
    await t.preguntar('a');
    await t.llega(
      evento('texto', { texto: '¿Cuál dices?' }),
      fin({
        resultado: 'aclarar',
        opciones: ['Ejemplo A', 'Ejemplo B'],
        preguntas: ['¿Goles del Ejemplo A?', '¿Goles del Ejemplo B?'],
      }),
    );
    expect(t.anuncio()).toContain('Opciones: Ejemplo A, Ejemplo B.');
    await t.pulsar(t.todos('.el .sug button')[1]);
    expect(pedidas[1].cuerpo.pregunta).toBe('¿Goles del Ejemplo B?');
    expect(document.activeElement).toBe(t.cuadro());
  });

  it('parar cancela la petición, deja lo que había y se puede reintentar', async () => {
    const t = await montar();
    await t.preguntar('a');
    await t.llega(evento('texto', { texto: 'Primera frase.' }));
    await t.pulsar(t.boton());

    expect(pedidas[0].signal.aborted).toBe(true);
    expect(t.texto()).toContain('Primera frase.');
    expect(t.texto()).toContain('Parada.');
    expect(t.texto()).not.toContain('conexión');
    expect(t.anuncio()).toBe('Parada.');
    expect(document.activeElement).toBe(t.cuadro());

    await t.pulsar(t.uno('.otra'));
    expect(pedidas[1].cuerpo).toEqual({ pregunta: 'a', equipo: 'oviedo', historial: [] });
    expect(t.todos('.yo')).toHaveLength(1);
    expect(t.texto()).not.toContain('Parada.');
    expect(document.activeElement).toBe(t.cuadro());
  });

  it('reintentar desde otra página manda el equipo de la pregunta', async () => {
    const primera = await montar(true, 'oviedo');
    await primera.preguntar('a');
    await primera.pulsar(primera.boton());
    primera.raiz.remove();

    const otra = await montar(true, 'real-madrid');
    await otra.pulsar(otra.uno('.otra'));
    expect(pedidas[1].cuerpo.equipo).toBe('oviedo');
  });

  /** jsdom no maqueta: las posiciones se ponen a mano. */
  function medidas(seccion: { top: number; bottom: number }, pregunta = 0) {
    vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: Element,
    ) {
      if (this.matches('.yo')) return { top: pregunta } as DOMRect;
      if (this.matches('.hilo')) return { top: 100 } as DOMRect;
      return seccion as DOMRect;
    });
  }

  it('el cuadro sigue a la vista, salvo que se haya ido a otra parte', async () => {
    const mover = vi.fn();
    // Con movimiento reducido, sin desplazamiento suave.
    vi.stubGlobal('matchMedia', () => ({ matches: true }));
    HTMLElement.prototype.scrollIntoView = mover;
    const seccion = { top: 100, bottom: 900 };
    medidas(seccion);
    const t = await montar();
    expect(mover).not.toHaveBeenCalled();

    await t.preguntar('a');
    expect(mover).toHaveBeenLastCalledWith({ block: 'nearest', behavior: 'auto' });
    mover.mockClear();
    await t.llega(evento('texto', { texto: 'Una.' }));
    expect(mover).toHaveBeenCalled();

    // Arriba del todo, con la sección por debajo de la pantalla.
    mover.mockClear();
    Object.assign(seccion, { top: 5000, bottom: 5800 });
    await t.llega(fin());
    expect(mover).not.toHaveBeenCalled();
    delete (HTMLElement.prototype as Partial<HTMLElement>).scrollIntoView;
  });

  it('el hilo deja arriba la pregunta, y no se mueve si lo mueve el usuario', async () => {
    medidas({ top: 0, bottom: 0 }, 400);
    const t = await montar();
    let posicion = 0;
    Object.defineProperty(t.uno('.hilo'), 'scrollTop', {
      get: () => posicion,
      set: (v: number) => void (posicion = v),
    });
    await t.preguntar('a');
    expect(posicion).toBe(296);

    posicion = 10;
    t.uno('.hilo').dispatchEvent(new Event('scroll'));
    await t.llega(evento('texto', { texto: 'Una.' }));
    expect(posicion).toBe(10);
  });

  it('Intro no para ni manda otra mientras hay una en marcha', async () => {
    const t = await montar();
    await t.preguntar('a');
    await t.preguntar('b');
    expect(pedidas).toHaveLength(1);
    expect(pedidas[0].signal.aborted).toBe(false);
    expect(t.cuadro().value).toBe('b');
  });

  for (const codigo of ['cuota', 'sin-clave', 'clave-rechazada']) {
    it(`error ${codigo}: el mensaje, y Reintentar solo si sirve`, async () => {
      const t = await montar();
      await t.preguntar('a');
      await t.llega(evento('error', { codigo, mensaje: 'Mensaje del servidor.' }));
      expect(t.texto()).toContain('Mensaje del servidor.');
      expect(t.todos('.otra')).toHaveLength(codigo === 'cuota' ? 1 : 0);
    });
  }

  it('429, conexión caída y flujo cortado se explican y se pueden reintentar', async () => {
    const t = await montar();
    fallo = new Response(JSON.stringify({ detail: 'Hay otras respuestas en marcha.' }), {
      status: 429,
    });
    await t.preguntar('a');
    expect(t.texto()).toContain('Hay otras respuestas en marcha.');

    fallo = new Response('<html>502</html>', { status: 502 });
    await t.pulsar(t.uno('.otra'));
    expect(t.texto()).toContain('El chat no responde ahora mismo.');

    fallo = new TypeError('sin red');
    await t.pulsar(t.uno('.otra'));
    expect(t.texto()).toContain('No se puede conectar con el chat.');

    fallo = null;
    await t.pulsar(t.uno('.otra'));
    pedidas.at(-1)!.cierra();
    await t.esperar();
    expect(t.texto()).toContain('Se ha cortado la conexión.');
    expect(t.todos('.yo')).toHaveLength(1);
  });

  it('sin clave no hay formulario; si el estado falla, sí', async () => {
    const t = await montar(false);
    expect(t.uno('form')).toBeNull();
    expect(t.texto()).toContain(SIN_CLAVE);
    expect(t.todos('.sug button')).toHaveLength(0);
    await t.pulsar(t.uno('.flota'));
    expect(document.activeElement).toBe(t.uno('h2'));
    t.raiz.remove();
    TestBed.resetTestingModule();
  });

  it('si no se sabe el estado, se deja preguntar y el botón fijo lleva al cuadro', async () => {
    const t = await montar('falla');
    await t.pulsar(t.uno('.flota'));
    expect(document.activeElement).toBe(t.cuadro());
  });

  it('el HTML se ve como texto y una ruta rara no da enlace', async () => {
    const t = await montar();
    const trampa = '<img src=x onerror=alert(1)>';
    await t.preguntar(trampa);
    await t.llega(
      evento('fuentes', {
        consultas: [
          consulta({
            titulo: trampa,
            datos: [{ etiqueta: trampa, valor: trampa }],
            enlace: { texto: 'fuera', ruta: '//ejemplo.test' },
          }),
          consulta({ enlace: { texto: 'fuera', ruta: 'https://ejemplo.test' } }),
        ],
      }),
      evento('texto', { texto: trampa }),
      fin(),
    );
    expect(t.todos('img')).toHaveLength(0);
    expect(t.uno('.el > p').textContent).toContain(trampa);
    expect(t.uno('dd').textContent).toBe(trampa);
    expect(t.todos('.el .ir')).toHaveLength(0);
  });

  it('los textos enseñan el trozo, el artículo y la licencia, sin temporada', async () => {
    const t = await montar();
    const leida = consulta({
      herramienta: 'textos',
      parametros: { equipo: 'oviedo' },
      titulo: 'Wikipedia · Ejemplo Azul',
      temporada: null,
      datos: [{ etiqueta: 'Historia', valor: 'El club se fundó en 1897.' }],
      enlace: null,
      articulo: { titulo: 'Ejemplo Azul', url: 'https://es.wikipedia.org/w/x', licencia: 'CC BY-SA 4.0' },
    });
    await t.preguntar('¿Cuándo se fundó?');
    await t.llega(evento('fuentes', { consultas: [leida] }), fin({ resultado: 'solo-datos' }));
    expect(t.texto()).toContain(SOLO_TEXTOS);
    expect(t.uno('blockquote').textContent).toContain('El club se fundó en 1897.');
    expect(t.uno('.temporada a').getAttribute('href')).toBe('https://es.wikipedia.org/w/x');
    expect(t.texto()).toContain('CC BY-SA 4.0');
    expect(t.texto()).not.toContain('Temporada');
    expect(t.todos('.el .ir')).toHaveLength(0);
    // Lo que se manda después: la herramienta y el equipo, nunca el texto.
    await t.preguntar('¿Y su estadio?');
    expect(pedidas.at(-1)!.cuerpo.historial[0].consultas).toEqual([
      { herramienta: 'textos', parametros: { equipo: 'oviedo' } },
    ]);
  });
});
