import { Location } from '@angular/common';
import {
  Component,
  DOCUMENT,
  DestroyRef,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import { ActivatedRoute, Router } from '@angular/router';
import { AlineacionesPartido } from './alineaciones';
import { Alineacion, FichaPartido, LadoFicha, LadoPartido, Media } from './api';
import { CONTEXTO_FICHA } from './contexto-ficha';
import { Cronologia, esGol } from './cronologia';
import { Escudo } from './escudo';
import { Fallo } from './fallo';
import { diaSemana, fechaHora, hora, num } from './formato';
import { Origen } from './origen';
import { PUNTOS, corto, resultado } from './partido';
import { recursoVivo } from './recurso';
import { relato } from './relato';

const FILAS: [string, keyof LadoPartido, number][] = [
  ['Goles esperados (xG)', 'xg', 2],
  ['Tiros', 'tiros', 0],
  ['Tiros a puerta', 'tirosPuerta', 0],
  ['Córners', 'corners', 0],
  ['Faltas', 'faltas', 0],
  ['Amarillas', 'amarillas', 0],
  ['Rojas', 'rojas', 0],
];

const MEDIAS: [string, keyof Media, number][] = [
  ['Goles esperados (xG)', 'xg', 2],
  ['Tiros', 'tiros', 0],
  ['Tiros a puerta', 'tirosPuerta', 0],
  ['Córners', 'corners', 0],
];

/** El partido frente a la media de ese equipo en la temporada. */
function frenteAMedia(lado: LadoFicha) {
  return MEDIAS.map(([nombre, k, d]) => {
    const x = lado.cifras[k];
    const m = lado.media[k];
    let nota = 'Sin media';
    if (m !== null) {
      const q = x !== null && m ? Math.round((x / m - 1) * 100) : 0;
      const contra =
        x === null
          ? ''
          : `: ${Math.abs(q) < 5 ? 'lo habitual' : `un ${Math.abs(q)} % ${q > 0 ? 'más' : 'menos'}`}`;
      nota = `Su media es ${num(m, k === 'xg' ? 2 : 1)}${contra}`;
    }
    return { nombre, valor: num(x, d), nota };
  });
}

/** Los goles de un lado, agrupados por jugador (por id; sin id, por nombre). */
function goleadores(f: FichaPartido, lado: 'local' | 'visitante') {
  const grupos = new Map<number | string, { nombre: string; minutos: string[] }>();
  for (const e of f.detalle.cronologia.eventos) {
    if (e.lado !== lado || !esGol(e)) continue;
    const quien = e.jugador.id ?? e.jugador.nombre;
    const grupo = grupos.get(quien) ?? { nombre: corto(e.jugador.nombre), minutos: [] };
    const nota = e.tipo === 'penalti' ? ' (p)' : e.tipo === 'propia' ? ' (pp)' : '';
    grupo.minutos.push(`${e.minuto}′${nota}`);
    grupos.set(quien, grupo);
  }
  return [...grupos.values()].map((g) => `${g.nombre} ${g.minutos.join(', ')}`);
}

const SIN_CRONOLOGIA = {
  pendiente: 'Todavía no tenemos el minuto a minuto de este partido.',
  'no-disponible': 'La fuente no trae bien el minuto a minuto de este partido.',
};
const SIN_ALINEACIONES = {
  pendiente: 'Todavía no tenemos las alineaciones de este partido.',
  'no-disponible': 'La fuente no trae bien las alineaciones de este partido.',
};

/** La ficha de un partido: un panel a pantalla completa encima de la página. */
@Component({
  selector: 'app-ficha-partido',
  imports: [AlineacionesPartido, Cronologia, Escudo, Fallo, Origen],
  templateUrl: './ficha-partido.html',
})
export class FichaPartidoPanel {
  readonly local = input.required<string>();
  readonly visitante = input.required<string>();

  private readonly contexto = inject(CONTEXTO_FICHA);
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);
  private readonly location = inject(Location);
  private readonly titulo = inject(Title);

  private readonly dialogo = viewChild.required<ElementRef<HTMLDialogElement>>('dialogo');
  private readonly botonCerrar = viewChild.required<ElementRef<HTMLButtonElement>>('cerrarBoton');
  private cerrando = false;
  private destruido = false;

  protected readonly ficha = recursoVivo<FichaPartido>(
    () => `/api/partidos/${this.local()}/${this.visitante()}`,
  );

  protected readonly indice = computed(() =>
    this.contexto
      .partidos()
      .findIndex(
        (p) => p.local.equipo.id === this.local() && p.visitante.equipo.id === this.visitante(),
      ),
  );
  protected readonly hayAnterior = computed(() => this.indice() > 0);
  protected readonly haySiguiente = computed(
    () => this.indice() >= 0 && this.indice() < this.contexto.partidos().length - 1,
  );
  /** Desde qué equipo se cuenta: solo si la página es de uno y el partido es suyo. */
  private readonly equipoId = computed(() =>
    this.indice() >= 0 ? this.contexto.equipoId() : null,
  );

  protected readonly contador = computed(() => {
    if (this.equipoId() !== null) {
      return `Partido ${this.indice() + 1} de ${this.contexto.partidos().length}`;
    }
    const p = this.contexto.partidos()[this.indice()] ?? this.ficha.valor();
    if (!p) return 'Partido';
    return p.jornada === null ? diaSemana(p.inicio) : `Jornada ${p.jornada}`;
  });

  protected readonly vista = computed(() => {
    const f = this.ficha.valor();
    if (!f) return null;
    const equipoId = this.equipoId();
    const lados = [f.local, f.visitante] as const;
    const yo: 0 | 1 = equipoId !== null && f.visitante.cifras.equipo.id === equipoId ? 1 : 0;
    const d = f.local.cifras.golesDescanso;
    const e = f.visitante.cifras.golesDescanso;
    const descanso = d === null || e === null ? 'Descanso' : `Descanso ${d}–${e}`;
    const { cronologia, alineaciones } = f.detalle;

    const filas = FILAS.map(([nombre, k, dec]) => {
      const [a, b] = lados.map((l) => l.cifras[k] as number | null);
      const m = Math.max(a ?? 0, b ?? 0) || 1;
      const ancho = (x: number) => `${x ? Math.max(1.5, (x / m) * 100) : 0}%`;
      return {
        nombre,
        a: num(a, dec),
        b: num(b, dec),
        anchoA: a === null ? null : ancho(a),
        anchoB: b === null ? null : ancho(b),
      };
    });

    const enLaTabla = lados.map((l, i) => {
      const { posicionAntes: antes, posicionDespues: despues } = l;
      const rival = lados[1 - i];
      return {
        nombre: l.cifras.equipo.nombre,
        posicion:
          antes !== null && antes !== despues ? `${antes}.º → ${despues}.º` : `${despues}.º`,
        puntos: PUNTOS[resultado(l.cifras.goles, rival.cifras.goles)],
      };
    });

    return {
      clave: `${f.local.cifras.equipo.id}/${f.visitante.cifras.equipo.id}`,
      f,
      equipoId,
      yo,
      lados: lados.map((l, i) => ({
        equipo: l.cifras.equipo,
        goleadores: goleadores(f, i ? 'visitante' : 'local'),
      })),
      marcador: `${f.local.cifras.goles}–${f.visitante.cifras.goles}`,
      linea: [
        d === null || e === null ? '' : descanso,
        `${diaSemana(f.inicio)}, ${hora(f.inicio)}`,
        f.estadio ?? '',
      ]
        .filter(Boolean)
        .join(' · '),
      relato: relato(f.local.cifras, f.visitante.cifras, equipoId),
      filas,
      tabla: equipoId === null ? enLaTabla : [enLaTabla[yo]],
      medias: (equipoId === null ? [...lados] : [lados[yo]]).map((l) => ({
        nombre: l.cifras.equipo.nombre,
        datos: frenteAMedia(l),
      })),
      descanso,
      cronologia,
      sinCronologia: cronologia.estado === 'disponible' ? null : SIN_CRONOLOGIA[cronologia.estado],
      sinAlineaciones:
        alineaciones.estado === 'disponible' ? null : SIN_ALINEACIONES[alineaciones.estado],
      alineaciones:
        alineaciones.local && alineaciones.visitante
          ? ([alineaciones.local, alineaciones.visitante] as [Alineacion, Alineacion])
          : null,
      nombres: [f.local.cifras.equipo.nombre, f.visitante.cifras.equipo.nombre] as [string, string],
      consultado: f.detalle.consultado === null ? null : fechaHora(f.detalle.consultado),
    };
  });

  constructor() {
    const documento = inject(DOCUMENT);
    const previo = documento.activeElement as HTMLElement | null;
    afterNextRender(() => {
      const d = this.dialogo().nativeElement;
      if (!d.open) d.showModal();
    });
    // Al cambiar de partido, arriba del todo.
    effect(() => {
      this.local();
      this.visitante();
      this.cerrando = false;
      const d = this.dialogo().nativeElement;
      d.scrollTop = 0;
    });
    effect(() => {
      const v = this.vista();
      if (v) this.titulo.setTitle(`${v.nombres[0]} ${v.marcador} ${v.nombres[1]} · futbol-rag`);
    });
    inject(DestroyRef).onDestroy(() => {
      this.destruido = true;
      // El foco vuelve a donde estaba. La marca avisa de que no lo ha movido el usuario.
      if (previo) previo.dataset['devuelto'] = '';
      const d = this.dialogo().nativeElement;
      if (d.open) d.close();
      if (previo?.isConnected) previo.focus({ preventScroll: true });
      delete previo?.dataset['devuelto'];
    });
  }

  protected cerrar() {
    if (this.cerrando) return;
    this.cerrando = true;
    if ((this.location.getState() as { panel?: boolean } | null)?.panel) {
      this.location.back();
    } else {
      this.router.navigate(['./'], {
        relativeTo: this.ruta.parent,
        replaceUrl: true,
        queryParamsHandling: 'preserve',
      });
    }
  }

  protected escape(evento: Event) {
    evento.preventDefault();
    this.cerrar();
  }

  /** Algunos navegadores cierran el panel aunque se anule Escape: la dirección le sigue. */
  protected cerradoSolo() {
    if (!this.destruido) this.cerrar();
  }

  protected mover(paso: -1 | 1, boton?: EventTarget | null) {
    const lista = this.contexto.partidos();
    const i = this.indice();
    const p = lista[i + paso];
    if (i < 0 || !p) return;
    // Si el botón se va a desactivar, el foco pasa a Cerrar.
    if (boton && !lista[i + 2 * paso]) this.botonCerrar().nativeElement.focus();
    const estado = this.location.getState() as { panel?: boolean } | null;
    this.router.navigate(['partido', p.local.equipo.id, p.visitante.equipo.id], {
      relativeTo: this.ruta.parent,
      replaceUrl: true,
      queryParamsHandling: 'preserve',
      state: estado?.panel ? { panel: true } : {},
    });
  }

  protected tecla(evento: KeyboardEvent) {
    // Con Alt, Ctrl, Meta o Shift son atajos del navegador.
    if (evento.altKey || evento.ctrlKey || evento.metaKey || evento.shiftKey) return;
    const paso = evento.key === 'ArrowLeft' ? -1 : evento.key === 'ArrowRight' ? 1 : null;
    if (paso === null) return;
    const foco = evento.target as HTMLElement;
    this.mover(paso, foco.matches('[data-m]') ? foco : null);
  }
}
