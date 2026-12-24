// Las cuentas de la evaluación, sin red: así se pueden probar (medidas.test.mjs).

/**
 * «partidos[-1].local», «equipos[0]» o «puntos[*].posicion». Un campo que no existe es un error;
 * null significa que hoy no hay dato (también una lista vacía).
 */
export function campo(objeto, ruta) {
  let actual = objeto;
  let lista = false;
  const leer = (x, clave) => {
    if (x === null) return null;
    if (typeof x !== 'object' || !(clave in x)) throw new Error(`el campo «${ruta}» no existe`);
    return x[clave];
  };
  for (const paso of ruta.match(/[^.[\]]+|\[[^\]]+\]/g)) {
    const indice = paso.startsWith('[') ? paso.slice(1, -1) : null;
    if (indice !== null && actual !== null && !Array.isArray(actual)) {
      throw new Error(`el campo «${ruta}» no existe`);
    }
    if (indice === '*') lista = true;
    else if (indice !== null) actual = actual?.at(Number(indice)) ?? null;
    else actual = lista ? actual.map((x) => leer(x, paso)) : leer(actual, paso);
  }
  if (lista && (!actual?.length || actual.includes(null))) return null;
  return actual;
}

const cuantos = (n, uno, varios) => `${n} ${n === 1 ? uno : varios}`;

export const FORMATOS = {
  goles: (n) => cuantos(n, 'gol', 'goles'),
  puntos: (n) => cuantos(n, 'punto', 'puntos'),
  puesto: (n) => `${n}.º`,
  texto: (t) => t,
  marcador: (p) => `${p.local.goles}-${p.visitante.goles}`,
  // Como la escribe el chat: «3 de enero de 2027 a las 17:00», en hora de Madrid.
  fecha: (t) => {
    const en = (opciones) => new Intl.DateTimeFormat('es-ES', { ...opciones, timeZone: 'Europe/Madrid' })
      .format(new Date(t));
    return `${en({ day: 'numeric', month: 'long', year: 'numeric' })} a las ${en({ hour: 'numeric', minute: '2-digit' })}`;
  },
};

/** Lo que hay que oír de la distancia a una zona, según el puesto que cuenta: «6 puntos». */
export function distancia(equipos, id, zona) {
  const yo = equipos.findIndex((f) => f.equipo.id === id) + 1;
  const bajan = equipos.length === 22 ? 4 : 3;
  const otro = zona === 'descenso'
    ? equipos.length - bajan + (yo > equipos.length - bajan ? 0 : 1)
    : { lider: 1, ascenso: 2, playoff: 6 }[zona] + (yo <= { lider: 1, ascenso: 2, playoff: 6 }[zona] ? 1 : 0);
  const puntos = Math.abs(equipos[yo - 1].puntos - equipos[otro - 1].puntos);
  return puntos === 0 ? 'igualado a puntos' : FORMATOS.puntos(puntos);
}

/** Lo que hay que oír de los partidos seguidos sin perder. */
export function racha(partidos, id) {
  let sinPerder = 0;
  for (const p of [...partidos].reverse()) {
    const [suyo, otro] = p.local.equipo.id === id ? [p.local, p.visitante] : [p.visitante, p.local];
    if (suyo.goles < otro.goles) break;
    sinPerder++;
  }
  return sinPerder === 0 ? 'perdió su último partido' : cuantos(sinPerder, 'partido', 'partidos');
}

/** Un valor entero: una fecha, un marcador o un número con su unidad. */
const VALOR =
  /\d{1,2} de \p{L}+ de \d{4}(?: a las \d{1,2}:\d{2})?|\d+-\d+|\d+(?:,\d+)?(?:\.º| (?:goles esperados|tiros a puerta|goles|gol|puntos|punto|partidos|partido|tiros|tiro|córners|córner|faltas|falta|amarillas|amarilla|rojas|roja)(?!\p{L}))?/gu;

export const valores = (texto) => texto.match(VALOR) ?? [];

/** El valor entero: «1 gol» no está en «11 goles», ni «2» en «2-1». */
export const contiene = (texto, valor) =>
  /^\d/.test(valor) ? valores(texto).includes(valor) : texto.includes(valor);

