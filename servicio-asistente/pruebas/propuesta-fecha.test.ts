import { test } from 'node:test'
import assert from 'node:assert/strict'
import { normalizarPropuesta } from '../supabase/functions/_compartido/propuesta.ts'

// La fecha del contrato con el modelo es SOLO «meses» (las fechas de calendario las calcula fecha-calendario.ts; ver fecha-calendario.test.ts).

const valida = (x: unknown) => assert.notEqual(normalizarPropuesta(x), null, `se esperaba aceptar: ${JSON.stringify(x)}`)
const invalida = (x: unknown) => assert.equal(normalizarPropuesta(x), null, `se esperaba rechazo: ${JSON.stringify(x)}`)
const p = (herramienta: string, parametros: Record<string, string>) => ({ herramienta, parametros })

test('el anio y el mes ya no forman parte del contrato: cualquier combinacion con ellos se rechaza', () => {
  for (const params of [
    { importe: '{IMPORTE_1}', anio: '2027', mes: '3' },
    { importe: '{IMPORTE_1}', anio: '2027' },
    { importe: '{IMPORTE_1}', mes: '3' },
    { importe: '{IMPORTE_1}', meses: '2', anio: '2027' },
    { importe: '{IMPORTE_1}', meses: '2', mes: '3' },
    { importe: '{IMPORTE_1}', meses: '2', anio: '2027', mes: '3' },
    { importe: '{IMPORTE_1}', mes: '3', meses: '2027' },
  ]) invalida(p('simular_gasto', params))
  for (const params of [{ anio: '2027' }, { mes: '3' }, { anio: '2026', mes: '12' }, { meses: '2', anio: '2027' }, { meses: '2', mes: '3' }, { meses: '2', anio: '2027', mes: '3' }]) {
    invalida(p('resolver_fecha', params))
  }
})

test('sin «meses» no hay fecha: se rechaza', () => {
  invalida(p('simular_gasto', { importe: '{IMPORTE_1}' }))
  invalida(p('resolver_fecha', {}))
})

test('simular un gasto exige el importe; resolver una fecha no lo admite', () => {
  invalida(p('simular_gasto', { meses: '2' }))
  invalida(p('resolver_fecha', { importe: '{IMPORTE_1}', meses: '2' }))
})

test('un valor de cuatro digitos en «meses» es un anio mal colocado: se rechaza; de tres digitos pasa', () => {
  for (const v of ['2027', '2026', '1234', '0000']) invalida(p('resolver_fecha', { meses: v }))
  valida(p('resolver_fecha', { meses: '999' }))
  valida(p('simular_gasto', { importe: '{IMPORTE_1}', meses: '100' }))
})

test('las combinaciones correctas siguen pasando', () => {
  valida(p('simular_gasto', { importe: '{IMPORTE_1}', meses: '0' }))
  valida(p('resolver_fecha', { meses: '24' }))
  valida(p('fuera_de_lista', {}))
})
