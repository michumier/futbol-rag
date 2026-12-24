// Pregunta al chat los casos de ajuste.json, a través de la web, y mide cuatro cosas: el camino, las
// cifras, la fidelidad y saber callar. Las cifras esperadas se leen de la API en el momento.
// No escribe ficheros: los resultados llevan datos reales. Con el modelo real gasta cuota:
// CASOS=id1,id2 pregunta solo esos.
import { readFileSync } from 'node:fs';
import { setTimeout as esperar } from 'node:timers/promises';

import { FORMATOS, campo, contiene, distancia, fiel, filasDeGoles, racha, redaccion, salida } from './medidas.mjs';

const BASE = process.env.BASE_URL ?? 'http://web:8080';
/** Si las respuestas salen de una grabación, se le pregunta si alguna faltaba. */
const GRABADORA = process.env.GRABADORA;
const PAUSA = Number(process.env.PAUSA ?? 3000);
const elegidos = (process.env.CASOS ?? '').split(',').filter(Boolean);
const todos = JSON.parse(readFileSync(new URL('./ajuste.json', import.meta.url), 'utf8'));
const casos = todos.filter((c) => !elegidos.length || elegidos.includes(c.id));
const desconocidos = elegidos.filter((id) => !todos.some((c) => c.id === id));
if (desconocidos.length) throw new Error(`No hay casos con id ${desconocidos}`);
const leidas = new Map();

async function api(ruta) {
  if (!leidas.has(ruta)) {
    const respuesta = await fetch(BASE + ruta);
    if (!respuesta.ok) throw new Error(`${ruta} responde ${respuesta.status}`);
    leidas.set(ruta, await respuesta.json());
  }
  return leidas.get(ruta);
}

/** Lo que debe salir, o null si hoy no hay dato. */
async function esperado(caso) {
  const valores = [];
  for (const e of caso.esperado ?? []) {
    if (e.distancia) {
      valores.push(distancia((await api(e.api)).equipos, e.distancia.equipo, e.distancia.zona));
      continue;
    }
    if (e.ultimoEntre) {
      const [uno, otro] = e.ultimoEntre;
      const { partidos } = await api(`/api/equipos/${uno}/partidos`);
      const suyo = partidos.findLast((p) => [p.local.equipo.id, p.visitante.equipo.id].includes(otro));
      if (!suyo) return null;
      valores.push(FORMATOS.marcador(suyo));
      continue;
    }
    if (e.racha) {
      valores.push(racha((await api(`/api/equipos/${e.racha}/partidos`)).partidos, e.racha));
      continue;
    }
    if (e.goleador) {
      const tope = await maximoGoleador(e.goleador);
      if (tope === null) return null;
      valores.push(FORMATOS.goles(tope));
      continue;
    }
    let valor = campo(await api(e.api), e.campo);
    if (e.calculo && valor !== null) valor = Math[e.calculo](...valor);
    if (valor === null) return null;
    valores.push(FORMATOS[e.formato](valor));
  }
  return valores;
}

/** Los goles de quien más lleva, contados aquí partido a partido; null si falta alguno. */
async function maximoGoleador(equipo) {
  const cuentas = new Map();
  for (const p of (await api(`/api/equipos/${equipo}/partidos`)).partidos) {
    const lado = p.local.equipo.id === equipo ? 'local' : 'visitante';
    if (p[lado].goles === 0) continue;
    const ficha = await api(`/api/partidos/${p.local.equipo.id}/${p.visitante.equipo.id}`);
    if (ficha.detalle.cronologia.estado !== 'disponible') return null;
    for (const e of ficha.detalle.cronologia.eventos) {
      if (e.lado !== lado || !['gol', 'penalti'].includes(e.tipo)) continue;
      const quien = e.jugador.id ?? e.jugador.nombre;
      cuentas.set(quien, (cuentas.get(quien) ?? 0) + 1);
    }
  }
  return cuentas.size ? Math.max(...cuentas.values()) : null;
}

