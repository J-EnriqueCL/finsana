import { test } from 'node:test'
import assert from 'node:assert/strict'
import { aplicarFechaCalendario, extraerFechaCalendario, mesDeNegocio, mesesHasta, MAXIMO_DE_MESES } from '../supabase/functions/_compartido/fecha-calendario.ts'
import { procesarConsulta } from '../supabase/functions/_compartido/servicio.ts'
import { FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { diaDeNegocio } from '../supabase/functions/_compartido/dia.ts'
import { idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { CuotasMemoria, ProveedorSimulado, UID_A, relojFijo } from './ayudas.ts'

// Fechas de calendario calculadas por el codigo (el modelo ya no las interpreta). «Hoy» es siempre un parametro: nada depende del reloj real.

const GASTO = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } }
const FECHA = { herramienta: 'resolver_fecha', parametros: { meses: '0' } }
const aplicar = (pregunta: string, hoy: { anio: number; mes: number }, base = GASTO) => aplicarFechaCalendario(pregunta, base, hoy)
const meses = (r: { parametros: Record<string, string> }) => r.parametros.meses
const FUERA = { herramienta: 'fuera_de_lista', parametros: {} }

test('mesesHasta: mismo mes, siguiente, mes pasado, de diciembre a enero y varios anios', () => {
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2026, 11), 0)
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2026, 12), 1)
  assert.equal(mesesHasta({ anio: 2026, mes: 12 }, 2027, 1), 1)
  assert.equal(mesesHasta({ anio: 2026, mes: 1 }, 2026, 12), 11)
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2026, 10), -1)
  assert.equal(mesesHasta({ anio: 2026, mes: 1 }, 2025, 12), -1)
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2027, 3), 4)
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2028, 1), 14)
  assert.equal(mesesHasta({ anio: 2026, mes: 11 }, 2099, 12), 73 * 12 + 1)
})

test('mismo mes: «este mes» escrito con nombre da 0 (no es un error ni «fuera»)', () => {
  const r = aplicar('¿Puedo gastar {IMPORTE_1} en noviembre de 2026?', { anio: 2026, mes: 11 })
  assert.deepEqual(r, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } })
})

test('mes pasado: queda fuera_de_lista (no se inventa una fecha negativa)', () => {
  assert.deepEqual(aplicar('¿Puedo gastar {IMPORTE_1} en octubre de 2026?', { anio: 2026, mes: 11 }), FUERA)
  assert.deepEqual(aplicar('¿Qué mes es enero de 2020?', { anio: 2026, mes: 11 }, FECHA), FUERA)
})

test('de diciembre a enero cruza el anio', () => {
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en enero de 2027?', { anio: 2026, mes: 12 })), '1')
  assert.equal(meses(aplicar('¿Qué mes es diciembre de 2026?', { anio: 2026, mes: 11 }, FECHA)), '1')
})

test('bisiesto: solo cuentan meses de calendario; el 29 de febrero no cambia nada', () => {
  // 2028 es bisiesto. El instante 2028-03-01T03:00Z es todavia el 29 de febrero en America/Mazatlan (UTC-7).
  assert.deepEqual(mesDeNegocio(new Date('2028-03-01T03:00:00Z')), { anio: 2028, mes: 2 })
  assert.deepEqual(mesDeNegocio(new Date('2028-03-01T07:00:00Z')), { anio: 2028, mes: 3 })
  const hoy = mesDeNegocio(new Date('2028-03-01T03:00:00Z'))
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en febrero de 2029?', hoy)), '12')
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en marzo de 2028?', hoy)), '1')
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en febrero de 2028?', hoy)), '0')
  assert.equal(mesesHasta({ anio: 2027, mes: 2 }, 2028, 2), 12)
})

