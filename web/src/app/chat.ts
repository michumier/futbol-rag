import {
  Component,
  DestroyRef,
  ElementRef,
  afterNextRender,
  afterRenderEffect,
  computed,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink, Router } from '@angular/router';
import { EstadoApi } from './api';
import { CORTADA, Conversacion, SIN_CLAVE, SOLO_DATOS, SOLO_TEXTOS, Turno } from './conversacion';
import { quieto } from './movimiento';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

const EJEMPLOS: Record<string, string[]> = {
  oviedo: [
    '¿Cuántos goles lleva el Oviedo en casa?',
    '¿Quién marcó en el último partido?',
    '¿Por qué casi desaparece el Oviedo en 2003?',
  ],
  'real-madrid': [
    '¿Cuántos goles lleva el Madrid en casa?',
    '¿Quién marcó en el último partido?',
    '¿Cuándo se inauguró el Bernabéu?',
  ],
};
/** En las páginas que no son de un equipo hay que nombrarlos. */
const EJEMPLOS_SIN_EQUIPO = [
  '¿Cuántos goles lleva el Oviedo en casa?',
  '¿Quién marcó en el último partido del Madrid?',
  '¿Cómo va el Oviedo comparado con el Madrid?',
];

/** La sección «Pregúntale» y el botón fijo que lleva a ella. */
@Component({
  selector: 'app-chat',
  imports: [Origen, RouterLink],
  template: `
    <h2 id="preguntale" tabindex="-1" #titulo>Pregúntale</h2>
    <div
      #hilo
      class="hilo"
      [attr.role]="turnos().length ? 'region' : null"
      [attr.aria-label]="turnos().length ? 'Conversación' : null"
      [attr.tabindex]="turnos().length ? 0 : null"
      (scroll)="alDesplazar()"
    >
      @for (t of turnos(); track t.id) {
        <p class="yo">{{ t.pregunta }}</p>
        <div class="el">
          @if (t.estado === 'enviada' || t.estado === 'buscando') {
            @if (!t.frases.length) {
              <p>
                {{ t.estado === 'enviada' ? 'Pensando…' : 'Buscando: ' + t.titulos.join(', ') }}
              </p>
            }
          }
          @if (t.fin?.resultado === 'solo-datos') {
            <p>{{ t.consultas[0]?.articulo ? soloTextos : soloDatos }}</p>
          } @else if (t.frases.length) {
            <p>{{ t.frases.join(' ') }}</p>
          }
          @if (t.fin?.resultado === 'cortada') {
            <p>{{ cortada }}</p>
          }
          @if (t.estado === 'parada') {
            <p>Parada.</p>
          }
          @if (t.error; as e) {
            <p>{{ e.mensaje }}</p>
          }
          @for (c of t.consultas; track $index) {
            <details [open]="c.abierta || t.fin?.resultado === 'solo-datos'">
              <summary>{{ c.articulo ? 'He leído' : 'He consultado' }}: {{ c.titulo }}</summary>
              @if (c.articulo; as a) {
                @for (d of c.datos; track $index) {
                  <blockquote>
                    <strong>{{ d.etiqueta }}</strong>
                    {{ d.valor }}
                  </blockquote>
                }
                <p class="temporada">
                  Texto de <a [href]="a.url" target="_blank" rel="noopener">«{{ a.titulo }}»</a>, de
                  Wikipedia, con licencia
                  <a href="https://creativecommons.org/licenses/by-sa/4.0/deed.es" target="_blank" rel="noopener">{{
                    a.licencia
                  }}</a>
                </p>
              } @else {
                <p class="temporada">Temporada {{ c.temporada }}</p>
                <dl>
                  @for (d of c.datos; track $index) {
                    <div>
                      <dt>{{ d.etiqueta }}</dt>
                      <dd>{{ d.valor }}</dd>
                    </div>
                  }
                </dl>
              }
            </details>
            @for (o of c.origenes; track $index) {
              <app-origen [origen]="o" />
            }
            @if (c.enlace; as e) {
              @if (interna(e.ruta)) {
                <a class="ir" [routerLink]="e.ruta" [state]="estadoEnlace(e.ruta)">{{ e.texto }} →</a>
              }
            }
          }
          @if (t.fin?.resultado === 'aclarar' && t.fin?.opciones?.length && conClave()) {
            <div class="sug">
              @for (o of t.fin!.opciones; track $index) {
                <button type="button" [disabled]="ocupada()" (click)="preguntar(t.fin!.preguntas[$index])">{{ o }}</button>
              }
            </div>
          }
          @if (reintentable(t)) {
            <button type="button" class="otra" (click)="reintentar(t)">Reintentar</button>
          }
        </div>
      }
    </div>

    @if (conClave()) {
      <div #pie>
        <form class="preg" (submit)="enviar($event)">
          <label class="oculto" for="pregunta">Tu pregunta</label>
          <input
            #cuadro
            id="pregunta"
            type="text"
            maxlength="300"
            autocomplete="off"
            enterkeyhint="send"
            placeholder="Escribe tu pregunta"
            aria-describedby="aviso-nvidia"
          />
          <button type="button" (click)="boton()">{{ ocupada() ? 'Parar' : 'Preguntar' }}</button>
        </form>
        <p class="nota" id="aviso-nvidia">
          Tu pregunta se envía a NVIDIA; si la reconozco como de historia, se queda en este
          ordenador. No escribas datos personales.
        </p>
      </div>
      @if (!turnos().length) {
        <div class="sug" role="group" aria-label="Preguntas de ejemplo">
          @for (p of ejemplos(); track p) {
            <button type="button" (click)="preguntar(p)">{{ p }}</button>
          }
        </div>
      }
    } @else {
      <p class="alerta">{{ sinClave }}</p>
    }

    <p class="oculto" role="status">{{ anuncio() }}</p>

    @if (!seccionVisible()) {
      <button type="button" class="flota" (click)="ir()">Pregúntale</button>
    }
  `,
})
export class Chat {
  private readonly conversacion = inject(Conversacion);
  private readonly router = inject(Router);

