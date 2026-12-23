import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  function abrir() {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    return { fixture, texto: () => (fixture.nativeElement as HTMLElement).textContent };
  }

  it('enseña que la API y la base de datos funcionan', async () => {
    const { fixture, texto } = abrir();
    http.expectOne('/api/estado').flush({ baseDatos: true, pgvector: '0.8.1' });
    await fixture.whenStable();

    expect(texto()).toContain('API: funciona');
    expect(texto()).toContain('Base de datos: funciona (pgvector 0.8.1)');
  });

  it('avisa si la base de datos no responde', async () => {
    const { fixture, texto } = abrir();
    http.expectOne('/api/estado').flush({ baseDatos: false, pgvector: null });
    await fixture.whenStable();

    expect(texto()).toContain('Base de datos: no responde');
  });

  it('avisa si la API no responde', async () => {
    const { fixture, texto } = abrir();
    http.expectOne('/api/estado').flush('', { status: 502, statusText: 'Bad Gateway' });
    await fixture.whenStable();

    expect(texto()).toContain('API: no responde');
  });
});