test('el cambio de mes se decide con la zona de negocio, no con UTC (31 de diciembre)', () => {
  assert.deepEqual(mesDeNegocio(new Date('2027-01-01T06:59:59Z')), { anio: 2026, mes: 12 })
  assert.deepEqual(mesDeNegocio(new Date('2027-01-01T07:00:00Z')), { anio: 2027, mes: 1 })
})

test('anio lejano: dentro del limite se calcula; mas alla queda fuera_de_lista', () => {
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en diciembre de 2099?', { anio: 2026, mes: 11 })), String(73 * 12 + 1))
  assert.deepEqual(aplicar('¿Puedo gastar {IMPORTE_1} en diciembre de 2099?', { anio: 2000, mes: 1 }), FUERA)
  assert.equal(MAXIMO_DE_MESES, 999)
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en enero de 2083?', { anio: 2000, mes: 1 })), '996')
  assert.equal(meses(aplicar('¿Puedo gastar {IMPORTE_1} en abril de 2083?', { anio: 2000, mes: 1 })), '999')
  assert.deepEqual(aplicar('¿Puedo gastar {IMPORTE_1} en mayo de 2083?', { anio: 2000, mes: 1 }), FUERA)
})

test('el codigo SUSTITUYE lo que dijo el modelo y conserva el importe y la herramienta', () => {
  const marzo = aplicar('¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?', { anio: 2026, mes: 11 }, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '3' } })
  assert.deepEqual(marzo, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '4' } }) // el modelo dijo 3 (el error silencioso medido)
  assert.deepEqual(aplicar('¿Qué mes es marzo de 2027?', { anio: 2026, mes: 11 }, FECHA), { herramienta: 'resolver_fecha', parametros: { meses: '4' } })
})

test('reconoce mayusculas, acentos, «del», sin «de» y «setiembre»', () => {
  const f = (t: string) => extraerFechaCalendario(t)
  assert.deepEqual(f('MARZO DE 2027'), { tipo: 'MES_ANIO', mes: 3, anio: 2027 })
  assert.deepEqual(f('Septiembre del 2027'), { tipo: 'MES_ANIO', mes: 9, anio: 2027 })
  assert.deepEqual(f('en setiembre 2027'), { tipo: 'MES_ANIO', mes: 9, anio: 2027 })
  assert.deepEqual(f('en agosto de   2027'), { tipo: 'MES_ANIO', mes: 8, anio: 2027 })
})

test('sin fecha de calendario no se toca nada: «dentro de N meses», «este mes», «mes pasado»', () => {
  for (const t of ['¿Puedo gastar {IMPORTE_1} dentro de 3 meses?', '¿Puedo gastar {IMPORTE_1} este mes?', '¿Qué mes es dentro de 12 meses?', '¿Y el mes pasado?', '¿Cuánto es {IMPORTE_1} por mes?']) {
    assert.deepEqual(extraerFechaCalendario(t), { tipo: 'NINGUNA' }, t)
    assert.deepEqual(aplicar(t, { anio: 2026, mes: 11 }), GASTO, t)
  }
})

test('ambigua (mes sin anio, anio sin mes, varias fechas, mes y anio separados) = fuera_de_lista, nunca una suposicion', () => {
  for (const t of [
    '¿Puedo gastar {IMPORTE_1} en marzo?',
    '¿Puedo gastar {IMPORTE_1} en 2027?',
    '¿Puedo gastar {IMPORTE_1} entre marzo de 2027 y abril de 2027?',
    '¿Puedo gastar {IMPORTE_1} en marzo de 2027 o en 2028?',
    '¿Puedo gastar {IMPORTE_1} en marzo y en 2027?',
    '¿Puedo gastar {IMPORTE_1} en 2027, en marzo?',
  ]) {
    assert.deepEqual(extraerFechaCalendario(t), { tipo: 'AMBIGUA' }, t)
    assert.deepEqual(aplicar(t, { anio: 2026, mes: 11 }), FUERA, t)
  }
})

