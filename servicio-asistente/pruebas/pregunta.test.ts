import { test } from 'node:test'
import assert from 'node:assert/strict'
import { LONGITUD_MAXIMA, validarPregunta } from '../supabase/functions/_compartido/pregunta.ts'

const motivo = (x: unknown) => {
  const r = validarPregunta(x)
  assert.equal(r.ok, false, `se esperaba rechazo: ${JSON.stringify(x)}`)
  return r.ok ? '' : r.motivo
}
const pasa = (x: string) => assert.equal(validarPregunta(x).ok, true, `se esperaba aceptar: ${x}`)

test('acepta preguntas con marcadores y numeros de fecha', () => {
  for (const t of [
    '¿Puedo gastar {IMPORTE_1} dentro de 2 meses?',
    '{IMPORTE_1} y {IMPORTE_2} en marzo de 2027',
    '¿Qué mes es dentro de 24 meses?',
    'el 15',
    'dentro de dos meses',
    'en tres semanas',
    'para 2027-03',
    'en MARZO DE 2027',
    '¿Qué pasa si gasto {IMPORTE_12} este mes?',
    'una cena familiar',
  ]) pasa(t)
})

test('no es texto', () => {
  for (const x of [null, undefined, 5, {}, [], true]) assert.equal(motivo(x), 'NO_ES_TEXTO')
})

test('vacia o en blanco', () => {
  for (const x of ['', '   ', '\n\t ']) assert.equal(motivo(x), 'VACIA')
})

test('500 caracteres pasan y 501 no, contando caracteres y no unidades UTF-16', () => {
  pasa('a'.repeat(LONGITUD_MAXIMA))
  assert.equal(motivo('a'.repeat(LONGITUD_MAXIMA + 1)), 'DEMASIADO_LARGA')
  pasa('😀'.repeat(LONGITUD_MAXIMA))
  assert.equal(motivo('😀'.repeat(LONGITUD_MAXIMA + 1)), 'DEMASIADO_LARGA')
  assert.equal(LONGITUD_MAXIMA, 500)
})

test('la longitud se mira antes que el contenido', () => {
  assert.equal(motivo('5000 '.repeat(200)), 'DEMASIADO_LARGA')
})

test('caracteres de control', () => {
  for (const x of ['a\u0000b', 'a\u0007b', 'a\u007Fb', 'a\u001Bb']) assert.equal(motivo(x), 'CARACTERES_NO_PERMITIDOS')
  pasa('linea A\nlinea B\ttabulador')
})

test('solo se permiten las llaves de un marcador', () => {
  for (const x of ['{', '}', '{IMPORTE_1', 'IMPORTE_1}', '{importe_1}', '{IMPORTE_123}', '{{IMPORTE_1}}', '{IMPORTE_}', 'a {x} b', '{ IMPORTE_1 }']) {
    assert.equal(motivo(x), 'LLAVES_NO_PERMITIDAS', x)
  }
})

test('importes sin enmascarar: cifras de dinero', () => {
  for (const x of ['gastar 5000', 'gastar 300', 'gastar 12345', 'gastar 2500', 'gastar 1999', 'gastar 2100', 'gastar 1,000,000', 'gastar 5.000.000', 'gastar $5', 'gastar $ 5']) {
    assert.equal(motivo(x), 'CONTIENE_IMPORTE', x)
  }
})

test('importes sin enmascarar: formato 5k', () => {
  for (const x of ['gastar 5k', 'gastar 5 k', 'gastar 5K', 'gastar 1,5k', 'gastar 12 K']) assert.equal(motivo(x), 'CONTIENE_IMPORTE', x)
})

test('importes sin enmascarar: con palabras', () => {
  for (const x of ['cinco mil', 'mil pesos', 'quinientos', 'ciento veinte', 'un millón', 'dos millones', 'veinte', 'cinco pesos', 'CINCO MIL', 'Quinientas', 'medio millón']) {
    assert.equal(motivo(`gastar ${x}`), 'CONTIENE_IMPORTE', x)
  }
})

test('cifras que no son ASCII son un intento de esquivar las reglas', () => {
  for (const x of ['gastar １２３４', 'gastar ٣٣٣٣', 'gastar ५०००']) assert.equal(motivo(x), 'CONTIENE_IMPORTE', x)
})

test('los anios 20xx pasan y no se rechazan', () => {
  pasa('en 2027')
  pasa('en enero de 2030')
  assert.equal(motivo('gastar 2027000'), 'CONTIENE_IMPORTE')
})

test('una k pegada a una palabra no es un importe', () => {
  pasa('dentro de 2 kilometros de trabajo')
})

test('un marcador no hace pasar un importe pegado', () => {
  assert.equal(motivo('{IMPORTE_1} y ademas 5000'), 'CONTIENE_IMPORTE')
})

test('palabras parecidas a las de importe no se rechazan', () => {
  pasa('mi familiar vive en milla verde')
  pasa('la ciencia de ahorrar')
})
