import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { ChatConsulta, ChatError, ChatFin, ChatPeticion } from './api';
import { EventoFlujo, leerFlujo } from './flujo';

export const SIN_CLAVE =
  'El chat no está configurado: falta la clave de NVIDIA. El resto de la web funciona igual.';
export const SOLO_DATOS = 'No he podido redactar la respuesta. Estos son los datos:';
export const SOLO_TEXTOS = 'No he podido redactar la respuesta. Esto es lo más parecido que he leído:';
export const CORTADA = 'La respuesta se ha cortado aquí. Los datos completos están debajo.';

export interface Turno {
  id: number;
  pregunta: string;
  /** El de la página desde la que se preguntó: reintentar no lo cambia. */
  equipo: string | null;
  estado: 'enviada' | 'buscando' | 'fin' | 'error' | 'parada';
  titulos: string[];
  consultas: ChatConsulta[];
  frases: string[];
  fin: ChatFin | null;
  /** `codigo` es null si el fallo no lo cuenta el flujo (conexión, 429…). */
  error: { codigo: ChatError['codigo'] | null; mensaje: string } | null;
}

/** La respuesta entera, para leerla de una vez. Los datos, solo si salen desplegados. */
function enVozAlta(t: Turno): string {
  const soloDatos = t.fin?.resultado === 'solo-datos';
  const consultas = t.consultas.flatMap((c) => [
    `${c.articulo ? 'He leído' : 'He consultado'}: ${c.titulo}.`,
    ...(c.abierta || soloDatos ? c.datos.map((d) => `${d.etiqueta}: ${d.valor}.`) : []),
  ]);
  return [
    soloDatos ? (t.consultas[0]?.articulo ? SOLO_TEXTOS : SOLO_DATOS) : t.frases.join(' '),
    t.fin?.resultado === 'cortada' ? CORTADA : '',
    t.error?.mensaje ?? '',
    t.fin?.opciones.length ? `Opciones: ${t.fin.opciones.join(', ')}.` : '',
    ...consultas,
  ]
    .filter(Boolean)
    .join(' ');
}

/** La conversación del chat: sigue al cambiar de página y solo hay una respuesta en marcha. */
@Injectable({ providedIn: 'root' })
export class Conversacion {
  private readonly lista = signal<Turno[]>([]);
  private readonly voz = signal('');
  private readonly enMarcha = signal<{ id: number; control: AbortController } | null>(null);
  private ultimoId = 0;

  readonly turnos = this.lista.asReadonly();
  /** Lo que anuncia el lector de pantalla. */
  readonly anuncio = this.voz.asReadonly();
  readonly ocupada = computed(() => this.enMarcha() !== null);

  constructor() {
    inject(DestroyRef).onDestroy(() => this.enMarcha()?.control.abort());
  }

  preguntar(pregunta: string, equipo: string | null): boolean {
    const limpia = pregunta.trim();
    if (!limpia || this.ocupada()) return false;
    this.enviar(limpia, equipo, this.lista().length);
    return true;
  }

  /** Vuelve a preguntar lo de un turno parado o fallido, y lo sustituye. */
  reintentar(id: number): void {
    const i = this.lista().findIndex((t) => t.id === id);
    if (i < 0 || this.ocupada()) return;
    const { pregunta, equipo } = this.lista()[i];
    this.enviar(pregunta, equipo, i);
  }

  parar(): void {
    const actual = this.enMarcha();
    if (!actual) return;
    this.enMarcha.set(null);
    actual.control.abort();
    this.cambiar(actual.id, () => ({ estado: 'parada' }));
    this.voz.set('Parada.');
  }

  /** `i` es el hueco del hilo: al final, o el del turno que se reintenta. */
  private enviar(pregunta: string, equipo: string | null, i: number): void {
    const historial = this.lista()
      .slice(0, i)
      .filter((t) => t.estado === 'fin')
      .slice(-4)
      .map((t) => ({
        pregunta: t.pregunta,
        consultas: t.consultas.map(({ herramienta, parametros }) => ({ herramienta, parametros })),
      }));
    const turno: Turno = {
      id: ++this.ultimoId,
      pregunta,
      equipo,
      estado: 'enviada',
      titulos: [],
      consultas: [],
      frases: [],
      fin: null,
      error: null,
    };
    this.lista.update((l) => [...l.slice(0, i), turno, ...l.slice(i + 1)]);
    const control = new AbortController();
    this.enMarcha.set({ id: turno.id, control });
    this.voz.set('');
    void this.pedir(turno.id, { pregunta, equipo, historial }, control.signal);
  }

  private async pedir(id: number, peticion: ChatPeticion, signal: AbortSignal): Promise<void> {
    let fallo = 'No se puede conectar con el chat.';
    try {
      const respuesta = await fetch('/api/chat', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(peticion),
        signal,
      });
      if (!respuesta.ok || !respuesta.body) {
        const problema = (await respuesta.json().catch(() => null)) as { detail?: unknown } | null;
        fallo =
          typeof problema?.detail === 'string'
            ? problema.detail
            : 'El chat no responde ahora mismo.';
      } else {
        fallo = 'Se ha cortado la conexión.';
        await leerFlujo(respuesta.body, (e) => signal.aborted || this.recibir(id, e));
      }
    } catch {
      // El mensaje ya está puesto según hasta dónde se llegó.
    }
    // Sin `fin` ni `error` y sin haberla parado: es un fallo.
    if (!signal.aborted && this.enMarcha()?.id === id) {
      this.acabar(id, { estado: 'error', error: { codigo: null, mensaje: fallo } });
    }
  }

  /** Devuelve true cuando la respuesta ha terminado. Un evento desconocido se ignora. */
  private recibir(id: number, { nombre, datos }: EventoFlujo): boolean {
    if (nombre === 'buscando') {
      const { titulos } = JSON.parse(datos);
      this.cambiar(id, () => ({ estado: 'buscando', titulos }));
      this.voz.set(`Buscando: ${titulos.join(', ')}`);
    } else if (nombre === 'fuentes') {
      const { consultas } = JSON.parse(datos);
      this.cambiar(id, () => ({ consultas }));
    } else if (nombre === 'texto') {
      const { texto } = JSON.parse(datos);
      this.cambiar(id, (t) => ({ frases: [...t.frases, texto] }));
    } else if (nombre === 'fin') {
      this.acabar(id, { estado: 'fin', fin: JSON.parse(datos) });
      return true;
    } else if (nombre === 'error') {
      this.acabar(id, { estado: 'error', error: JSON.parse(datos) });
      return true;
    }
    return false;
  }

  private acabar(id: number, cambios: Partial<Turno>): void {
    this.enMarcha.set(null);
    this.cambiar(id, () => cambios);
    const turno = this.lista().find((t) => t.id === id);
    if (turno) this.voz.set(enVozAlta(turno));
  }

  private cambiar(id: number, cambios: (t: Turno) => Partial<Turno>): void {
    this.lista.update((l) => l.map((t) => (t.id === id ? { ...t, ...cambios(t) } : t)));
  }
}
