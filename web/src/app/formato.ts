const MADRID = 'Europe/Madrid';

const fechaUtc = new Intl.DateTimeFormat('es-ES', { timeZone: 'UTC', dateStyle: 'medium' });
const diaMadrid = new Intl.DateTimeFormat('es-ES', { timeZone: MADRID, dateStyle: 'medium' });
const diaLargoMadrid = new Intl.DateTimeFormat('es-ES', {
  timeZone: MADRID,
  weekday: 'long',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
});
const horaMadrid = new Intl.DateTimeFormat('es-ES', {
  timeZone: MADRID,
  hour: '2-digit',
  minute: '2-digit',
});
const decimales = new Intl.NumberFormat('es-ES', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

/** Fecha sin hora (AAAA-MM-DD): se lee y se escribe en UTC para que no cambie de día. */
export function fecha(dia: string): string {
  return fechaUtc.format(new Date(`${dia}T00:00:00Z`));
}

/** Instante en UTC, escrito en hora de Madrid. */
export function fechaHora(instante: string): string {
  const d = new Date(instante);
  return `${diaMadrid.format(d)}, ${horaMadrid.format(d)}`;
}

export function fechaHoraLarga(instante: string): string {
  const d = new Date(instante);
  return `${diaLargoMadrid.format(d)}, ${horaMadrid.format(d)}`;
}

/** Siempre con la fecha: un «hoy» dejaría de ser verdad con la pestaña abierta. */
export function comprobado(instante: string | null): string {
  if (instante === null) return 'Sin ninguna comprobación correcta';
  const d = new Date(instante);
  return `Comprobado el ${diaMadrid.format(d)} a las ${horaMadrid.format(d)}`;
}

export const cifra = (n: number | null): string => (n === null ? '—' : String(n));

export const xg = (n: number | null): string => (n === null ? '—' : decimales.format(n));

export const conSigno = (n: number): string => (n > 0 ? `+${n}` : String(n));
