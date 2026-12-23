import { Component, DOCUMENT, computed, effect, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { Cambio, coloresDe } from './cambio';

@Component({
  imports: [RouterOutlet],
  selector: 'app-root',
  templateUrl: './app.html',
})
export class App {
  protected readonly cambio = inject(Cambio);
  protected readonly menu = [
    { url: '/oviedo', nombre: 'Oviedo' },
    { url: '/real-madrid', nombre: 'Madrid' },
    { url: '/liga/primera', nombre: 'Primera' },
    { url: '/liga/segunda', nombre: 'Segunda' },
    { url: '/comparador', nombre: 'Comparar' },
  ];

  private readonly url = toSignal(
    inject(Router).events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map((e) => e.urlAfterRedirects),
    ),
    { initialValue: '' },
  );
  protected readonly seccion = computed(() => this.url().split('?')[0]);

  constructor() {
    const raiz = inject(DOCUMENT).documentElement;
    effect(() => (raiz.dataset['eq'] = coloresDe(this.url())));
  }

  protected actual(url: string): 'page' | null {
    const s = this.seccion();
    return s === url || s.startsWith(`${url}/`) ? 'page' : null;
  }
}
