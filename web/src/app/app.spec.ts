import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';
import { clasificacion, datos, equipo, evolucion, ficha } from './ejemplos';

const FALLA = Symbol('falla');

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  /** Abre la página y contesta todas las peticiones; `cambios` sustituye algunas respuestas. */
  async function abrir(cambios: Record<string, object | typeof FALLA> = {}) {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();

    const respuestas: Record<string, object | typeof FALLA> = {
      '/api/estado': { baseDatos: true, pgvector: '0.8.1' },
      '/api/equipos/oviedo': ficha(),
      '/api/equipos/real-madrid': ficha({ liga: 'primera' }),
      '/api/equipos/oviedo/evolucion': evolucion(),
      '/api/equipos/real-madrid/evolucion': evolucion({ liga: 'primera' }),
      '/api/clasificacion/segunda': clasificacion('segunda'),
      '/api/clasificacion/primera': clasificacion('primera'),
      ...cambios,
    };
    for (const [url, cuerpo] of Object.entries(respuestas)) {
      const peticion = http.expectOne(url);
      if (cuerpo === FALLA) {
        peticion.flush(
          { title: 'Datos no disponibles', status: 503, detail: 'La base de datos no responde' },
          { status: 503, statusText: 'Service Unavailable' },
        );
      } else {
        peticion.flush(cuerpo);
      }
    }
    await fixture.whenStable();
    http.verify();

    const raiz = fixture.nativeElement as HTMLElement;
    const uno = (selector: string) => raiz.querySelector(selector) as HTMLElement;
    return { fixture, raiz, uno, texto: () => raiz.textContent ?? '' };
  }

  it('enseña que la API y la base de datos funcionan', async () => {
    const { texto } = await abrir();

    expect(texto()).toContain('API: funciona');
    expect(texto()).toContain('Base de datos: funciona (pgvector 0.8.1)');
  });

  it('avisa si la base de datos no responde', async () => {
    const { texto } = await abrir({ '/api/estado': { baseDatos: false, pgvector: null } });

    expect(texto()).toContain('Base de datos: no responde');
  });

  it('avisa si la API no responde', async () => {
    const { texto } = await abrir({ '/api/estado': FALLA });

    expect(texto()).toContain('API: no responde');
  });

  it('enseña las cifras con su fuente y fecha, y una raya si falta el xG', async () => {
    const { uno, raiz } = await abrir();
    const oviedo = uno('[aria-labelledby="titulo-oviedo"]');

    expect(oviedo.textContent).toContain('Resultados hasta el 15 ago 2026');
    expect(oviedo.textContent).toContain('Comprobado el 16 ago 2026 a las 09:00');
    expect(oviedo.textContent).toContain('15 ago 2026, 19:30');
    expect(oviedo.textContent).toContain('Victoria');
    expect(oviedo.textContent).toContain('No se conoce el próximo partido de liga');

    const filas = [...oviedo.querySelectorAll('tbody tr')].map((tr) =>
      [...tr.children].map((c) => c.textContent?.trim()).join('|'),
    );
    expect(filas).toContain('xG a favor|1,50|1,50|1,50');
    expect(filas).toContain('xG en contra|—|—|—');
    expect(filas).toContain('xG|1,50|—');
    expect(raiz.querySelectorAll('table:not(:has(caption))')).toHaveLength(0);
    expect(raiz.querySelectorAll('th:not([scope])')).toHaveLength(0);
  });

  it('enseña el próximo partido y los que siguen sin resultado', async () => {
    const partido = (inicio: string) => ({
      inicio,
      local: equipo('ejemplo-a', 'Ejemplo A'),
      visitante: equipo('ejemplo-c', 'Ejemplo C'),
    });
    const { uno } = await abrir({
      '/api/equipos/oviedo': ficha({
        calendario: {
          ...ficha().calendario,
          proximo: partido('2027-01-10T16:00:00Z'),
          sinResultado: [partido('2026-08-10T18:00:00Z')],
        },
      }),
    });
    const texto = uno('[aria-labelledby="titulo-oviedo"]').textContent;

    expect(texto).toContain('Próximo partido de liga');
    expect(texto).toContain('10 de enero de 2027, 17:00');
    expect(texto).toContain('Partidos sin resultado');
    expect(texto).toContain('10 ago 2026, 20:00');
  });

  it('dice que todavía no hay datos en vez de enseñar ceros', async () => {
    const sin = datos({ datosHasta: null, ultimaComprobacion: null, antiguo: true });
    const { raiz, texto } = await abrir({
      '/api/equipos/oviedo': ficha({ datos: sin, posicion: null, ultimosPartidos: [] }),
      '/api/equipos/real-madrid': ficha({ datos: sin, posicion: null, ultimosPartidos: [] }),
      '/api/equipos/oviedo/evolucion': evolucion({ datos: sin, puntos: [] }),
      '/api/equipos/real-madrid/evolucion': evolucion({ datos: sin, puntos: [] }),
      '/api/clasificacion/segunda': clasificacion('segunda', { datos: sin }),
      '/api/clasificacion/primera': clasificacion('primera', { datos: sin }),
    });

    expect(texto()).toContain('Todavía no hay datos');
    expect(texto()).toContain('Sin ninguna comprobación correcta');
    expect(raiz.querySelectorAll('table')).toHaveLength(0);
  });

  it('marca el dato antiguo y enseña el aviso', async () => {
    const { uno } = await abrir({
      '/api/clasificacion/segunda': clasificacion('segunda', {
        datos: datos({ antiguo: true, aviso: 'La última actualización falló' }),
      }),
    });
    const [segunda, primera] = [...uno('main').querySelectorAll('app-tabla')];

    expect(segunda.textContent).toContain('Dato antiguo');
    expect(segunda.textContent).toContain('La última actualización falló');
    expect(primera.textContent).not.toContain('Dato antiguo');
  });

  it('explica el desempate pendiente', async () => {
    const base = clasificacion('segunda');
    const { texto } = await abrir({
      '/api/clasificacion/segunda': {
        ...base,
        equipos: [{ ...base.equipos[0], desempatePendiente: true }],
      },
    });

    expect(texto()).toContain('(desempate pendiente)');
    expect(texto()).toContain('la tabla oficial puede ordenarlos de otra forma');
  });

  it('deja ver el nombre si el escudo no carga', async () => {
    const { fixture, uno } = await abrir();
    const tabla = uno('app-tabla');

    tabla.querySelector('img')!.dispatchEvent(new Event('error'));
    await fixture.whenStable();

    expect(tabla.querySelector('img')).toBeNull();
    expect(tabla.textContent).toContain('Ejemplo A');
  });

  it('si fallan unas peticiones, las demás se siguen viendo', async () => {
    const { uno, texto } = await abrir({
      '/api/equipos/oviedo': FALLA,
      '/api/clasificacion/primera': FALLA,
    });

    expect(texto()).toContain('No se ha podido cargar la ficha del equipo');
    expect(texto()).toContain('No se ha podido cargar la clasificación de Primera');
    expect(texto()).toContain('La base de datos no responde');
    expect(uno('[aria-labelledby="titulo-oviedo"] app-evolucion table')).toBeTruthy();
    expect(uno('[aria-labelledby="titulo-real-madrid"] app-ficha table')).toBeTruthy();
    expect(uno('app-tabla table')).toBeTruthy();
  });

  it('dice que está cargando mientras no llega la respuesta', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const texto = (fixture.nativeElement as HTMLElement).textContent;

    expect(texto).toContain('Cargando la ficha');
    expect(texto).toContain('Cargando la evolución');
    expect(texto).toContain('Cargando la clasificación');
  });

  describe('al volver a la pestaña', () => {
    const URL_FICHA = '/api/equipos/oviedo';

    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date('2026-08-16T08:00:00Z'));
      vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible');
    });

    afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
    });

    function volver(minutosDespues: number) {
      vi.setSystemTime(Date.now() + minutosDespues * 60_000);
      document.dispatchEvent(new Event('visibilitychange'));
      TestBed.tick();
    }

    /** Contesta la recarga: la ficha del Oviedo como se indique y el resto igual que antes. */
    function contestar(fichaOviedo: object | typeof FALLA) {
      for (const peticion of http.match(() => true)) {
        const url = peticion.request.url;
        if (url === URL_FICHA && fichaOviedo === FALLA) {
          peticion.flush('', { status: 502, statusText: 'Bad Gateway' });
        } else if (url === URL_FICHA) {
          peticion.flush(fichaOviedo as object);
        } else if (url === '/api/estado') {
          peticion.flush({ baseDatos: true, pgvector: '0.8.1' });
        } else if (url.endsWith('/evolucion')) {
          peticion.flush(evolucion());
        } else if (url.includes('/clasificacion/')) {
          peticion.flush(clasificacion('segunda'));
        } else {
          peticion.flush(ficha());
        }
      }
    }

    it('no vuelve a pedir nada antes de 5 minutos ni con la pestaña oculta', async () => {
      await abrir();

      volver(4);
      http.expectNone(() => true);

      vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
      volver(10);
      http.expectNone(() => true);
    });

    it('vuelve a pedir todo sin quitar lo que se veía y enseña lo nuevo', async () => {
      const { fixture, uno, texto } = await abrir();

      volver(5);
      fixture.detectChanges();
      expect(texto()).not.toContain('Cargando');
      expect(texto()).not.toContain('comprobando');
      expect(uno('app-ficha table')).toBeTruthy();

      contestar(ficha({ datos: datos({ antiguo: true }) }));
      await fixture.whenStable();
      expect(uno('app-ficha').textContent).toContain('Dato antiguo');

      volver(1);
      http.expectNone(() => true);
    });

    it('si la recarga falla lo dice y no da lo anterior por actualizado', async () => {
      const { fixture, uno } = await abrir();

      volver(6);
      contestar(FALLA);
      await fixture.whenStable();
      const oviedo = () => uno('[aria-labelledby="titulo-oviedo"] app-ficha').textContent;

      expect(oviedo()).toContain('No se ha podido actualizar la ficha del equipo');
      expect(oviedo()).toContain('sin actualizar: la última recarga falló');
      expect(oviedo()).toContain('Comprobado el 16 ago 2026 a las 09:00');
      expect(uno('app-ficha table')).toBeTruthy();

      volver(6);
      fixture.detectChanges();
      expect(oviedo()).toContain('No se ha podido actualizar');

      contestar(ficha());
      await fixture.whenStable();
      expect(oviedo()).not.toContain('No se ha podido');
      expect(oviedo()).not.toContain('sin actualizar');
    });
  });
});
