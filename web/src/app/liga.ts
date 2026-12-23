import { Component, computed, forwardRef, inject, input, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Liga, ListaPartidos } from './api';
import { Chat } from './chat';
import { CONTEXTO_FICHA, ContextoFicha } from './contexto-ficha';
import { Escudo } from './escudo';
import { Fallo } from './fallo';
import { agrupar } from './grupos';
import { Origen } from './origen';
import { clave, cruce, marcador } from './partido';
import { recursoVivo } from './recurso';
import { Tabla } from './tabla';

@Component({
  selector: 'app-liga',
  imports: [Chat, Escudo, Fallo, Origen, RouterLink, RouterOutlet, Tabla],
  providers: [{ provide: CONTEXTO_FICHA, useExisting: forwardRef(() => PaginaLiga) }],
  template: `
    <div class="b tit">
      <h1>{{ liga() === 'primera' ? 'Primera' : 'Segunda' }}</h1>
    </div>
    <div class="b dosl">
      <section><app-tabla [liga]="liga()" /></section>
      <section>
        <h2>Partidos</h2>
        @if (lista.valor(); as l) {
          @if (lista.fallo()) {
            <app-fallo
              que="los partidos"
              [conservado]="true"
              [error]="lista.fallo()"
              (reintentar)="lista.recargar()"
            />
          }
          <app-origen [origen]="l.datos" [sinActualizar]="!!lista.fallo()" />
          @if (grupo(); as g) {
            <div class="elige">
              <button
                type="button"
                aria-label="Anterior"
                [disabled]="posicion() === 0"
                (click)="pasar(-1, selector)"
              >
                ←
              </button>
              <select
                #selector
                aria-label="Jornada o día"
                (change)="elegir($any($event.target).value)"
              >
                @for (x of grupos(); track x.clave) {
                  <option [value]="x.clave" [selected]="x.clave === g.clave">{{ x.nombre }}</option>
                }
              </select>
              <button
                type="button"
                aria-label="Siguiente"
                [disabled]="posicion() === grupos().length - 1"
                (click)="pasar(1, selector)"
              >
                →
              </button>
            </div>
            <ul class="partidos">
              @for (p of g.partidos; track clave(p); let n = $index) {
                <li>
                  <a
                    [style.--n]="n"
                    [routerLink]="['partido', p.local.equipo.id, p.visitante.equipo.id]"
                    [state]="{ panel: true }"
                    queryParamsHandling="preserve"
                    [attr.aria-label]="cruce(p)"
                  >
                    <span
                      >{{ p.local.equipo.nombre }} <app-escudo [equipo]="p.local.equipo"
                    /></span>
                    <b>{{ marcador(p) }}</b>
                    <span
                      ><app-escudo [equipo]="p.visitante.equipo" />
                      {{ p.visitante.equipo.nombre }}</span
                    >
                  </a>
                </li>
              }
            </ul>
          } @else {
            <p>Todavía no se ha jugado ningún partido.</p>
          }
        } @else if (lista.fallo()) {
          <app-fallo que="los partidos" [error]="lista.fallo()" (reintentar)="lista.recargar()" />
        } @else {
          <p role="status">Cargando los partidos…</p>
        }
      </section>
    </div>
    <section class="b bloque">
      <app-chat />
    </section>
    <router-outlet />
  `,
})
export class PaginaLiga implements ContextoFicha {
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);

  readonly liga = input.required<Liga>();
  /** El grupo elegido, de la dirección. */
  readonly ver = input<string>();

  readonly equipoId = signal(null).asReadonly();
  protected readonly lista = recursoVivo<ListaPartidos>(
    () => `/api/clasificacion/${this.liga()}/partidos`,
  );
  readonly partidos = computed(() => this.lista.valor()?.partidos ?? []);
  protected readonly grupos = computed(() => agrupar(this.partidos()));

  protected readonly posicion = computed(() => {
    const grupos = this.grupos();
    const elegido = grupos.findIndex((g) => g.clave === this.ver());
    if (elegido >= 0) return elegido;
    // El del último partido jugado, que no siempre es la jornada más alta.
    const ultimo = this.partidos().at(-1);
    return grupos.findIndex((g) => !!ultimo && g.partidos.includes(ultimo));
  });
  protected readonly grupo = computed(() => this.grupos()[this.posicion()]);

  protected readonly clave = clave;
  protected readonly cruce = cruce;
  protected readonly marcador = marcador;

  protected pasar(paso: -1 | 1, selector: HTMLSelectElement) {
    const i = this.posicion() + paso;
    // En el extremo el botón se desactiva: el foco no puede quedarse en él.
    if (i === 0 || i === this.grupos().length - 1) selector.focus();
    this.elegir(this.grupos()[i].clave);
  }

  protected elegir(ver: string) {
    this.router.navigate([], { relativeTo: this.ruta, queryParams: { ver }, replaceUrl: true });
  }
}
