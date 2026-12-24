// Imita /v1/chat/completions para probar el chat sin gastar cuota. No dice nada de la calidad de un
// modelo de verdad. El nombre del modelo cambia lo que hace (ver más abajo).
import { readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { setTimeout as esperar } from 'node:timers/promises';

const casos = JSON.parse(readFileSync(new URL('./ajuste.json', import.meta.url), 'utf8'));
const FALLOS = { 'falso-401': 401, 'falso-429': 429, 'falso-404': 404 };

/** Los huecos {rival} y {sede} de una pregunta se sacan de la que ha llegado. */
function buscar(pregunta) {
  // Al pulsar un equipo llega la pregunta entera: esa sí va por su camino.
  const pulsada = casos.find((c) => c.tras === pregunta);
  if (pulsada) return { caso: { ...pulsada, falso: undefined } };
  for (const caso of casos) {
    const patron = caso.turnos.at(-1)
      .replace(/[.*+?^$()|[\]\\]/g, '\\$&')
      .replace('{rival}', '(?<rival>.+)')
      .replace('{sede}', '(?<sede>en casa|fuera)');
    const hallado = pregunta?.match(new RegExp(`^${patron}$`));
    if (hallado) return { caso, ...hallado.groups };
  }
  return {};
}

/** La llamada del caso cuya última pregunta es esta: la de `falso` o la del primer camino. */
function elegir(pregunta) {
  const { caso, rival, sede } = buscar(pregunta);
  if (!caso) return [];
  if (caso.falso !== undefined) return caso.falso ? [caso.falso] : [];
  const extra = rival ? { rival, sede: sede === 'fuera' ? 'fuera' : 'casa' } : {};
  if (caso.datos) extra.datos = caso.datos;
  return (caso.caminos?.[0] ?? []).map((l) => ({ ...l, parametros: { ...l.parametros, ...extra } }));
}

/** Las líneas de datos, con sus huecos, en una sola frase de menos de 600 caracteres. */
function copiar(mensaje) {
  const lineas = mensaje.split('\nDatos:\n')[1]?.split('\n').filter((l) => l.includes('{')) ?? [];
  let frase = '';
  for (const linea of lineas) {
    const siguiente = frase ? `${frase}; ${linea}` : linea;
    if (siguiente.length > 598) break;
    frase = siguiente;
  }
  return frase ? `${frase}.` : '¡Hola! ¿En qué puedo ayudarte?';
}

/** Las frases falsas que dio el modelo real, con los huecos que haya. */
function mala(modelo, datos) {
  const huecos = datos.match(/\{[^}]+\}/g) ?? [];
  const total = huecos.find((h) => h.includes('.total.')) ?? huecos[0];
  // Cada línea con su equipo y su hueco, para dar a uno el dato del otro.
  const filas = [...datos.matchAll(/ (?:del|de la) ([\p{Lu}][^:{]*?)(?: en casa| fuera de casa)?: (\{[^}]+\})/gu)];
  const otro = filas.find((f) => f[1] !== filas[0]?.[1]);
  return {
    'falso-cruza': otro ? `El ${filas[0][1]} lleva ${otro[2]}.` : `El Girona lleva ${huecos[0]}.`,
    'falso-ajeno': `El Manchester City lleva ${total}.`,
    'falso-ambito': `El dato es ${total} en casa.`,
    'falso-compara': 'El Barça encaja más que el Atleti.',
    'falso-sinsujeto': `lleva ${huecos[0]} en casa.`,
  }[modelo];
}

/** Los trozos del texto y la pausa antes de cada uno, en ms. */
function trozos(modelo, frase, datos) {
  if (mala(modelo, datos)) return [[mala(modelo, datos), 0]];
  // La unidad repetida se quita: esta frase tiene que salir limpia.
  if (modelo === 'falso-unidad') return [[frase.replace(/(\.total\.puntos\})/g, '$1 points').replace(/(\.goles_favor\})/g, '$1 goles'), 0]];
  const partido = [frase.slice(0, 20), frase.slice(20)].map((t) => [t, 0]);
  if (modelo === 'falso-cifra') return [['Son 99 en total. ', 0], ...partido];
  if (modelo === 'falso-corta') return [['Van los datos. ', 0], ['Hay 99 más. ', 0], ...partido];
  if (modelo === 'falso-lento') return [['Van los datos. ', 0], [`${frase} `, 1000], ['Nada más.', 1000]];
  return partido;
}

function json(respuesta, estado, cuerpo) {
  respuesta.writeHead(estado, { 'Content-Type': 'application/json' });
  respuesta.end(JSON.stringify(cuerpo));
}

createServer(async (peticion, respuesta) => {
  if (peticion.method !== 'POST' || peticion.url !== '/v1/chat/completions') {
    return json(respuesta, 404, { error: { message: 'no' } });
  }
  peticion.setEncoding('utf8');
  let texto = '';
  for await (const trozo of peticion) texto += trozo;
  const { model, messages, tools, stream } = JSON.parse(texto);
  if (model === 'falso-mudo') return;
  if (FALLOS[model]) return json(respuesta, FALLOS[model], { error: { message: 'de prueba' } });

  const usuario = messages.at(-1).content;
  const pregunta = usuario.match(/^Pregunta: (.*)$/m)?.[1];
  const base = { id: 'falso', created: 0, model };
  let mensaje;
  if (tools) {
    const llamadas = elegir(pregunta).map((l, i) => ({
      id: `l${i}`,
      type: 'function',
      function: { name: l.herramienta, arguments: JSON.stringify(l.parametros) },
    }));
    mensaje = { role: 'assistant', content: null, ...(llamadas.length && { tool_calls: llamadas }) };
  } else if (!stream) {
    mensaje = { role: 'assistant', content: copiar(usuario) };
  }
  if (mensaje) {
    const choices = [{ index: 0, finish_reason: mensaje.tool_calls ? 'tool_calls' : 'stop', message: mensaje }];
    return json(respuesta, 200, { ...base, object: 'chat.completion', choices });
  }

  respuesta.writeHead(200, { 'Content-Type': 'text/event-stream' });
  const enviar = (delta, finish_reason = null) => {
    const trozo = { ...base, object: 'chat.completion.chunk', choices: [{ index: 0, delta, finish_reason }] };
    respuesta.write(`data: ${JSON.stringify(trozo)}\n\n`);
  };
  enviar({ role: 'assistant' });
  for (const [contenido, pausa] of trozos(model, copiar(usuario), usuario)) {
    await esperar(pausa);
    enviar({ content: contenido });
  }
  enviar({}, 'stop');
  respuesta.end('data: [DONE]\n\n');
}).listen(9200, () => console.log('Modelo falso en el puerto 9200'));
