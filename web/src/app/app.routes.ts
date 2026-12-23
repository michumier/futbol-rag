import { ActivatedRouteSnapshot, Routes } from '@angular/router';
import { Comparador } from './comparador';
import { PaginaEquipo } from './equipo';
import { FichaPartidoPanel } from './ficha-partido';
import { PaginaLiga } from './liga';
import { NoEncontrada } from './no-encontrada';

const ficha: Routes = [
  {
    path: 'partido/:local/:visitante',
    component: FichaPartidoPanel,
    title: 'Partido · futbol-rag',
  },
];

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'oviedo' },
  {
    path: 'oviedo',
    component: PaginaEquipo,
    data: { equipo: 'oviedo' },
    title: 'Real Oviedo · futbol-rag',
    children: ficha,
  },
  {
    path: 'real-madrid',
    component: PaginaEquipo,
    data: { equipo: 'real-madrid' },
    title: 'Real Madrid · futbol-rag',
    children: ficha,
  },
  {
    path: 'liga/:liga',
    component: PaginaLiga,
    canMatch: [
      (_: unknown, trozos: { path: string }[]) => /^(primera|segunda)$/.test(trozos[1]?.path),
    ],
    title: (ruta: ActivatedRouteSnapshot) =>
      `${ruta.paramMap.get('liga') === 'primera' ? 'Primera' : 'Segunda'} · futbol-rag`,
    children: ficha,
  },
  { path: 'comparador', component: Comparador, title: 'Oviedo y Madrid · futbol-rag' },
  { path: '**', component: NoEncontrada, title: 'Esta página no existe · futbol-rag' },
];