  /** El equipo de la página abierta; null en la liga y el comparador. */
  readonly equipo = input<string | null>(null);

  private readonly cuadro = viewChild<ElementRef<HTMLInputElement>>('cuadro');
  private readonly titulo = viewChild.required<ElementRef<HTMLElement>>('titulo');
  private readonly hilo = viewChild.required<ElementRef<HTMLElement>>('hilo');
  private readonly pie = viewChild<ElementRef<HTMLElement>>('pie');

  private readonly estado = recursoVivo<EstadoApi>(() => '/api/estado');
  /** Si no se sabe (cargando o fallo), se deja preguntar. */
  protected readonly conClave = computed(() => this.estado.valor()?.chat !== false);

  protected readonly turnos = this.conversacion.turnos;
  protected readonly ocupada = this.conversacion.ocupada;
  protected readonly anuncio = this.conversacion.anuncio;
  protected readonly ejemplos = computed(
    () => EJEMPLOS[this.equipo() ?? ''] ?? EJEMPLOS_SIN_EQUIPO,
  );
  protected readonly seccionVisible = signal(false);
  /** El hilo se coloca solo mientras el usuario no lo mueva. */
  private sigue = true;
  private puesto = 0;
  /** El turno que se está contestando; -1 es el último. */
  private turno = -1;
  /** La página se mueve solo si se ha preguntado desde aquí. */
  private aqui = false;
  private reciente = false;

  protected readonly sinClave = SIN_CLAVE;
  protected readonly soloDatos = SOLO_DATOS;
  protected readonly soloTextos = SOLO_TEXTOS;
  protected readonly cortada = CORTADA;

