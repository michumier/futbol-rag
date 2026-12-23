import { Component, input, linkedSignal } from '@angular/core';
import { Equipo } from './api';

/** Escudo decorativo: el nombre va siempre al lado, así que si falta o falla no se pierde nada. */
@Component({
  selector: 'app-escudo',
  template: `
    @if (equipo().escudo; as url) {
      @if (!roto()) {
        <img
          [src]="url"
          alt=""
          [attr.width]="tam()"
          [attr.height]="tam()"
          (error)="roto.set(true)"
        />
      }
    }
  `,
})
export class Escudo {
  readonly equipo = input.required<Equipo>();
  readonly tam = input(20);
  protected readonly roto = linkedSignal({
    source: () => this.equipo().escudo,
    computation: () => false,
  });
}
