import { Component } from '@angular/core';

@Component({
  // Atributo sobre un <svg>: así no hay un elemento de más que rompa la maquetación.
  selector: 'svg[app-balon]',
  template: `
    <svg:circle cx="10" cy="10" r="8.6" fill="#fff" stroke="#1d1238" stroke-width="2" />
    <svg:path d="M10 5.6l4.2 3-1.6 5H7.4l-1.6-5z" fill="#1d1238" />
  `,
  host: { class: 'bo', viewBox: '0 0 20 20', 'aria-hidden': 'true' },
})
export class Balon {}
