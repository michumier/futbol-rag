import { Component, computed, input } from '@angular/core';
import { ChatOrigen } from './api';
import { comprobado, fecha } from './formato';

const WEBS: Record<ChatOrigen['fuente'], string> = {
  'football-data.co.uk': 'https://www.football-data.co.uk/',
  TheSportsDB: 'https://www.thesportsdb.com/',
  Highlightly: 'https://highlightly.net/',
  Wikipedia: 'https://es.wikipedia.org/',
};

/** Fuente, fechas y avisos de un bloque de datos (resultados, calendario o partido). */
@Component({
  selector: 'app-origen',
  template: `
    <p class="origen">
      Fuente: <a [href]="enlace()">{{ fuente() }}</a>
      @if (datosHasta(); as dia) {
        · Resultados hasta el {{ dia }}
      }
      · {{ cuando() }}
      @if (sinActualizar()) {
        · <strong>sin actualizar: la última recarga falló</strong>
      }
    </p>
    @if (antiguo()) {
      <p class="alerta"><strong>Dato antiguo:</strong> puede haber cambios que no se ven.</p>
    }
    @if (aviso(); as texto) {
      <p class="alerta"><strong>Aviso:</strong> {{ texto }}</p>
    }
  `,
})
export class Origen {
  readonly origen = input.required<{
    fuente: ChatOrigen['fuente'];
    datosHasta?: string | null;
    ultimaComprobacion: string | null;
    antiguo: boolean;
    aviso: string | null;
  }>();

  readonly sinActualizar = input(false);

  protected readonly fuente = computed(() => this.origen().fuente);
  protected readonly enlace = computed(() => WEBS[this.fuente()]);
  protected readonly datosHasta = computed(() => {
    const dia = this.origen().datosHasta;
    return dia ? fecha(dia) : null;
  });
  protected readonly cuando = computed(() => comprobado(this.origen().ultimaComprobacion));
  protected readonly antiguo = computed(() => this.origen().antiguo);
  protected readonly aviso = computed(() => this.origen().aviso);
}
