/** Lectura de un flujo de eventos (SSE) recibido con `fetch`. */
export interface EventoFlujo {
  nombre: string;
  datos: string;
}

/**
 * Devuelve una función a la que se le va dando el texto según llega: un evento puede venir partido
 * en varios trozos, o varios juntos. Si `alEvento` devuelve true, no se entregan más.
 */
export function lectorDeEventos(alEvento: (e: EventoFlujo) => boolean | void) {
  let resto = '';
  let nombre = '';
  let datos: string[] = [];
  let acabado = false;

  return (trozo: string): boolean => {
    resto += trozo;
    // Un \r al final puede ser la mitad de un \r\n: se espera al siguiente trozo.
    const lineas = resto.split(/\r\n|\n|\r(?!$)/);
    resto = lineas.pop()!;
    for (const linea of lineas) {
      if (acabado) break;
      if (linea === '') {
        if (datos.length) acabado = !!alEvento({ nombre, datos: datos.join('\n') });
        nombre = '';
        datos = [];
        continue;
      }
      // Los latidos empiezan por «:» y no tienen nombre de campo: se quedan fuera solos.
      const corte = linea.indexOf(':');
      const campo = corte < 0 ? linea : linea.slice(0, corte);
      const valor = corte < 0 ? '' : linea.slice(corte + 1).replace(/^ /, '');
      if (campo === 'event') nombre = valor;
      else if (campo === 'data') datos.push(valor);
    }
    return acabado;
  };
}

/** Lee el cuerpo de una respuesta hasta que se cierre o `alEvento` diga que ya está. */
export async function leerFlujo(
  cuerpo: ReadableStream<Uint8Array>,
  alEvento: (e: EventoFlujo) => boolean | void,
): Promise<void> {
  const lector = cuerpo.getReader();
  // `stream: true` guarda los bytes de una letra cortada entre dos trozos.
  const decodificador = new TextDecoder();
  const leer = lectorDeEventos(alEvento);
  for (;;) {
    const { done, value } = await lector.read();
    if (done) return;
    if (leer(decodificador.decode(value, { stream: true }))) {
      await lector.cancel().catch(() => undefined);
      return;
    }
  }
}
