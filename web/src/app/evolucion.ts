import { Component, computed, input, linkedSignal } from '@angular/core';
import { Evolucion } from './api';
import { Fallo } from './fallo';
import { fecha } from './formato';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

@Component({
  selector: 'app-evolucion',
  imports: [Fallo, Origen],
  template: `
    <h2>Evolución en la tabla</h2>
    @if (evolucion().valor(); as e) {
      @if (evolucion().fallo()) {
        <app-fallo
          que="la evolución"
          [conservado]="true"
          [error]="evolucion().fallo()"
          (reintentar)="evolucion().recargar()"
        />
      }
      <app-origen [origen]="e.datos" [sinActualizar]="!!evolucion().fallo()" />
      @if (e.datos.datosHasta === null) {
        <p>Todavía no hay datos.</p>
      } @else if (e.puntos.length === 0) {
        <p>Todavía no ha jugado.</p>
      } @else {
        @if (elegido(); as p) {
          <p class="evl">
            <b class="g">{{ p.posicion }}.º</b>
            <span>{{ fecha(p.fecha) }}<br />{{ p.puntos }} {{ p.puntos === 1 ? 'punto' : 'puntos' }} en {{ p.jugados }}
              {{ p.jugados === 1 ? 'partido' : 'partidos' }}</span>
          </p>
        }
        <div class="evo">
          @for (n of marcas(); track n) {
            <span class="evm" [style.top.%]="alto(n)">{{ n }}.º</span>
          }
          <div
            class="evz"
            (pointermove)="mirar($event)"
            (pointerdown)="mirar($event)"
            (pointerleave)="indice.set(e.puntos.length - 1)"
          >
            <svg
              viewBox="0 0 100 100"
              preserveAspectRatio="none"
              role="img"
              [attr.aria-label]="resumen()"
            >
              @for (n of marcas(); track n) {
                <line class="evr" x1="0" x2="100" [attr.y1]="alto(n)" [attr.y2]="alto(n)" />
              }
              <path class="evp" [attr.d]="linea()" />
            </svg>
            @if (elegido(); as p) {
              <i class="evt" [style.left.%]="ancho(p.fecha)"></i>
              <i class="evd" [style.left.%]="ancho(p.fecha)" [style.top.%]="alto(p.posicion)"></i>
            }
          </div>
        </div>
        <p class="evf">
          <span>{{ fecha(e.puntos[0].fecha) }}</span><span>{{
            fecha(e.puntos[e.puntos.length - 1].fecha)
          }}</span>
        </p>
        <details>
          <summary>Posición por fecha ({{ e.puntos.length }})</summary>
          <p>Algunos equipos pueden llevar más partidos que otros.</p>
          <table>
            <caption class="oculto">
              Posición de
              {{
                e.equipo.nombre
              }}
              por fecha
            </caption>
            <thead>
              <tr>
                <th scope="col">Fecha</th>
                <th scope="col" class="num">Posición</th>
                <th scope="col" class="num">Jugados</th>
                <th scope="col" class="num">Puntos</th>
              </tr>
            </thead>
            <tbody>
              @for (p of e.puntos; track p.fecha) {
                <tr>
                  <th scope="row">{{ fecha(p.fecha) }}</th>
                  <td class="num">{{ p.posicion }}.º</td>
                  <td class="num">{{ p.jugados }}</td>
                  <td class="num">{{ p.puntos }}</td>
                </tr>
              }
            </tbody>
          </table>
        </details>
      }
    } @else if (evolucion().fallo()) {
      <app-fallo
        que="la evolución"
        [error]="evolucion().fallo()"
        (reintentar)="evolucion().recargar()"
      />
    } @else {
      <p role="status">Cargando la evolución…</p>
    }
  `,
})
export class EvolucionEquipo {
  /** El recurso es de la página: el campo usa la misma respuesta. */
  readonly evolucion = input.required<ReturnType<typeof recursoVivo<Evolucion>>>();
  protected readonly fecha = fecha;

  private readonly puntos = computed(() => this.evolucion().valor()?.puntos ?? []);
  private readonly equipos = computed(() =>
    this.evolucion().valor()?.liga === 'primera' ? 20 : 22,
  );
  protected readonly marcas = computed(() => [1, 5, 10, 15, this.equipos()]);

  /** El día que se lee: el último, o el que quede bajo el ratón o el dedo. */
  protected readonly indice = linkedSignal(() => this.puntos().length - 1);
  protected readonly elegido = computed(() => this.puntos()[this.indice()]);

  /** En escalones: la posición se mantiene hasta el siguiente día con partidos. */
  protected readonly linea = computed(() =>
    this.puntos()
      .map((p, i) =>
        i
          ? `H${this.ancho(p.fecha)}V${this.alto(p.posicion)}`
          : `M${this.ancho(p.fecha)} ${this.alto(p.posicion)}`,
      )
      .join(''),
  );

  protected readonly resumen = computed(() => {
    const p = this.puntos();
    const pos = p.map((x) => x.posicion);
    return `Posición en la tabla: empieza ${p[0].posicion}.º y va ${p[p.length - 1].posicion}.º. Mejor puesto, ${Math.min(...pos)}.º; peor, ${Math.max(...pos)}.º.`;
  });

  protected alto(posicion: number): number {
    return ((posicion - 1) / (this.equipos() - 1)) * 100;
  }

  protected ancho(dia: string): number {
    const p = this.puntos();
    const inicio = Date.parse(p[0].fecha);
    const total = Date.parse(p[p.length - 1].fecha) - inicio;
    return total ? ((Date.parse(dia) - inicio) / total) * 100 : 100;
  }

  protected mirar(ev: PointerEvent): void {
    const caja = (ev.currentTarget as HTMLElement).getBoundingClientRect();
    const x = ((ev.clientX - caja.left) / caja.width) * 100;
    const distancias = this.puntos().map((p) => Math.abs(this.ancho(p.fecha) - x));
    this.indice.set(distancias.indexOf(Math.min(...distancias)));
  }
}
