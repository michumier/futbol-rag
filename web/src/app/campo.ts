import {
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { PartidoJugado, PuntoEvolucion } from './api';
import { dibujarCampo } from './campo-dibujo';
import { diaCorto, diaIso, num } from './formato';
import { quieto } from './movimiento';
import { PUNTOS, cruce, visto } from './partido';

/** La temporada sobre el campo: se va pintando partido a partido. */
@Component({ selector: 'app-campo', templateUrl: './campo.html' })
export class Campo {
  readonly partidos = input.required<PartidoJugado[]>();
  readonly equipoId = input.required<string>();
  readonly puntos = input.required<PuntoEvolucion[]>();
  readonly abrir = output<number>();

  private readonly svg = viewChild.required<ElementRef<SVGSVGElement>>('svg');
  private readonly ancho = signal(1000);
  private readonly total = computed(() => this.partidos().length);
  /** El partido del marcador (1 a n). */
  protected readonly k = linkedSignal(() => this.total());
  /** Cuántos partidos están pintados. */
  protected readonly vistos = linkedSignal(() => this.total());
  protected readonly jugando = signal(false);
  private reloj: ReturnType<typeof setInterval> | undefined;

  protected readonly dibujo = computed(() =>
    dibujarCampo(this.partidos(), this.equipoId(), this.ancho(), globalThis.innerHeight || 900),
  );

  protected readonly marca = computed(() => {
    const k = Math.min(this.k(), this.total());
    const p = this.partidos()[k - 1];
    const hasta = this.partidos()
      .slice(0, k)
      .map((q) => visto(q, this.equipoId()));
    const dia = diaIso(p.inicio);
    const posicion = this.puntos()
      .filter((e) => e.fecha <= dia)
      .at(-1)?.posicion;
    const sinXg = hasta.some((q) => q.yo.xg === null);
    return {
      contador: `Partido ${k} de ${this.total()}, ${diaCorto(p.inicio)}`,
      cruce: cruce(p),
      posicion: posicion === undefined ? '—' : `${posicion}.º`,
      puntos: hasta.reduce((s, q) => s + PUNTOS[q.r], 0),
      goles: hasta.reduce((s, q) => s + q.yo.goles, 0),
      xg: sinXg
        ? '—'
        : num(
            hasta.reduce((s, q) => s + (q.yo.xg ?? 0), 0),
            1,
          ),
    };
  });

  constructor() {
    const destruir = inject(DestroyRef);
    destruir.onDestroy(() => clearInterval(this.reloj));
    afterNextRender(() => {
      const el = this.svg().nativeElement;
      const medir = () => {
        if (el.clientWidth) this.ancho.set(el.clientWidth);
      };
      medir();
      if (typeof ResizeObserver === 'function') {
        const tamano = new ResizeObserver(medir);
        tamano.observe(el);
        destruir.onDestroy(() => tamano.disconnect());
      }
      // Arranca sola la primera vez que se ve el campo.
      if (typeof IntersectionObserver === 'function') {
        const vista = new IntersectionObserver(
          (entradas) => {
            if (entradas.some((e) => e.isIntersecting)) {
              vista.disconnect();
              this.poner();
            }
          },
          { threshold: 0.45 },
        );
        vista.observe(el);
        destruir.onDestroy(() => vista.disconnect());
      }
    });
  }

  protected alternar() {
    if (this.jugando()) this.parar();
    else this.poner();
  }

  private parar() {
    clearInterval(this.reloj);
    this.jugando.set(false);
    this.vistos.set(this.total());
  }

  private poner() {
    clearInterval(this.reloj);
    if (quieto()) {
      this.parar();
      this.k.set(this.total());
      return;
    }
    this.vistos.set(1);
    this.k.set(1);
    this.jugando.set(true);
    this.reloj = setInterval(() => {
      if (this.k() >= this.total()) {
        this.parar();
        return;
      }
      this.vistos.set(this.k() + 1);
      this.k.set(this.k() + 1);
    }, 480);
  }

  protected mover(valor: string) {
    this.parar();
    this.vistos.set(+valor);
    this.k.set(+valor);
  }

  /** El ratón no descubre partidos que aún no están pintados. */
  protected encima(evento: PointerEvent, i: number) {
    if (evento.pointerType === 'mouse' && !this.jugando() && i < this.vistos()) this.k.set(i + 1);
  }

  protected pulsar(i: number, evento?: Event) {
    evento?.preventDefault();
    this.parar();
    this.k.set(i + 1);
    this.abrir.emit(i);
  }

  protected verEstadisticas() {
    this.pulsar(Math.min(this.k(), this.total()) - 1);
  }
}
