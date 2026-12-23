import { Component, computed } from '@angular/core';
import { FichaEquipo } from './api';
import { Chat } from './chat';
import { Fallo } from './fallo';
import { num } from './formato';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

type Medida = (f: FichaEquipo) => number | null;

const porPartido = (f: FichaEquipo, n: number | null) =>
  n === null || !f.total.jugados ? null : n / f.total.jugados;

const MEDIDAS: [string, Medida][] = [
  ['Puntos', (f) => porPartido(f, f.total.puntos)],
  ['Goles a favor', (f) => porPartido(f, f.total.golesFavor)],
  ['Goles esperados (xG)', (f) => porPartido(f, f.total.xgFavor)],
  ['Goles en contra', (f) => porPartido(f, f.total.golesContra)],
  ['Tiros', (f) => (f.total.jugados ? f.media.tiros : null)],
];

/** Oviedo y Madrid, por partido. */
@Component({
  selector: 'app-comparador',
  imports: [Chat, Fallo, Origen],
  template: `
    <section class="b bloque comp">
      <h1>Oviedo y Madrid, por partido</h1>
      <p>
        Juegan en ligas distintas, así que no miden lo mismo: sirve para ver el estilo de cada uno,
        no quién es mejor.
      </p>
      @for (e of equipos; track e.nombre) {
        @if (e.recurso.fallo()) {
          <app-fallo
            [que]="'las cifras del ' + e.nombre"
            [conservado]="!!e.recurso.valor()"
            [error]="e.recurso.fallo()"
            (reintentar)="e.recurso.recargar()"
          />
        } @else if (!e.recurso.valor()) {
          <p role="status">Cargando las cifras del {{ e.nombre }}…</p>
        }
      }
      @if (equipos[0].recurso.valor() || equipos[1].recurso.valor()) {
        <div class="cmp">
          <div class="f cab">
            <div class="l a">Real Oviedo</div>
            <span></span>
            <div class="l">Real Madrid</div>
          </div>
          @for (f of filas(); track f.nombre) {
            <div class="f">
              <div class="l a">
                @if (f.a.ancho) {
                  <i [style.--w]="f.a.ancho"></i>
                }
                <span><span class="oculto">Oviedo: </span>{{ f.a.texto }}</span>
              </div>
              <span>{{ f.nombre }}</span>
              <div class="l">
                @if (f.b.ancho) {
                  <i [style.--w]="f.b.ancho"></i>
                }
                <span><span class="oculto">Madrid: </span>{{ f.b.texto }}</span>
              </div>
            </div>
          }
        </div>
      }
      @for (e of equipos; track e.nombre) {
        @if (e.recurso.valor(); as f) {
          <h2 class="sub">{{ e.nombre }}</h2>
          <app-origen [origen]="f.datos" [sinActualizar]="!!e.recurso.fallo()" />
          @if (f.datos.datosHasta === null) {
            <p>Todavía no hay datos del {{ e.nombre }}.</p>
          }
        }
      }
    </section>
    <section class="b bloque">
      <app-chat />
    </section>
  `,
})
export class Comparador {
  protected readonly equipos = [
    { nombre: 'Oviedo', recurso: recursoVivo<FichaEquipo>(() => '/api/equipos/oviedo') },
    { nombre: 'Madrid', recurso: recursoVivo<FichaEquipo>(() => '/api/equipos/real-madrid') },
  ];

  protected readonly filas = computed(() => {
    const [o, m] = this.equipos.map((e) => e.recurso.valor());
    return MEDIDAS.map(([nombre, medida]) => {
      const a = o ? medida(o) : null;
      const b = m ? medida(m) : null;
      const x = Math.max(a ?? 0, b ?? 0);
      const lado = (v: number | null) => ({
        texto: num(v, 2),
        ancho: v ? `${(v / x) * 100}%` : null,
      });
      return { nombre, a: lado(a), b: lado(b) };
    });
  });
}