const EN_LETRAS =
  /(?<!\p{L})(cero|uno|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|doce|trece|catorce|quince|dieci\p{L}+|veinte|veinti\p{L}+|treinta|cuarenta|cincuenta|sesenta|setenta|ochenta|noventa|cien|ciento|cientos|miles|mil|millar|millares|millón|millones|par|doble|doblete|triple|triplete|mitad|decena|docena|veintena|tercero|tercera)(?!\p{L})/iu;

/** Todo número del texto, entero, está en los datos o en el título; y ninguno va con letras. */
export function fiel(texto, datos) {
  const vistos = new Set(datos.flatMap(valores));
  return !EN_LETRAS.test(texto.normalize('NFKC')) && valores(texto).every((v) => vistos.has(v));
}

/** Si el marcador no es 0-0, una fila «Minuto…» por gol. */
export const filasDeGoles = (datos, partido) =>
  datos.filter((d) => d.etiqueta.startsWith('Minuto ')).length === partido.local.goles + partido.visitante.goles;

/** Si todo se saltó no se ha probado nada. */
export const salida = (fallados, saltados, casos) => (fallados || saltados === casos ? 1 : 0);

// Frases falsas con números buenos, como las que dio el modelo real.

const escapar = (t) => t.replace(/[.*+?^$()|[\]\\{}]/g, '\\$&');

const UNIDAD_REPETIDA =
  /\d[\d,]* (?:(gol)(?:es)?(?: a favor| en contra| esperados)?|(punto)s?|(partido)s?|(tiro)s?(?: a puerta)?|(córner)(?:s|es)?|(falta)s?|(amarilla)s?|(roja)s?) (?:\1|\2|\3|\4|\5|\6|\7|\8|goal|point|match|matches|game|shot|corner|foul)(?:e?s)?(?!\p{L})/iu;

