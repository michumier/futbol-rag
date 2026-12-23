import { cifra, comprobado, fecha, fechaHora, xg } from './formato';

describe('formato', () => {
  it('no cambia de día una fecha sin hora', () => {
    expect(fecha('2026-08-15')).toBe('15 ago 2026');
    expect(fecha('2027-01-01')).toBe('1 ene 2027');
  });

  it('escribe las horas en Madrid, en verano y en invierno', () => {
    expect(fechaHora('2026-08-15T17:30:00Z')).toBe('15 ago 2026, 19:30');
    expect(fechaHora('2026-12-31T23:30:00Z')).toBe('1 ene 2027, 00:30');
  });

  it('escribe siempre la fecha de la comprobación, aunque sea de hoy', () => {
    expect(comprobado('2026-08-15T22:30:00Z')).toBe('Comprobado el 16 ago 2026 a las 00:30');
    expect(comprobado(new Date().toISOString())).not.toContain('hoy');
    expect(comprobado(null)).toBe('Sin ninguna comprobación correcta');
  });

  it('pone una raya, nunca un cero, si falta el dato', () => {
    expect(xg(null)).toBe('—');
    expect(cifra(null)).toBe('—');
    expect(xg(0)).toBe('0,00');
  });
});
