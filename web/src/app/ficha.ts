import { Component, input } from '@angular/core';
import { FichaEquipo, LadoPartido, Resumen } from './api';
import { Escudo } from './escudo';
import { Fallo } from './fallo';
import { cifra, fechaHora, fechaHoraLarga, xg } from './formato';
import { Origen } from './origen';
import { recursoVivo } from './recurso';

const RESULTADOS = { V: 'Victoria', E: 'Empate', D: 'Derrota' } as const;

@Component({
  selector: 'app-ficha',
  imports: [Escudo, Fallo, Origen],
  templateUrl: './ficha.html',
})
export class Ficha {
  readonly equipoId = input.required<string>();
  protected readonly ficha = recursoVivo<FichaEquipo>(() => `/api/equipos/${this.equipoId()}`);

  protected readonly resultados = RESULTADOS;
  protected readonly fechaHora = fechaHora;
  protected readonly fechaHoraLarga = fechaHoraLarga;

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

  protected readonly filasPartido: { nombre: string; valor: (l: LadoPartido) => string }[] = [
    { nombre: 'Goles', valor: (l) => cifra(l.goles) },
    { nombre: 'Goles al descanso', valor: (l) => cifra(l.golesDescanso) },
    { nombre: 'xG', valor: (l) => xg(l.xg) },
    { nombre: 'Tiros', valor: (l) => cifra(l.tiros) },
    { nombre: 'Tiros a puerta', valor: (l) => cifra(l.tirosPuerta) },
    { nombre: 'Faltas', valor: (l) => cifra(l.faltas) },
    { nombre: 'Córners', valor: (l) => cifra(l.corners) },
    { nombre: 'Amarillas', valor: (l) => cifra(l.amarillas) },
    { nombre: 'Rojas', valor: (l) => cifra(l.rojas) },
  ];
}