const SIN_SUJETO =
  /^[¡¿«"(\s]*(?:\p{Ll}|(?:Lleva|Llevan|Va|Van|Ha|Han|Suma|Suman|Tiene|Tienen|Marcó|Ganó|Empató|Perdió|Juega|Jugó|Encaja|Quedó)(?!\p{L}))/u;

/** Cada frase que compara tiene que ser una de las nuestras y ser verdad según los datos. */
const COMPARA = /(?<!\p{L})(más|menos|mejor|mejores|peor|peores|líder|lidera|supera|encabeza|último|última|máximo)(?!\p{L})/iu;

const POR_EQUIPO = {
  'tiene más puntos': ['Puntos', 1],
  'ha marcado más goles': ['Goles a favor', 1],
  'ha encajado menos goles': ['Goles en contra', -1],
  'ha jugado más partidos': ['Partidos jugados', 1],
  'ha ganado más partidos': ['Partidos ganados', 1],
  'genera más goles esperados': ['Goles esperados a favor', 1],
  'tira más por partido': ['Tiros por partido', 1],
  'saca más córners por partido': ['Córners por partido', 1],
};

const EN_CASA_Y_FUERA = {
  puntos: 'Puntos',
  goles: 'Goles a favor',
  partidos: 'Partidos jugados',
  'goles esperados': 'Goles esperados a favor',
};

const numero = (valor) => (valor === undefined ? NaN : parseFloat(valor.replace(',', '.')));

function comparaBien(clausula, consultas) {
  const datos = consultas.flatMap((c) => c.datos);
  const de = (etiqueta) => numero(datos.find((d) => d.etiqueta === etiqueta)?.valor);
  const resto = clausula
    .replace(/a \d+ puntos? del líder/g, '')
    .replace(/(mejor|peor) puesto/gi, '')
    .replace(/últim[oa]s? (partidos?|encuentros?|resultados?|jornadas?)/gi, '');
  if (!COMPARA.test(resto)) return true;
  // Los goleadores los escribimos nosotros; el número lo comprueba «cifras».
  if (/máximos? goleador/i.test(resto)) return consultas.some((c) => c.herramienta === 'goleadores');
  // Decir quién va primero vale, si la frase nombra a un primero.
  if (/(?<!\p{L})(líder|lidera|encabeza)(?!\p{L})/iu.test(resto)) {
    const primeros = consultas.flatMap((c) =>
      c.titulo.startsWith('Clasificación') ? [c.datos[0]?.etiqueta]
        : c.datos.some((d) => d.etiqueta.startsWith('Puesto') && d.valor === '1.º') ? [c.titulo.split(' · ')[0]] : []);
    if (primeros.some((equipo) => equipo && clausula.includes(equipo))) return true;
  }
  const fin = '\\s*[.;!?]?$';
  for (const [frase, [etiqueta, signo]] of Object.entries(POR_EQUIPO)) {
    const hallado = clausula.match(new RegExp(`^(?:El |La |el |la )?(.+?) ${escapar(frase)} que (?:el |la )?(.+?)${fin}`));
    if (hallado) return (de(`${etiqueta} · ${hallado[1]}`) - de(`${etiqueta} · ${hallado[2]}`)) * signo > 0;
  }
  const lugar = clausula.match(/ (?:ha \p{L}+) (más|menos) (puntos|goles esperados|goles|partidos) en casa que fuera/u);
  if (lugar) {
    let etiqueta = EN_CASA_Y_FUERA[lugar[2]];
    if (/ha encajado/.test(clausula)) etiqueta = 'Goles en contra';
    if (/ha ganado/.test(clausula)) etiqueta = 'Partidos ganados';
    const diferencia = de(`${etiqueta} en casa`) - de(`${etiqueta} fuera de casa`);
    return lugar[1] === 'más' ? diferencia > 0 : diferencia < 0;
  }
  const lider = clausula.match(new RegExp(`^(?:El |La |el |la )?(.+?) va líder de (Primera|Segunda)${fin}`));
  if (lider) {
    return consultas.some((c) =>
      c.titulo === `Clasificación de ${lider[2]}`
        ? c.datos[0]?.etiqueta === lider[1]
        : c.titulo.startsWith(lider[1]) && c.datos.some((d) => d.etiqueta.startsWith('Puesto') && d.valor === '1.º'));
  }
  const tabla = clausula.match(/está (mejor|peor) en la tabla que tras el primer partido/);
  if (tabla) {
    const diferencia = de('Puesto tras el primer partido') - de('Puesto actual');
    return tabla[1] === 'mejor' ? diferencia > 0 : diferencia < 0;
  }
  return false;
}

/** Con «en casa» o «fuera», cada número de la frase es un dato de ese sitio. */
function lugarBien(frase, consultas) {
  const fuera = /(?<!\p{L})(fuera|visitante)(?!\p{L})/iu.test(frase);
  const casa = /(?<!\p{L})(en casa|como local)(?!\p{L})/iu.test(frase.replace(/fuera de casa/gi, ''));
  if (casa === fuera) return true; // ni uno ni otro, o los dos
  const dicho = casa ? 'casa' : 'fuera';
  const sitio = (c, d) =>
    c.herramienta !== 'cifras_equipo' && c.herramienta !== 'comparar' ? dicho
      : /fuera/i.test(d.etiqueta) ? 'fuera' : /en casa/i.test(d.etiqueta) ? 'casa' : 'total';
  return valores(frase).every((v) =>
    consultas.some((c) => c.datos.some((d) => sitio(c, d) === dicho && contiene(d.valor, v))));
}

/** Los fallos de redacción de un texto: vacío si ninguno. */
export function redaccion(texto, consultas) {
  const frases = texto.split(/(?<=[.!?])\s+/).filter(Boolean);
  const fallos = [];
  if (UNIDAD_REPETIDA.test(texto) || /en fuera de casa/i.test(texto)) fallos.push('unidad repetida');
  if (frases.some((f) => SIN_SUJETO.test(f))) fallos.push('sin sujeto');
  if (frases.some((f) => !lugarBien(f, consultas))) fallos.push('ámbito');
  if (texto.split(/(?<=[.!?;])\s+/).filter(Boolean).some((c) => !comparaBien(c, consultas))) {
    fallos.push('comparación');
  }
  return fallos;
}
