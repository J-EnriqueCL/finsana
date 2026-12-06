import { test } from 'node:test'
import assert from 'node:assert/strict'
import { HERRAMIENTAS, normalizarPropuesta } from '../supabase/functions/_compartido/propuesta.ts'

const valida = (x: unknown) => {
  const p = normalizarPropuesta(x)
  assert.notEqual(p, null, `se esperaba aceptar: ${JSON.stringify(x)}`)
  return p!
}
const invalida = (x: unknown) => assert.equal(normalizarPropuesta(x), null, `se esperaba rechazo: ${JSON.stringify(x)}`)
const p = (herramienta: unknown, parametros: unknown) => ({ herramienta, parametros })

test('viabilidad_gasto: la fecha es obligatoria y el importe opcional, siempre como marcador', () => {
  assert.deepEqual(valida(p('viabilidad_gasto', { meses: '1' })), p('viabilidad_gasto', { meses: '1' }))
  assert.deepEqual(valida(p('viabilidad_gasto', { importe: '{IMPORTE_1}', meses: '4' })).parametros, { importe: '{IMPORTE_1}', meses: '4' })
  invalida(p('viabilidad_gasto', {}))
  invalida(p('viabilidad_gasto', { importe: '{IMPORTE_1}' }))
  for (const importe of ['', '5000', '$5000', 'mil', null]) invalida(p('viabilidad_gasto', { importe, meses: '1' }))
  invalida(p('viabilidad_gasto', { meses: '1', destino: 'Miami' }))
  invalida(p('viabilidad_gasto', { anio: '2027', mes: '1' }))
})

test('acepta las demas herramientas con parametros bien formados', () => {
  assert.deepEqual(valida(p('simular_gasto', { importe: '{IMPORTE_1}', meses: '2' })), p('simular_gasto', { importe: '{IMPORTE_1}', meses: '2' }))
  assert.deepEqual(valida(p('resolver_fecha', { meses: '0' })).parametros, { meses: '0' })
  assert.deepEqual(valida(p('fuera_de_lista', {})), p('fuera_de_lista', {}))
  assert.deepEqual([...HERRAMIENTAS], ['resolver_fecha', 'simular_gasto', 'viabilidad_gasto', 'fuera_de_lista'])
})

test('lo que no es un objeto con exactamente herramienta y parametros', () => {
  for (const x of [null, undefined, 'texto', 5, [], [p('fuera_de_lista', {})], {}, { herramienta: 'fuera_de_lista' }, { parametros: {} }]) invalida(x)
  invalida({ ...p('fuera_de_lista', {}), extra: 1 })
  invalida({ ...p('resolver_fecha', { meses: '2' }), explicacion: 'te recomiendo gastar menos' })
  // Una clave de mas que ordena DESPUES de «parametros» tambien se rechaza (no solo las que ordenan antes).
  invalida({ ...p('resolver_fecha', { meses: '2' }), zeta: 1 })
  invalida({ ...p('fuera_de_lista', {}), zzz: 'x', yyy: 'y' })
})

test('herramientas fuera de la lista cerrada', () => {
  for (const h of ['', 'leer_saldos', 'crear_movimiento', 'SIMULAR_GASTO', ' simular_gasto', 'simular_gasto ', 5, null, undefined, ['simular_gasto']]) invalida(p(h, { meses: '2' }))
})

test('parametros: no es un objeto', () => {
  for (const x of [null, undefined, 'meses', 5, [], [['meses', '2']]]) invalida(p('resolver_fecha', x))
})

test('el importe solo puede ser un marcador: una cifra real nunca sale del proxy', () => {
  for (const v of ['5000', '5,000', '$5000', '5k', '5000.00', 'cinco mil', '{IMPORTE_1} ', ' {IMPORTE_1}', '{importe_1}', '{IMPORTE_123}', '{IMPORTE_1}{IMPORTE_2}', 5000]) {
    invalida(p('simular_gasto', { importe: v, meses: '2' }))
  }
})

test('valores de fecha: solo digitos con la longitud de cada campo', () => {
  for (const v of ['', '-1', '+2', '2.0', '2,0', ' 2', '2 ', 'dos', '12345', '２', 2]) invalida(p('resolver_fecha', { meses: v }))
  invalida(p('resolver_fecha', { anio: '27', mes: '3' }))
  invalida(p('resolver_fecha', { anio: '20277', mes: '3' }))
  invalida(p('resolver_fecha', { anio: '2027', mes: '123' }))
})

test('claves que no corresponden a la herramienta', () => {
  invalida(p('resolver_fecha', { importe: '{IMPORTE_1}', meses: '2' }))
  invalida(p('fuera_de_lista', { meses: '2' }))
  invalida(p('simular_gasto', { cuenta: 'otra' }))
  invalida(p('simular_gasto', { importe: '{IMPORTE_1}', meses: '2', extra: '1' }))
})

test('valores demasiado largos', () => {
  invalida(p('resolver_fecha', { meses: '1'.repeat(41) }))
})

test('una clave __proto__ de un JSON no se cuela', () => {
  invalida(JSON.parse('{"herramienta":"resolver_fecha","parametros":{"__proto__":"x"}}'))
  invalida(JSON.parse('{"herramienta":"resolver_fecha","parametros":{"meses":"2"},"__proto__":{"x":1}}'))
})

test('devuelve una copia limpia y no el objeto original', () => {
  const original = p('resolver_fecha', { meses: '2' })
  const r = valida(original)
  assert.notEqual(r, original)
  assert.notEqual(r.parametros, original.parametros)
})
