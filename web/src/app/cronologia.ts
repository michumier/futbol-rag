import { Component, computed, input } from '@angular/core';
import { Evento } from './api';
import { Balon } from './balon';
import { corto } from './partido';

export const esGol = (e: Evento): boolean =>
  e.tipo === 'gol' || e.tipo === 'penalti' || e.tipo === 'propia';

const TEXTOS: Partial<Record<Evento['tipo'], string>> = {
  penalti: 'De penalti',
  propia: 'En propia puerta',
  'penalti-fallado': 'Penalti fallado',
  'gol-anulado': 'Gol anulado por el VAR',
};

/** Las líneas de la cronología: marcador parcial de cada gol y dónde cae el descanso. */
export function lineas(eventos: Evento[], descanso: string) {
  const parcial = { local: 0, visitante: 0 };
  let partido = false;
  const filas = eventos.map((e) => {
    const antes = !partido && parseInt(e.minuto, 10) > 45;
    if (antes) partido = true;
    const gol = esGol(e);
    if (gol) parcial[e.lado]++;
    const detalle = [
      gol ? `${parcial.local}–${parcial.visitante}` : '',
      TEXTOS[e.tipo] ?? '',
      e.asistencia ? `Asistencia de ${corto(e.asistencia.nombre)}` : '',
      e.tipo === 'roja' ? 'Expulsado' : '',
    ]
      .filter(Boolean)
      .join(' · ');
    return {
      descanso: antes ? descanso : null,
      gol,
      tarjeta: e.tipo === 'amarilla' ? 'am' : e.tipo === 'roja' ? 'ro' : null,
      cambio: e.tipo === 'cambio',
      visitante: e.lado === 'visitante',
      minuto: `${e.minuto}′`,
      nombre: corto(e.jugador.nombre),
      entra: e.entra ? corto(e.entra.nombre) : '¿?',
      detalle,
    };
  });
  return { filas, final: partido ? null : descanso };
}

@Component({
  selector: 'app-cronologia',
  imports: [Balon],
  template: `
    <ol class="cr">
      @for (f of datos().filas; track $index) {
        @if (f.descanso) {
          <li class="de">{{ f.descanso }}</li>
        }
        <li [class.gl]="f.gol">
          @if (f.visitante) {
            <span></span><span class="mi">{{ f.minuto }}</span>
          }
          <div [class]="f.visitante ? 'v' : 'a'">
            @if (f.cambio) {
              Entra <b>{{ f.entra }}</b><small>Sale {{ f.nombre }}</small>
            } @else {
              @if (f.visitante) {
                @if (f.gol) {
                  <svg app-balon></svg>
                } @else if (f.tarjeta) {
                  <span
                    class="ic"
                    [class]="f.tarjeta"
                    role="img"
                    [attr.aria-label]="f.tarjeta === 'am' ? 'Amarilla' : 'Roja'"
                  ></span>
                }
              }
              <b>{{ f.nombre }}</b>
              @if (!f.visitante) {
                @if (f.gol) {
                  <svg app-balon></svg>
                } @else if (f.tarjeta) {
                  <span
                    class="ic"
                    [class]="f.tarjeta"
                    role="img"
                    [attr.aria-label]="f.tarjeta === 'am' ? 'Amarilla' : 'Roja'"
                  ></span>
                }
              }
              <small>{{ f.detalle }}</small>
            }
          </div>
          @if (!f.visitante) {
            <span class="mi">{{ f.minuto }}</span>
          }
        </li>
      }
      @if (datos().final) {
        <li class="de">{{ datos().final }}</li>
      }
    </ol>
  `,
})
export class Cronologia {
  readonly eventos = input.required<Evento[]>();
  readonly descanso = input.required<string>();
  protected readonly datos = computed(() => lineas(this.eventos(), this.descanso()));
}
