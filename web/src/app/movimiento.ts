/** Sin matchMedia (tests) se da por hecho que no hay que animar. */
export const quieto = (): boolean =>
  typeof matchMedia !== 'function' || matchMedia('(prefers-reduced-motion: reduce)').matches;
