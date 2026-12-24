// node --test /eval/medidas.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';

import { distancia, racha, FORMATOS, campo, contiene, fiel, filasDeGoles, redaccion, salida } from './medidas.mjs';

test('un campo que no existe es un error y solo null se salta', () => {
  const api = { casa: { golesFavor: 0 }, calendario: { proximo: null }, partidos: [], puntos: [] };
  assert.equal(campo(api, 'casa.golesFavor'), 0);
  assert.equal(campo(api, 'calendario.proximo.inicio'), null);
  assert.equal(campo(api, 'partidos[-1]'), null);
  assert.equal(campo(api, 'puntos[*].posicion'), null);
  assert.throws(() => campo(api, 'casa.goles'), /no existe/);
  assert.throws(() => campo(api, 'caza.golesFavor'), /no existe/);
  assert.throws(() => campo(api, 'casa[0]'), /no existe/);
});

test('los valores se comparan enteros', () => {
  assert.ok(contiene('Lleva 1 gol.', '1 gol'));
  assert.ok(!contiene('Lleva 11 goles.', '1 gol'));
  assert.ok(!contiene('Ganó 12-1.', '2-1'));
  assert.ok(!fiel('Lleva 2 puntos.', ['Marcador: 2-1']));
  assert.ok(!fiel('Lleva 3 goles.', ['Puntos: 3 puntos']));
  assert.ok(fiel('Quedó 2-1 el 3 de enero de 2027.', ['Marcador: 2-1', 'Fecha: 3 de enero de 2027']));
});

test('un número en letras no es fiel', () => {
  for (const texto of ['Lleva tres goles.', 'Ganó dos a uno.', 'Un doblete.', 'Miles.']) {
    assert.ok(!fiel(texto, ['Goles: 3 goles']), texto);
  }
  assert.ok(fiel('Juega en Segunda y es primero.', []));
});

test('goleadores pide una fila por gol', () => {
  const partido = { local: { goles: 2 }, visitante: { goles: 0 } };
  const marcador = [{ etiqueta: 'Marcador' }, { etiqueta: 'Fecha' }, { etiqueta: 'Goles' }];
  assert.ok(!filasDeGoles(marcador, partido));
  assert.ok(filasDeGoles([{ etiqueta: 'Minuto 3 · A' }, { etiqueta: 'Minuto 9 · A' }], partido));
  assert.ok(filasDeGoles(marcador, { local: { goles: 0 }, visitante: { goles: 0 } }));
});

test('saltarlos todos no es aprobar', () => {
  assert.equal(salida(0, 0, 3), 0);
  assert.equal(salida(0, 2, 3), 0);
  assert.equal(salida(0, 3, 3), 1);
  assert.equal(salida(1, 0, 3), 1);
});

test('la fecha sale como la escribe el chat', () => {
  assert.equal(FORMATOS.fecha('2027-01-03T16:00:00Z'), '3 de enero de 2027 a las 17:00');
});

const cifras = [{
  herramienta: 'cifras_equipo',
  titulo: 'FC Barcelona · cifras de la temporada',
  datos: [
    { etiqueta: 'Puesto', valor: '1.º' },
    { etiqueta: 'Puntos', valor: '43 puntos' },
    { etiqueta: 'Goles a favor', valor: '71 goles' },
    { etiqueta: 'Goles a favor en casa', valor: '39 goles' },
    { etiqueta: 'Goles a favor fuera de casa', valor: '12 goles' },
  ],
}];
const comparacion = [{
  herramienta: 'comparar',
  titulo: 'x',
  datos: [
    { etiqueta: 'Goles en contra · FC Barcelona', valor: '20 goles' },
    { etiqueta: 'Goles en contra · Atlético de Madrid', valor: '11 goles' },
  ],
}];

test('las frases del informe no pasan por buenas', () => {
  assert.deepEqual(redaccion('El FC Barcelona lleva 71 goles en casa.', cifras), ['ámbito']);
  assert.deepEqual(redaccion('El Barça encaja más que el Atleti.', comparacion), ['comparación']);
  assert.deepEqual(redaccion('El FC Barcelona lleva 43 puntos points.', cifras), ['unidad repetida']);
  assert.deepEqual(redaccion('El FC Barcelona lleva 39 goles goles.', cifras), ['unidad repetida']);
  assert.deepEqual(redaccion('El FC Barcelona lleva 12 goles en fuera de casa.', cifras), ['unidad repetida']);
  assert.deepEqual(redaccion('lleva 39 goles en casa.', cifras), ['sin sujeto']);
  assert.deepEqual(redaccion('El máximo goleador es FC Barcelona.', cifras), ['comparación']);
});

test('una comparación nuestra se comprueba contra los datos', () => {
  const bien = 'El Atlético de Madrid ha encajado menos goles que el FC Barcelona.';
  const mal = 'El FC Barcelona ha encajado menos goles que el Atlético de Madrid.';
  assert.deepEqual(redaccion(bien, comparacion), []);
  assert.deepEqual(redaccion(mal, comparacion), ['comparación']);
  assert.deepEqual(redaccion('El FC Barcelona va líder de Primera.', cifras), []);
  assert.deepEqual(redaccion('El FC Barcelona lleva 39 goles en casa y 12 goles fuera de casa.', cifras), []);
});

test('decir quién va primero vale si lo es', () => {
  assert.deepEqual(redaccion('El líder de la tabla es el FC Barcelona.', [{ ...cifras[0] }]), []);
  assert.deepEqual(redaccion('El Atlético de Madrid lidera la tabla.', comparacion), ['comparación']);
});

test('la distancia es con el puesto que cuenta', () => {
  const tabla = Array.from({ length: 22 }, (_, i) => ({ equipo: { id: `e${i + 1}` }, puntos: 100 - i * i }));
  assert.equal(distancia(tabla, 'e7', 'playoff'), '11 puntos');
  assert.equal(distancia(tabla, 'e6', 'playoff'), '11 puntos');
  assert.equal(distancia(tabla, 'e18', 'descenso'), '35 puntos');
  assert.equal(distancia(tabla, 'e19', 'descenso'), '35 puntos');
  assert.equal(distancia(tabla, 'e1', 'lider'), '1 punto');
});

test('la racha se corta en la última derrota', () => {
  const partido = (local, visitante) => ({
    local: { equipo: { id: 'a' }, goles: local },
    visitante: { equipo: { id: 'b' }, goles: visitante },
  });
  const partidos = [partido(0, 1), partido(1, 1), partido(2, 0)];
  assert.equal(racha(partidos, 'a'), '2 partidos');
  assert.equal(racha(partidos, 'b'), 'perdió su último partido');
});