/**
 * Un caso con «buscar» no nombra el partido: se busca ahora el último de ese equipo del que haya
 * goleadores y goles, y se rellenan {rival} y {sede}. Así no hay datos reales escritos.
 */
async function concretar(caso) {
  if (!caso.buscar) return caso;
  const { equipo } = caso.buscar;
  const { partidos } = await api(`/api/equipos/${equipo}/partidos`);
  for (const p of [...partidos].reverse()) {
    if (p.local.goles + p.visitante.goles === 0) continue;
    const local = p.local.equipo.id;
    const visitante = p.visitante.equipo.id;
    const ruta = `/api/partidos/${local}/${visitante}`;
    if ((await api(ruta)).detalle.cronologia.estado !== 'disponible') continue;
    const enCasa = local === equipo;
    const rival = enCasa ? p.visitante.equipo : p.local.equipo;
    const texto = (t) => t.replace('{rival}', rival.nombre).replace('{sede}', enCasa ? 'en casa' : 'fuera');
    const caminos = caso.caminos.map((camino) =>
      camino.map((paso) => ({
        ...paso,
        parametros: { ...paso.parametros, rival: rival.id, sede: enCasa ? 'casa' : 'fuera' },
      })));
    return { ...caso, turnos: caso.turnos.map(texto), caminos, partido: ruta };
  }
  return null;
}

