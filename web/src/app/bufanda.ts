import {
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { PartidoJugado } from './api';
import { diaCorto, num } from './formato';
import { RESULTADOS, clave, cruce, marcador, visto } from './partido';

/** La bufanda: cada franja es un partido y lleva a su ficha. */
@Component({
  selector: 'app-bufanda',
  imports: [RouterLink],
  template: `
    <div class="buf nueva" aria-label="Los partidos de la temporada, en orden">
      <div class="fl" style="--i: 0"></div>
      @for (f of franjas(); track f.clave; let i = $index) {
        <a
          [class]="f.r"
          [style.--i]="i + 1"
          [routerLink]="['partido', f.p.local.equipo.id, f.p.visitante.equipo.id]"
          [state]="{ panel: true }"
          [attr.aria-label]="f.cruce + ', ' + f.texto"
          (pointerenter)="encima($event, f)"
          (focus)="enfocada($event, f)"
          (pointerleave)="globo.set(null)"
          (blur)="globo.set(null)"
          (click)="globo.set(null)"
          >{{ f.marcador }}<small>{{ f.r }}</small></a
        >
      }
      <div class="fl" [style.--i]="franjas().length + 1"></div>
    </div>
    <div #caja id="globo" role="status" [class.ver]="globo()">
      @if (globo(); as g) {
        <b>{{ g.cruce }}</b><span>{{ g.texto }} · {{ g.dia }}</span
        ><span>{{ g.xg }}</span
        ><span>{{ g.tiros }}</span>
      }
    </div>
  `,
  host: { '(window:scroll)': 'globo.set(null)' },
})
export class Bufanda {
  readonly partidos = input.required<PartidoJugado[]>();
  readonly equipoId = input.required<string>();

  private readonly caja = viewChild.required<ElementRef<HTMLElement>>('caja');
  private pendiente = 0;

  constructor() {
    inject(DestroyRef).onDestroy(() => cancelAnimationFrame(this.pendiente));
  }

  protected readonly franjas = computed(() =>
    this.partidos().map((p) => {
      const { yo, rival, r } = visto(p, this.equipoId());
      return {
        p,
        r,
        clave: clave(p),
        cruce: cruce(p),
        marcador: marcador(p),
        texto: RESULTADOS[r],
        dia: diaCorto(p.inicio),
        xg: `xG ${num(yo.xg, 2)} a favor, ${num(rival.xg, 2)} en contra`,
        tiros: `${num(yo.tiros)} tiros a favor, ${num(rival.tiros)} en contra`,
      };
    }),
  );

  protected readonly globo = signal<ReturnType<Bufanda['franjas']>[number] | null>(null);

  protected encima(evento: PointerEvent, franja: ReturnType<Bufanda['franjas']>[number]) {
    // Al tocar no hay «encima»: el toque abre la ficha.
    if (evento.pointerType !== 'touch') this.abrirGlobo(evento, franja);
  }

  /**
   * Con el foco solo se abre si es de teclado, y nunca cuando lo devuelve la ficha al cerrarse: se
   * quedaría tapando la página.
   */
  protected enfocada(evento: Event, franja: ReturnType<Bufanda['franjas']>[number]) {
    const el = evento.currentTarget as HTMLElement;
    if (el.dataset['devuelto'] !== undefined || !el.matches(':focus-visible')) return;
    // Si el navegador cierra el diálogo por su cuenta, la ficha aún está puesta.
    if (el.ownerDocument.querySelector('app-ficha-partido')) return;
    this.abrirGlobo(evento, franja);
  }

  /** El globo con el detalle: encima de la franja, o debajo si no cabe. */
  protected abrirGlobo(evento: Event, franja: ReturnType<Bufanda['franjas']>[number]) {
    const el = evento.currentTarget as HTMLElement;
    this.globo.set(franja);
    cancelAnimationFrame(this.pendiente);
    this.pendiente = requestAnimationFrame(() => {
      const caja = this.caja().nativeElement;
      const r = el.getBoundingClientRect();
      const g = caja.getBoundingClientRect();
      const x = Math.min(innerWidth - g.width - 8, r.left + r.width / 2 - g.width / 2);
      const y =
        r.top - g.height - 10 > 8
          ? r.top - g.height - 10
          : Math.min(innerHeight - g.height - 8, r.bottom + 10);
      caja.style.left = `${Math.max(8, x)}px`;
      caja.style.top = `${y}px`;
    });
  }
}
