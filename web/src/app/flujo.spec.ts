import { EventoFlujo, lectorDeEventos, leerFlujo } from './flujo';

describe('leer el flujo de eventos', () => {
  const recoger = () => {
    const eventos: EventoFlujo[] = [];
    return { eventos, leer: lectorDeEventos((e) => void eventos.push(e)) };
  };

  it('junta un evento partido y separa los que llegan juntos', () => {
    const { eventos, leer } = recoger();
    for (const trozo of ['ev', 'ent: texto\nda', 'ta: {"a":1}\n', '\n']) leer(trozo);
    leer(': sigo\n\nevent: texto\ndata: 2\n\nevent: fin\ndata: 3\n\nevent: a medias\n');

    expect(eventos).toEqual([
      { nombre: 'texto', datos: '{"a":1}' },
      { nombre: 'texto', datos: '2' },
      { nombre: 'fin', datos: '3' },
    ]);
  });

  it('admite \\r\\n partido y sin espacio tras los dos puntos', () => {
    const { eventos, leer } = recoger();
    leer('event:texto\r');
    leer('\ndata:hola\r\n\r');
    leer('\n');
    expect(eventos).toEqual([{ nombre: 'texto', datos: 'hola' }]);
  });

  it('no rompe una letra con tilde cortada entre dos trozos', async () => {
    const bytes = new TextEncoder().encode('event: texto\ndata: Córners en León: 1.º\n\n');
    const cuerpo = new ReadableStream<Uint8Array>({
      start(c) {
        // Byte a byte: todas las letras de dos bytes quedan partidas.
        for (const b of bytes) c.enqueue(Uint8Array.of(b));
        c.close();
      },
    });
    const eventos: EventoFlujo[] = [];
    await leerFlujo(cuerpo, (e) => void eventos.push(e));
    expect(eventos).toEqual([{ nombre: 'texto', datos: 'Córners en León: 1.º' }]);
  });

  it('deja de leer cuando se le dice', async () => {
    const cancelar = vi.fn();
    const cuerpo = new ReadableStream<Uint8Array>({
      start: (c) => c.enqueue(new TextEncoder().encode('data: 1\n\ndata: 2\n\n')),
      cancel: cancelar,
    });
    const eventos: EventoFlujo[] = [];
    await leerFlujo(cuerpo, (e) => eventos.push(e) > 0);
    expect(eventos).toHaveLength(1);
    expect(cancelar).toHaveBeenCalled();
  });
});