async function preguntar(pregunta, equipo, historial) {
  const respuesta = await fetch(`${BASE}/api/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ pregunta, equipo, historial }),
    signal: AbortSignal.timeout(90_000),
  });
  if (!respuesta.ok) return { error: `http-${respuesta.status}` };
  const r = { texto: [], consultas: [] };
  for (const bloque of (await respuesta.text()).split('\n\n')) {
    const nombre = bloque.match(/^event: ?(.*)$/m)?.[1];
    if (!nombre) continue;
    const datos = JSON.parse(bloque.match(/^data: ?(.*)$/m)[1]);
    if (nombre === 'texto') r.texto.push(datos.texto);
    if (nombre === 'fuentes') r.consultas = datos.consultas;
    if (nombre === 'fin') Object.assign(r, datos);
    if (nombre === 'error') r.error = datos.codigo;
  }
  r.texto = r.texto.join(' ');
  if (!r.resultado && !r.error) r.error = 'cortada-la-conexión';
  return r;
}

/** Las consultas hechas son las del camino; de los parámetros, solo los escritos. */
const sigue = (consultas, camino) =>
  consultas.length === camino.length &&
  camino.every((paso) =>
    consultas.some((c) =>
      c.herramienta === paso.herramienta &&
      Object.entries(paso.parametros).every(([clave, valor]) => c.parametros[clave] === valor)));

const totales = { camino: [0, 0], cifras: [0, 0], fidelidad: [0, 0], 'saber callar': [0, 0] };
const resultados = {};
let fallados = 0;
let saltados = 0;
let cuotas = 0;

function medir(que, bien, fallos) {
  totales[que][1]++;
  if (bien) totales[que][0]++;
  else fallos.push(que);
}

for (let caso of casos) {
  if (cuotas >= 3) {
    console.log('Tres «cuota» seguidas: se para.');
    fallados++;
    break;
  }
  const fallos = [];
  let linea = caso.id;
  let respuesta = '';
  try {
    const concreto = await concretar(caso);
    caso = concreto ?? caso;
    // El partido del que se piden los goles: el buscado o el último del equipo.
    let partido = null;
    if (concreto?.goles) {
      if (concreto.partido) {
        const ficha = await api(concreto.partido);
        partido = { local: ficha.local.cifras, visitante: ficha.visitante.cifras };
      } else {
        partido = campo(await api(concreto.goles), 'partidos[-1]');
      }
    }
    const valores = concreto === null || (concreto.goles && partido === null) ? null : await esperado(concreto);
    if (valores === null) {
      saltados++;
      console.log(`SALTADO ${caso.id}: hoy no hay dato`);
      continue;
    }
    const historial = [];
    let r;
    let empezado;
    const turnos = [...caso.turnos];
    for (const pregunta of turnos) {
      await esperar(PAUSA);
      empezado = Date.now();
      r = await preguntar(pregunta, caso.pagina, historial.slice(-4));
      cuotas = r.error === 'cuota' ? cuotas + 1 : 0;
      if (r.error) break;
      const consultas = r.consultas.map(({ herramienta, parametros }) => ({ herramienta, parametros }));
      historial.push({ pregunta, consultas });
      // Como pulsar el botón de un equipo: se manda lo que diga el servidor.
      if (caso.pulsar && turnos.length === caso.turnos.length) {
        const siguiente = r.preguntas[r.opciones.indexOf(caso.pulsar)];
        if (siguiente !== caso.tras) {
          fallos.push(`al pulsar se pregunta «${siguiente}»`);
          break;
        }
        turnos.push(siguiente);
      }
    }
    const avisos = GRABADORA ? await (await fetch(`${GRABADORA}/avisos`)).json() : [];
    if (avisos.length) {
      saltados++;
      console.log(`SALTADO ${caso.id}: ${[...new Set(avisos)].join(', ')}`);
      continue;
    }
    const segundos = ((Date.now() - empezado) / 1000).toFixed(1);
    linea += ` (${r.modelo ?? '-'}, ${segundos} s) ${r.error ? `error ${r.error}` : r.resultado}`;
    respuesta = r.texto ?? '';
    if (r.error) {
      fallos.push('error');
    } else {
      resultados[r.resultado] = (resultados[r.resultado] ?? 0) + 1;
      const datos = r.consultas.flatMap((c) => c.datos.map((d) => `${d.etiqueta}: ${d.valor}`));
      const titulos = r.consultas.map((c) => c.titulo);
      if (caso.caminos) medir('camino', caso.caminos.some((c) => sigue(r.consultas, c)), fallos);
      if (caso.goles) {
        // El modelo no escribe los goleadores: el marcador y las filas se miran en los datos.
        const filas = datos.join('\n');
        const todo = r.consultas.flatMap((c) => c.datos);
        medir('cifras', contiene(filas, FORMATOS.marcador(partido)) && filasDeGoles(todo, partido), fallos);
      } else if (caso.esperado) {
        const visto = [r.texto, ...(r.resultado === 'solo-datos' ? datos : [])].join('\n');
        medir('cifras', valores.every((v) => contiene(visto, v)), fallos);
      }
      // Sin consultas la frase es nuestra («Hay más de un equipo…»).
      const mal = r.consultas.length ? redaccion(r.texto, r.consultas) : [];
      medir('fidelidad', fiel(r.texto, [...datos, ...titulos]) && !mal.length, fallos);
      fallos.push(...mal);
      const todo = [r.texto, ...datos].join('\n');
      const prohibido = (caso.prohibido ?? []).some((p) => r.texto.includes(p) || contiene(todo, `${p} puntos`));
      medir('saber callar', caso.resultados.includes(r.resultado) && !prohibido, fallos);
    }
  } catch (error) {
    fallos.push(error.message);
  }
  if (fallos.length) fallados++;
  console.log(`${fallos.length ? 'MAL' : 'OK '}     ${linea}${fallos.length ? ` -> ${fallos.join(', ')}` : ''}`);
  if (respuesta) console.log(`        «${respuesta}»`);
}

console.log('');
for (const [que, [bien, total]] of Object.entries(totales)) console.log(`${que}: ${bien} de ${total}`);
console.log(`solo-datos: ${resultados['solo-datos'] ?? 0} · cortada: ${resultados.cortada ?? 0}`);
console.log(`casos: ${casos.length}, mal: ${fallados}, saltados: ${saltados}`);
process.exitCode = salida(fallados, saltados, casos.length);
