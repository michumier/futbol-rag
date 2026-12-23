import { Component, computed, forwardRef, inject, input } from '@angular/core';
import { ActivatedRoute, Router, RouterOutlet } from '@angular/router';
import { Clasificacion, Evolucion, FichaEquipo, ListaPartidos, Resumen } from './api';
import { Bufanda } from './bufanda';
import { Campo } from './campo';
import { Chat } from './chat';
import { Contar } from './contar';
import { CONTEXTO_FICHA, ContextoFicha } from './contexto-ficha';
import { Escudo } from './escudo';
import { EvolucionEquipo } from './evolucion';
import { Fallo } from './fallo';
import { cifra, diaSemana, fechaHora, hora, num, xg } from './formato';
import { lema } from './lema';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

@Component({
  selector: 'app-equipo',
  imports: [Bufanda, Campo, Chat, Contar, Escudo, EvolucionEquipo, Fallo, Origen, RouterOutlet],
  providers: [{ provide: CONTEXTO_FICHA, useExisting: forwardRef(() => PaginaEquipo) }],
  templateUrl: './equipo.html',
})
export class PaginaEquipo implements ContextoFicha {
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);

  readonly equipo = input.required<string>();
  readonly equipoId = computed<string>(() => this.equipo());

  protected readonly ficha = recursoVivo<FichaEquipo>(() => `/api/equipos/${this.equipo()}`);
  protected readonly lista = recursoVivo<ListaPartidos>(
    () => `/api/equipos/${this.equipo()}/partidos`,
  );
  protected readonly evolucion = recursoVivo<Evolucion>(
    () => `/api/equipos/${this.equipo()}/evolucion`,
  );
  protected readonly tabla = recursoVivo<Clasificacion>(
    // La liga de cada equipo se conoce de antemano: así la tabla no espera a la ficha.
    () => `/api/clasificacion/${this.equipo() === 'real-madrid' ? 'primera' : 'segunda'}`,
  );

  readonly partidos = computed(() => this.lista.valor()?.partidos ?? []);
  protected readonly frase = computed(() => {
    const f = this.ficha.valor();
    return f ? lema(f, this.tabla.valor()?.equipos) : '';
  });
  /** El nombre en dos líneas: se parte por el primer espacio. */
  protected readonly nombre = computed(() => {
    const [primero, ...resto] = (this.ficha.valor()?.equipo.nombre ?? '').split(' ');
    return { primero, resto: resto.join(' ') };
  });

  protected readonly cifras = computed(() => {
    const f = this.ficha.valor();
    if (!f) return [];
    const t = f.total;
    const porPartido = (n: number) =>
      t.jugados ? `${num(n / t.jugados, 2)} por partido` : 'Sin partidos';
    return [
      { n: t.puntos, que: 'puntos', mas: `${f.casa.puntos} en casa, ${f.fuera.puntos} fuera` },
      {
        n: t.ganados,
        que: 'victorias',
        mas: `${t.empatados} empate${t.empatados === 1 ? '' : 's'} y ${t.perdidos} derrota${t.perdidos === 1 ? '' : 's'}`,
      },
      { n: t.golesFavor, que: 'goles a favor', mas: porPartido(t.golesFavor) },
      { n: t.golesContra, que: 'goles en contra', mas: porPartido(t.golesContra) },
    ];
  });

  protected readonly esperados = computed(() => {
    const t = this.ficha.valor()?.total;
    if (!t || t.xgFavor === null || t.xgContra === null) return null;
    const { golesFavor, golesContra, xgFavor, xgContra } = t;
    const dif = golesFavor - xgFavor;
    const mx = Math.max(golesFavor, golesContra, xgFavor, xgContra) || 1;
    const barra = (nombre: string, v: number, d: number, x: boolean) => ({
      nombre,
      valor: num(v, d),
      ancho: `${(v / mx) * 100}%`,
      x,
    });
    // Los goles son enteros: coinciden si el xG, con un decimal, da la misma cifra.
    const igual = Math.round(xgFavor * 10) === golesFavor * 10;
    return {
      titulo: igual
        ? 'Marca lo esperado'
        : `Marca ${num(Math.abs(dif), 1)} goles ${dif > 0 ? 'más' : 'menos'} de lo esperado`,
      lados: [
        {
          titulo: 'A favor',
          barras: [
            barra('Goles', golesFavor, 0, false),
            barra('Goles esperados (xG)', xgFavor, 1, true),
          ],
        },
        {
          titulo: 'En contra',
          barras: [
            barra('Goles', golesContra, 0, false),
            barra('Goles esperados (xG)', xgContra, 1, true),
          ],
        },
      ],
    };
  });

  protected readonly filasResumen: { nombre: string; valor: (r: Resumen) => string }[] = [
    { nombre: 'Jugados', valor: (r) => cifra(r.jugados) },
    { nombre: 'Ganados', valor: (r) => cifra(r.ganados) },
    { nombre: 'Empatados', valor: (r) => cifra(r.empatados) },
    { nombre: 'Perdidos', valor: (r) => cifra(r.perdidos) },
    { nombre: 'Puntos', valor: (r) => cifra(r.puntos) },
    { nombre: 'Goles a favor', valor: (r) => cifra(r.golesFavor) },
    { nombre: 'Goles en contra', valor: (r) => cifra(r.golesContra) },
    { nombre: 'xG a favor', valor: (r) => xg(r.xgFavor) },
    { nombre: 'xG en contra', valor: (r) => xg(r.xgContra) },
  ];

  protected readonly diaSemana = diaSemana;
  protected readonly hora = hora;
  protected readonly fechaHora = fechaHora;

  protected abrir(i: number) {
    const p = this.partidos()[i];
    this.router.navigate(['partido', p.local.equipo.id, p.visitante.equipo.id], {
      relativeTo: this.ruta,
      state: { panel: true },
    });
  }
}
