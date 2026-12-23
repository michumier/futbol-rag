import { DOCUMENT, Injectable, inject } from '@angular/core';
import { NavigationStart, Router } from '@angular/router';
import { quieto } from './movimiento';

export type Colores = 'oviedo' | 'real-madrid';

export const coloresDe = (url: string): Colores =>
  /^\/(real-madrid|liga\/primera)([/?#]|$)/.test(url) ? 'real-madrid' : 'oviedo';

const FONDO: Record<Colores, string> = { oviedo: '#0a47a9', 'real-madrid': '#fff' };

/**
 * Cambia de página. Si cambian los colores, un círculo del color nuevo crece desde lo pulsado, se
 * cambia de página por debajo y se desvanece. Pase lo que pase, el círculo se quita. Si mientras
 * crece el usuario navega a otro sitio (un partido, atrás), manda eso y este cambio se olvida.
 */
@Injectable({ providedIn: 'root' })
export class Cambio {
  private readonly router = inject(Router);
  private readonly documento = inject(DOCUMENT);
  private turno = 0;

  async ir(evento: MouseEvent, url: string): Promise<void> {
    if (evento.button || evento.ctrlKey || evento.metaKey || evento.shiftKey || evento.altKey) {
      return;
    }
    evento.preventDefault();
    const mio = ++this.turno;
    const raiz = this.documento.documentElement;
    const tinta = this.documento.getElementById('tinta');
    const destino = coloresDe(url);
    const navegar = async () => {
      await this.router.navigateByUrl(url);
      raiz.scrollTop = 0;
    };
    tinta?.getAnimations?.().forEach((a) => a.cancel());
    if (!tinta?.animate || quieto() || destino === (raiz.dataset['eq'] ?? 'oviedo')) {
      await navegar();
      return;
    }

    const r = (evento.currentTarget as Element).getBoundingClientRect();
    const centro = `${r.left + r.width / 2}px ${r.top + r.height / 2}px`;
    tinta.style.background = FONDO[destino];
    let interrumpido = false;
    const otra = this.router.events.subscribe((e) => {
      if (e instanceof NavigationStart) {
        interrumpido = true;
        tinta.getAnimations().forEach((a) => a.cancel());
      }
    });
    try {
      await acabada(
        tinta.animate(
          [{ clipPath: `circle(0 at ${centro})` }, { clipPath: `circle(150vmax at ${centro})` }],
          { duration: 520, easing: 'cubic-bezier(.6,0,.3,1)', fill: 'forwards' },
        ),
        520,
      );
      otra.unsubscribe();
      if (mio !== this.turno || interrumpido) return;
      await navegar();
      await acabada(
        tinta.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 260, fill: 'forwards' }),
        260,
      );
    } finally {
      otra.unsubscribe();
      if (mio === this.turno) tinta.getAnimations().forEach((a) => a.cancel());
    }
  }
}

/** Con la pestaña oculta la animación puede no acabar nunca: se le pone un tope. */
function acabada(animacion: Animation, ms: number): Promise<unknown> {
  const tope = new Promise((listo) => setTimeout(listo, ms + 150));
  return Promise.race([animacion.finished.catch(() => undefined), tope]);
}
