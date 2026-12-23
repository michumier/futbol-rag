import { InjectionToken, Signal } from '@angular/core';
import { PartidoJugado } from './api';

/** Lo que la página de debajo le cuenta a la ficha abierta encima. */
export interface ContextoFicha {
  /** Desde qué equipo se cuenta; null es neutral (la liga). */
  equipoId: Signal<string | null>;
  /** La lista por la que se mueven «anterior» y «siguiente». */
  partidos: Signal<PartidoJugado[]>;
}

export const CONTEXTO_FICHA = new InjectionToken<ContextoFicha>('contexto-ficha');
