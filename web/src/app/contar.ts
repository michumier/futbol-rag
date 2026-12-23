import { DestroyRef, Directive, ElementRef, effect, inject, input } from '@angular/core';
import { num } from './formato';
import { quieto } from './movimiento';

/** El número sube desde cero hasta su valor. */
@Directive({ selector: '[appContar]' })
export class Contar {
  readonly appContar = input.required<number | null>();
  readonly ms = input(900);

  constructor() {
    const el = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    let turno = 0;
    let seguro: ReturnType<typeof setTimeout> | undefined;
    inject(DestroyRef).onDestroy(() => {
      turno++;
      clearTimeout(seguro);
    });
    effect(() => {
      const fin = this.appContar();
      const ms = this.ms();
      const mio = ++turno;
      clearTimeout(seguro);
      if (fin === null || quieto()) {
        el.textContent = num(fin);
        return;
      }
      const t0 = performance.now();
      const paso = (t: number) => {
        if (mio !== turno) return;
        const k = Math.min(1, Math.max(0, (t - t0) / ms));
        el.textContent = num(fin * (1 - (1 - k) ** 4));
        if (k < 1) requestAnimationFrame(paso);
      };
      paso(t0);
      // Si la pestaña está oculta no hay fotogramas: el valor final se pone igualmente.
      seguro = setTimeout(() => {
        turno++;
        el.textContent = num(fin);
      }, ms + 150);
    });
  }
}
