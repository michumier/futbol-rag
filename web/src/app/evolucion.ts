import { Component, input } from '@angular/core';
import { Evolucion } from './api';
import { Fallo } from './fallo';
import { fecha } from './formato';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

@Component({
  selector: 'app-evolucion',
  imports: [Fallo, Origen],
  template: `
    <h3>Evolución en la tabla</h3>
    @if (evolucion.valor(); as e) {
      @if (evolucion.fallo()) {
        <app-fallo
          que="la evolución"
          [conservado]="true"
          [error]="evolucion.fallo()"
          (reintentar)="evolucion.recargar()"
        />
      }
      <app-origen [origen]="e.datos" [sinActualizar]="!!evolucion.fallo()" />
      @if (e.datos.datosHasta === null) {
        <p>Todavía no hay datos.</p>
      } @else if (e.puntos.length === 0) {
        <p>Todavía no ha jugado.</p>
      } @else {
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
    } @else if (evolucion.fallo()) {
      <app-fallo
        que="la evolución"
        [error]="evolucion.fallo()"
        (reintentar)="evolucion.recargar()"
      />
    } @else {
      <p role="status">Cargando la evolución…</p>
    }
  `,
})
export class EvolucionEquipo {
  readonly equipoId = input.required<string>();
  protected readonly evolucion = recursoVivo<Evolucion>(
    () => `/api/equipos/${this.equipoId()}/evolucion`,
  );
  protected readonly fecha = fecha;
}
