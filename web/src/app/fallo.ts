import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, input, output } from '@angular/core';

/** Una petición que ha fallado. El resto de la página sigue funcionando. */
@Component({
  selector: 'app-fallo',
  template: `
    <p class="fallo" role="alert">
      @if (conservado()) {
        No se ha podido actualizar {{ que() }}: lo que ves es de la carga anterior.
      } @else {
        No se ha podido cargar {{ que() }}.
      }
      @if (detalle(); as d) {
        {{ d }}
      }
    </p>
    <button type="button" (click)="reintentar.emit()">Reintentar</button>
  `,
})
export class Fallo {
  readonly que = input.required<string>();
  readonly error = input.required<Error | undefined>();
  readonly conservado = input(false);
  readonly reintentar = output();

  protected readonly detalle = computed(() => {
    const e = this.error();
    const detalle: unknown = e instanceof HttpErrorResponse ? e.error?.detail : null;
    return typeof detalle === 'string' ? detalle : null;
  });
}
