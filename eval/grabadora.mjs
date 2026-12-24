// Se pone entre la API y el modelo. Con MODO=grabar pasa cada llamada al modelo de verdad (DESTINO) y
// guarda lo que contestó; con MODO=repetir contesta lo guardado, sin red ni cuota. Así se prueba un
// cambio en el código con respuestas reales. No sirve para medir un cambio de instrucciones.
// Guarda la pregunta y el texto con sus huecos: ni cifras ni la clave.
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { fileURLToPath } from 'node:url';

const MOTIVO = '\nTu respuesta anterior no valió: ';

const preguntaDe = (usuario) => usuario.match(/^Pregunta: (.*)$/m)?.[1] ?? '';
export const huecosDe = (texto) => texto.match(/\{[a-z0-9_.-]+\}/g) ?? [];

/** Pone a cada llamada su nombre. Al redactar cuenta también lo que se le dijo al elegir: página e historial. */
export function nombrador() {
  let contexto = '';
  return ({ messages, tools }) => {
    const [usuario, motivo] = messages.at(-1).content.split(MOTIVO);
    const pregunta = preguntaDe(usuario);
    if (tools) contexto = usuario;
    else if (preguntaDe(contexto) !== pregunta) contexto = `Pregunta: ${pregunta}`;
    return JSON.stringify([tools ? 'elegir' : 'redactar', motivo === undefined ? 1 : 2, contexto]);
  };
}

/** Los huecos que copió bien y ya no están en los datos: han cambiado, y la grabación no vale. */
export function caducados(grabada, usuario) {
  const hay = new Set(huecosDe(usuario));
  return huecosDe(grabada.texto).filter((h) => !hay.has(h) && !grabada.inventados.includes(h));
}

/** Junta los trozos de un flujo en un mensaje. */
export function juntar(cuerpo) {
  let texto = '';
  let final = null;
  for (const linea of cuerpo.split('\n')) {
    if (!linea.startsWith('data:') || linea.includes('[DONE]')) continue;
    const eleccion = JSON.parse(linea.slice(5)).choices?.[0];
    texto += eleccion?.delta?.content ?? '';
    final = eleccion?.finish_reason ?? final;
  }
  return { texto, final };
}

function servir() {
  const { MODO = 'repetir', DESTINO, CARPETA = '/grabaciones' } = process.env;
  const fichero = `${CARPETA}/respuestas.json`;
  let guardadas = {};
  try {
    guardadas = JSON.parse(readFileSync(fichero, 'utf8'));
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
  }
  const nombrar = nombrador();
  let avisos = [];

  const json = (respuesta, estado, cuerpo) => {
    respuesta.writeHead(estado, { 'Content-Type': 'application/json' });
    respuesta.end(JSON.stringify(cuerpo));
  };

  function guardar(clave, grabada) {
    guardadas[clave] = grabada;
    mkdirSync(CARPETA, { recursive: true });
    writeFileSync(fichero, JSON.stringify(guardadas, null, 1));
  }

  async function grabar(peticion, respuesta, texto, pedido, clave) {
    const real = await fetch(DESTINO.replace(/\/$/, '') + '/chat/completions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: peticion.headers.authorization ?? '' },
      body: texto,
    });
    respuesta.writeHead(real.status, { 'Content-Type': real.headers.get('content-type') ?? 'application/json' });
    // Se lee hasta el final aunque la API corte antes: la llamada ya está gastada.
    let cuerpo = '';
    const letras = new TextDecoder();
    for await (const trozo of real.body) {
      cuerpo += letras.decode(trozo, { stream: true });
      if (!respuesta.destroyed) respuesta.write(trozo);
    }
    respuesta.end();
    if (!real.ok) return;
    const usuario = pedido.messages.at(-1).content;
    let grabada;
    if (pedido.stream) {
      grabada = { ...juntar(cuerpo), llamadas: [] };
    } else {
      const eleccion = JSON.parse(cuerpo).choices[0];
      grabada = {
        texto: eleccion.message.content ?? '',
        final: eleccion.finish_reason,
        llamadas: (eleccion.message.tool_calls ?? []).map((l) => l.function),
      };
    }
    const hay = new Set(huecosDe(usuario));
    guardar(clave, {
      modelo: pedido.model,
      fecha: new Date().toISOString().slice(0, 10),
      ...grabada,
      inventados: huecosDe(grabada.texto).filter((h) => !hay.has(h)),
    });
  }

  function repetir(respuesta, pedido, clave) {
    const grabada = guardadas[clave];
    const usuario = pedido.messages.at(-1).content;
    const viejos = grabada ? caducados(grabada, usuario) : [];
    if (!grabada || viejos.length) {
      avisos.push(grabada ? 'los datos han cambiado' : 'sin grabar');
      return json(respuesta, 410, { error: { message: 'no hay grabación' } });
    }
    const base = { id: 'grabada', created: 0, model: pedido.model };
    if (!pedido.stream) {
      const tool_calls = grabada.llamadas.map((f, i) => ({ id: `l${i}`, type: 'function', function: f }));
      const message = { role: 'assistant', content: grabada.texto || null, ...(tool_calls.length && { tool_calls }) };
      return json(respuesta, 200, {
        ...base,
        object: 'chat.completion',
        choices: [{ index: 0, finish_reason: grabada.final, message }],
      });
    }
    respuesta.writeHead(200, { 'Content-Type': 'text/event-stream' });
    for (const [delta, finish_reason] of [[{ role: 'assistant', content: grabada.texto }, null], [{}, grabada.final]]) {
      const trozo = { ...base, object: 'chat.completion.chunk', choices: [{ index: 0, delta, finish_reason }] };
      respuesta.write(`data: ${JSON.stringify(trozo)}\n\n`);
    }
    respuesta.end('data: [DONE]\n\n');
  }

  createServer(async (peticion, respuesta) => {
    respuesta.on('error', () => {});
    try {
      if (peticion.url === '/avisos') {
        json(respuesta, 200, avisos);
        avisos = [];
        return;
      }
      if (peticion.method !== 'POST' || peticion.url !== '/v1/chat/completions') return json(respuesta, 404, {});
      peticion.setEncoding('utf8');
      let texto = '';
      for await (const trozo of peticion) texto += trozo;
      const pedido = JSON.parse(texto);
      const clave = nombrar(pedido);
      if (MODO === 'grabar') await grabar(peticion, respuesta, texto, pedido, clave);
      else repetir(respuesta, pedido, clave);
    } catch (error) {
      // Sin detalles: podrían llevar la pregunta.
      console.error(`Fallo: ${error.name}`);
      if (!respuesta.headersSent) json(respuesta, 502, { error: { message: 'fallo de la grabadora' } });
      else respuesta.end();
    }
  }).listen(9300, () => console.log(`Grabadora: ${MODO}, ${Object.keys(guardadas).length} respuestas guardadas`));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) servir();