test('fuera_de_lista no se toca aunque la pregunta traiga una fecha', () => {
  assert.deepEqual(aplicarFechaCalendario('El clima de marzo de 2027', FUERA, { anio: 2026, mes: 11 }), FUERA)
})

test('la palabra «mes»/«meses» o un marcador no se confunden con un mes de calendario ni con un anio', () => {
  assert.deepEqual(extraerFechaCalendario('¿Puedo gastar {IMPORTE_20} dentro de 20 meses?'), { tipo: 'NINGUNA' })
  assert.deepEqual(extraerFechaCalendario('¿Puedo gastar {IMPORTE_2027}?'), { tipo: 'NINGUNA' })
})

// ---- Integracion con el servicio y con las cuotas

const montar = (ahoraIso: string) => {
  const cuotas = new CuotasMemoria()
  const proveedor = new ProveedorSimulado()
  const deps = { cuotas, proveedor, ahora: relojFijo(ahoraIso) }
  return { cuotas, proveedor, deps }
}

test('servicio: «marzo de 2027» con el modelo diciendo meses=3 sale como 4, sin fallo y con UNA consulta', async () => {
  const { cuotas, proveedor, deps } = montar('2026-11-30T20:00:00Z')
  proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '3' } }
  const r = await procesarConsulta({ uid: UID_A, pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?' }, deps)
  assert.equal(r.tipo, 'PROPUESTA')
  if (r.tipo === 'PROPUESTA') assert.deepEqual(r.propuesta, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '4' } })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), diaDeNegocio(deps.ahora())), { consultas: 1, fallos: 0 })
})

test('servicio: una pregunta con mes y anio NO suma fallos: ni aceptada, ni pasada, ni ambigua, ni muy lejana', async () => {
  const { cuotas, proveedor, deps } = montar('2026-11-30T20:00:00Z')
  const id = await idOfuscado(UID_A)
  const dia = diaDeNegocio(deps.ahora())
  const vistas: string[] = []
  for (const pregunta of [
    '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?', // aceptada -> 4
    '¿Qué pasa si gasto {IMPORTE_1} en octubre de 2026?', // pasada -> fuera_de_lista
    '¿Qué pasa si gasto {IMPORTE_1} en marzo?', // ambigua -> fuera_de_lista
    '¿Qué pasa si gasto {IMPORTE_1} en 2027?', // ambigua -> fuera_de_lista
    '¿Qué pasa si gasto {IMPORTE_1} en enero de 2028?', // aceptada -> 14
  ]) {
    proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } }
    const r = await procesarConsulta({ uid: UID_A, pregunta }, deps)
    assert.equal(r.tipo, 'PROPUESTA', pregunta)
    if (r.tipo === 'PROPUESTA') vistas.push(r.propuesta.herramienta + ':' + (r.propuesta.parametros.meses ?? '-'))
  }
  assert.deepEqual(vistas, ['simular_gasto:4', 'fuera_de_lista:-', 'fuera_de_lista:-', 'fuera_de_lista:-', 'simular_gasto:14'])
  assert.deepEqual(cuotas.estado(id, dia), { consultas: 5, fallos: 0 })
})

test('servicio: SOLO una respuesta mal formada del modelo cuenta como fallo, incluso en una pregunta con mes y anio', async () => {
  const { cuotas, proveedor, deps } = montar('2026-11-30T20:00:00Z')
  // El formato antiguo (anio+mes) que el modelo ya no tiene permitido: es una respuesta invalida y suma UN fallo.
  proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', anio: '2027', mes: '3' } }
  const r = await procesarConsulta({ uid: UID_A, pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?' }, deps)
  assert.deepEqual(r, { tipo: 'FALLO', fallo: 'RESPUESTA_INVALIDA', estadoHttp: null })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), diaDeNegocio(deps.ahora())), { consultas: 0, fallos: 1 })
  assert.ok(FALLOS_POR_DIA === 5)
})