  constructor() {
    const anfitrion = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const alDestruir = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof IntersectionObserver !== 'function') return;
      const mirador = new IntersectionObserver(
        (entradas) => this.seccionVisible.set(entradas.at(-1)!.isIntersecting),
        // Con solo asomar no basta: tiene que haber entrado un poco.
        { rootMargin: '0px 0px -20% 0px' },
      );
      mirador.observe(anfitrion);
      alDestruir.onDestroy(() => mirador.disconnect());
    });
    afterRenderEffect(() => {
      this.turnos();
      this.colocarHilo();
      this.enseñarCuadro(anfitrion);
    });
  }

  protected alDesplazar() {
    this.sigue = Math.abs(this.hilo().nativeElement.scrollTop - this.puesto) < 40;
  }

  /** La pregunta arriba: así se ve el principio de la respuesta y no solo su final. */
  private colocarHilo() {
    const h = this.hilo().nativeElement;
    const pregunta = [...h.querySelectorAll('.yo')].at(this.turno);
    if (!this.sigue || !pregunta) return;
    h.scrollTop += pregunta.getBoundingClientRect().top - h.getBoundingClientRect().top - 4;
    this.puesto = h.scrollTop;
  }

  /** Lo justo para que el cuadro siga a la vista, salvo que el usuario se haya ido a otra parte. */
  private enseñarCuadro(anfitrion: HTMLElement) {
    if (!this.aqui) return;
    const { top, bottom } = anfitrion.getBoundingClientRect();
    if (this.reciente || (bottom > 0 && top < innerHeight * 0.75)) {
      this.pie()?.nativeElement.scrollIntoView?.({
        block: 'nearest',
        behavior: quieto() ? 'auto' : 'smooth',
      });
    }
    this.reciente = false;
  }

  /** Solo rutas de esta web: `//algo` llevaría a otro sitio. */
  protected interna(ruta: string): boolean {
    return ruta.startsWith('/') && !ruta.startsWith('//');
  }

  /** La ficha que cuelga de la página abierta se cierra volviendo atrás. */
  protected estadoEnlace(ruta: string): Record<string, boolean> {
    const pagina = this.router.url.split('?')[0].split('/partido/')[0];
    return ruta.startsWith(`${pagina}/partido/`) ? { panel: true } : {};
  }

  protected reintentable(t: Turno): boolean {
    if (this.ocupada() || !this.conClave()) return false;
    if (t.estado === 'parada') return true;
    const codigo = t.error?.codigo;
    return t.estado === 'error' && codigo !== 'sin-clave' && codigo !== 'clave-rechazada';
  }

  protected enviar(evento: Event) {
    evento.preventDefault();
    const cuadro = this.cuadro()!.nativeElement;
    if (this.preguntar(cuadro.value)) cuadro.value = '';
  }

  /** El mismo botón pregunta y para; Intro solo pregunta. */
  protected boton() {
    const cuadro = this.cuadro()!.nativeElement;
    if (this.ocupada()) this.conversacion.parar();
    else if (this.preguntar(cuadro.value)) cuadro.value = '';
    this.enfocar();
  }

  protected preguntar(pregunta: string): boolean {
    const enviada = this.conversacion.preguntar(pregunta, this.equipo());
    if (enviada) {
      this.alEnviar(-1);
      this.enfocar();
    }
    return enviada;
  }

  protected reintentar(t: Turno) {
    this.alEnviar(this.turnos().indexOf(t));
    this.conversacion.reintentar(t.id);
    this.enfocar();
  }

  private alEnviar(turno: number) {
    this.turno = turno;
    this.sigue = this.aqui = this.reciente = true;
  }

  protected ir() {
    this.titulo().nativeElement.scrollIntoView?.({
      behavior: quieto() ? 'auto' : 'smooth',
      block: 'start',
    });
    this.enfocar();
  }

  /** Al cuadro; sin clave no lo hay, y va al título. */
  private enfocar() {
    (this.cuadro() ?? this.titulo()).nativeElement.focus({ preventScroll: true });
  }
}
