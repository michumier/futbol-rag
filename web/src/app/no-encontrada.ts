import { Component, inject } from '@angular/core';
import { Cambio } from './cambio';

@Component({
  selector: 'app-no-encontrada',
  template: `
    <section class="b nada">
      <h2>Esta página no existe</h2>
      <ul class="sel">
        @for (e of enlaces; track e.url) {
          <li>
            <a [href]="e.url" (click)="cambio.ir($event, e.url)">{{ e.nombre }}</a>
          </li>
        }
      </ul>
    </section>
  `,
})
export class NoEncontrada {
  protected readonly cambio = inject(Cambio);
  protected readonly enlaces = [
    { url: '/oviedo', nombre: 'Real Oviedo' },
    { url: '/real-madrid', nombre: 'Real Madrid' },
    { url: '/liga/primera', nombre: 'Primera' },
    { url: '/liga/segunda', nombre: 'Segunda' },
    { url: '/comparador', nombre: 'Comparar' },
  ];
}
