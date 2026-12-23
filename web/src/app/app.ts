import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { Liga } from './api';
import { estadoResource } from './estado';
import { EvolucionEquipo } from './evolucion';
import { Ficha } from './ficha';
import { Tabla } from './tabla';

@Component({
  imports: [RouterOutlet, Ficha, EvolucionEquipo, Tabla],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  protected readonly estado = estadoResource();
  protected readonly equipos: { id: string; nombre: string; liga: Liga }[] = [
    { id: 'oviedo', nombre: 'Real Oviedo', liga: 'segunda' },
    { id: 'real-madrid', nombre: 'Real Madrid', liga: 'primera' },
  ];
}
