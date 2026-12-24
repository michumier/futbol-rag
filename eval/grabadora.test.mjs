import assert from 'node:assert/strict';
import { test } from 'node:test';

import { caducados, juntar, nombrador } from './grabadora.mjs';

const pedido = (content, tools) => ({ messages: [{ role: 'system' }, { role: 'user', content }], tools });

test('el segundo intento y el historial tienen su propia grabación', () => {
  const nombrar = nombrador();
  const una = nombrar(pedido('Página abierta: ninguna\nPregunta: ¿Y fuera?', []));
  const redactada = nombrar(pedido('Pregunta: ¿Y fuera?\nDatos:\nuno: {a.b}'));
  const segunda = nombrar(pedido('Pregunta: ¿Y fuera?\nDatos:\nuno: {a.b}\nTu respuesta anterior no valió: x.'));
  nombrar(pedido('Página abierta: Alfa\nPregunta: ¿Y fuera?', []));
  const conPagina = nombrar(pedido('Pregunta: ¿Y fuera?\nDatos:\nuno: {a.b}'));
  assert.equal(new Set([una, redactada, segunda, conPagina]).size, 4);
});

test('cambiar las líneas de datos no invalida la grabación', () => {
  const nombrar = nombrador();
  assert.equal(nombrar(pedido('Pregunta: a\nDatos:\nuno: {a.b}')), nombrar(pedido('Pregunta: a\nDatos:\ndos: {a.b}')));
});

test('caduca si un hueco ya no está, pero no si se lo inventó el modelo', () => {
  assert.deepEqual(caducados({ texto: 'Va {a.b}.', inventados: [] }, 'uno: {a.c}'), ['{a.b}']);
  assert.deepEqual(caducados({ texto: 'Va {a.b}.', inventados: ['{a.b}'] }, 'uno: {a.c}'), []);
});

test('junta los trozos del flujo', () => {
  const trozo = (content, finish_reason = null) => `data: ${JSON.stringify({ choices: [{ delta: { content }, finish_reason }] })}\n\n`;
  assert.deepEqual(juntar(`${trozo('Ho')}: x\n\n${trozo('la.')}${trozo(undefined, 'stop')}data: [DONE]\n\n`), {
    texto: 'Hola.',
    final: 'stop',
  });
});
