import { Component, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { Alineacion, Evento, Jugador } from './api';
import { Balon } from './balon';
import { corto } from './partido';

/** Lo que le pasó a un jugador. Sin id no se le puede atribuir nada. */
function hechos(j: Jugador, eventos: Evento[]) {
  const suyos = j.id === null ? [] : eventos.filter((e) => e.jugador.id === j.id);
  const goles = suyos.filter((e) => e.tipo === 'gol' || e.tipo === 'penalti').length;
  return {
    goles,
    // Como mucho tres balones: más no caben sobre el dorsal.
    balones: Array.from({ length: Math.min(goles, 3) }, (_, i) => i),
    tarjeta: suyos.some((e) => e.tipo === 'roja')
      ? 'ro'
      : suyos.some((e) => e.tipo === 'amarilla')
        ? 'am'
        : null,
    sale: suyos.find((e) => e.tipo === 'cambio')?.minuto ?? null,
    entra:
      j.id === null
        ? null
        : (eventos.find((e) => e.tipo === 'cambio' && e.entra?.id === j.id)?.minuto ?? null),
  };
}

/** Dónde va cada titular sobre el campo, en tanto por ciento. En móvil el campo va de pie. */
export function enElCampo(
  alineacion: Alineacion,
  equipo: 0 | 1,
  movil: boolean,
  eventos: Evento[],
) {
  const lineas = alineacion.titulares;
  return lineas.flatMap((linea, f) =>
    linea.map((j, i) => {
      const paso = (movil ? 39.5 : 36) / (lineas.length - 1 || 1);
      const fondo = (movil ? 4.5 : 6.5) + f * paso;
      const ancho = ((i + 0.5) / linea.length) * 100;
      const largo = equipo ? 100 - fondo : fondo;
      const x = movil ? (equipo ? ancho : 100 - ancho) : largo;
      const y = movil ? largo : equipo ? 100 - (8 + ancho * 0.84) : 8 + ancho * 0.84;
      // En las líneas de 5, en móvil solo cabe el apellido.
      const nombre = corto(j.nombre);
      return {
        x: x.toFixed(1),
        y: y.toFixed(1),
        dorsal: j.dorsal,
        nombre: movil && linea.length > 4 ? nombre.split(' ').at(-1) : nombre,
        ...hechos(j, eventos),
      };
    }),
  );
}

@Component({
  selector: 'app-alineaciones',
  imports: [Balon],
  template: `
    <p style="margin: 10px 0 0">{{ sistemas() }}</p>
    <div class="cp">
      <i class="me"></i><i class="ci"></i><i class="ar i"></i><i class="ar d"></i>
      @for (e of equipos(); track $index; let t = $index) {
        @for (j of e.campo; track $index; let n = $index) {
          <div
            class="ju"
            [class]="t === yo() ? 'pr' : 'ri'"
            [style.left.%]="j.x"
            [style.top.%]="j.y"
            [style.--n]="n"
          >
            <b
              >{{ j.dorsal
              }}<u>
                @for (g of j.balones; track g) {
                  <svg app-balon></svg>
                }
                @if (j.goles > 3) {
                  <span aria-hidden="true">×{{ j.goles }}</span>
                }
                @if (j.tarjeta) {
                  <span
                    class="ic"
                    [class]="j.tarjeta"
                    role="img"
                    [attr.aria-label]="j.tarjeta === 'am' ? 'Amarilla' : 'Roja'"
                  ></span>
                }</u></b
            >{{ j.nombre }}
            @if (j.goles) {
              <span class="oculto">, {{ j.goles }} {{ j.goles === 1 ? 'gol' : 'goles' }}</span>
            }
            @if (j.sale) {
              <em>Sale {{ j.sale }}′</em>
            }
          </div>
        }
      }
    </div>
    <div class="bq">
      @for (e of equipos(); track $index) {
        <div>
          <h3 class="sub">Banquillo {{ e.nombre }}</h3>
          <ul>
            @for (j of e.banquillo; track $index) {
              <li>
                <b>{{ j.dorsal }}</b> {{ j.nombre }}
                @for (g of j.balones; track g) {
                  <svg app-balon></svg>
                }
                @if (j.goles > 3) {
                  <span aria-hidden="true">×{{ j.goles }}</span>
                }
                @if (j.goles) {
                  <span class="oculto">{{ j.goles }} {{ j.goles === 1 ? 'gol' : 'goles' }}</span>
                }
                @if (j.tarjeta) {
                  <span
                    class="ic"
                    [class]="j.tarjeta"
                    role="img"
                    [attr.aria-label]="j.tarjeta === 'am' ? 'Amarilla' : 'Roja'"
                  ></span>
                }
                @if (j.entra) {
                  <small>Entra {{ j.entra }}′</small>
                }
              </li>
            }
          </ul>
        </div>
      }
    </div>
  `,
})
export class AlineacionesPartido {
  readonly alineaciones = input.required<[Alineacion, Alineacion]>();
  readonly nombres = input.required<[string, string]>();
  readonly eventos = input.required<Evento[]>();
  /** Qué equipo va con el color principal. */
  readonly yo = input.required<0 | 1>();

  private readonly movil = signal(false);

  constructor() {
    if (typeof matchMedia !== 'function') return;
    const consulta = matchMedia('(max-width: 760px)');
    const mirar = () => this.movil.set(consulta.matches);
    mirar();
    consulta.addEventListener?.('change', mirar);
    inject(DestroyRef).onDestroy(() => consulta.removeEventListener?.('change', mirar));
  }

  protected readonly sistemas = computed(() =>
    this.alineaciones()
      .map((a, t) => `${this.nombres()[t]} ${a.sistema ?? ''}`.trim())
      .join(' · '),
  );

  protected readonly equipos = computed(() =>
    this.alineaciones().map((a, t) => ({
      nombre: this.nombres()[t],
      campo: enElCampo(a, t as 0 | 1, this.movil(), this.eventos()),
      // Primero los que entraron, por minuto.
      banquillo: a.banquillo
        .map((j) => ({ dorsal: j.dorsal, nombre: corto(j.nombre), ...hechos(j, this.eventos()) }))
        .sort((x, y) => parseInt(x.entra ?? '999', 10) - parseInt(y.entra ?? '999', 10)),
    })),
  );
}
