import { Component, computed, inject, input } from '@angular/core';
import { Clasificacion, Liga } from './api';
import { Cambio } from './cambio';
import { Escudo } from './escudo';
import { Fallo } from './fallo';
import { conSigno } from './formato';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

@Component({
  selector: 'app-tabla',
  imports: [Escudo, Fallo, Origen],
  template: `
    <h2>Clasificación de {{ nombre() }}</h2>
    @if (tabla.valor(); as t) {
      @if (tabla.fallo()) {
        <app-fallo
          [que]="'la clasificación de ' + nombre()"
          [conservado]="true"
          [error]="tabla.fallo()"
          (reintentar)="tabla.recargar()"
        />
      }
      <app-origen [origen]="t.datos" [sinActualizar]="!!tabla.fallo()" />
      @if (t.datos.datosHasta === null) {
        <p>Todavía no hay datos.</p>
      } @else {
        <p>Tabla calculada con los resultados; no incluye sanciones.</p>
        <div class="desliza" tabindex="0" role="region" [attr.aria-label]="'Tabla de ' + nombre()">
          <table class="liga">
            <caption class="oculto">
              Clasificación de
              {{
                nombre()
              }}
              {{
                t.temporada
              }}
            </caption>
            <thead>
              <tr>
                <th scope="col" class="num"><abbr title="Posición">Pos</abbr></th>
                <th scope="col">Equipo</th>
                <th scope="col" class="num"><abbr title="Partidos jugados">PJ</abbr></th>
                <th scope="col" class="num"><abbr title="Puntos">Pts</abbr></th>
                <th scope="col" class="num"><abbr title="Goles a favor">GF</abbr></th>
                <th scope="col" class="num"><abbr title="Goles en contra">GC</abbr></th>
                <th scope="col" class="num"><abbr title="Diferencia de goles">DG</abbr></th>
              </tr>
            </thead>
            <tbody>
              @for (f of t.equipos; track f.equipo.id) {
                <tr [class.seguido]="seguido(f.equipo.id)">
                  <td class="num">{{ f.posicion }}</td>
                  <th scope="row">
                    <app-escudo [equipo]="f.equipo" />
                    @if (seguido(f.equipo.id)) {
                      <a
                        [href]="'/' + f.equipo.id"
                        (click)="cambio.ir($event, '/' + f.equipo.id)"
                        >{{ f.equipo.nombre }}</a
                      >
                    } @else {
                      {{ f.equipo.nombre }}
                    }
                    @if (f.desempatePendiente) {
                      <span aria-hidden="true">*</span>
                      <span class="oculto">(desempate pendiente)</span>
                    }
                  </th>
                  <td class="num">{{ f.jugados }}</td>
                  <td class="num">{{ f.puntos }}</td>
                  <td class="num">{{ f.golesFavor }}</td>
                  <td class="num">{{ f.golesContra }}</td>
                  <td class="num">{{ conSigno(f.diferencia) }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        @if (hayDesempate()) {
          <p>
            * Empatado a puntos con un equipo contra el que ya ha jugado los dos partidos: la tabla
            oficial puede ordenarlos de otra forma.
          </p>
        }
      }
    } @else if (tabla.fallo()) {
      <app-fallo
        [que]="'la clasificación de ' + nombre()"
        [error]="tabla.fallo()"
        (reintentar)="tabla.recargar()"
      />
    } @else {
      <p role="status">Cargando la clasificación…</p>
    }
  `,
})
export class Tabla {
  readonly liga = input.required<Liga>();

  protected readonly cambio = inject(Cambio);
  protected seguido(id: string): boolean {
    return id === 'oviedo' || id === 'real-madrid';
  }

  protected readonly tabla = recursoVivo<Clasificacion>(() => `/api/clasificacion/${this.liga()}`);
  protected readonly nombre = computed(() => (this.liga() === 'primera' ? 'Primera' : 'Segunda'));
  protected readonly hayDesempate = computed(
    () => this.tabla.valor()?.equipos.some((f) => f.desempatePendiente) ?? false,
  );
  protected readonly conSigno = conSigno;
}
