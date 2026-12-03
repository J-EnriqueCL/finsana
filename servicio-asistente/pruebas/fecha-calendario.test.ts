import { test } from 'node:test'
import assert from 'node:assert/strict'
import { aplicarFechaCalendario, extraerFechaCalendario } from '../supabase/functions/_compartido/fecha-calendario.ts'
import { procesarConsulta } from '../supabase/functions/_compartido/servicio.ts'
import { diaDeNegocio } from '../supabase/functions/_compartido/dia.ts'
import { idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { CuotasMemoria, ProveedorSimulado, UID_A, relojFijo } from './ayudas.ts'

// Fechas de calendario: el CODIGO extrae «mes de anio» y las entrega al telefono como `anio` y `mes`; el telefono las resuelve con su reloj.
// El proxy no usa ningun reloj para esto: por eso no hay desfase de zona horaria (opcion 1 de docs/asistente-chat.md §17.17).

const GASTO = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } }
const FECHA = { herramienta: 'resolver_fecha', parametros: { meses: '0' } }
const FUERA = { herramienta: 'fuera_de_lista', parametros: {} }
const aplicar = (pregunta: string, base = GASTO) => aplicarFechaCalendario(pregunta, base)

/** Lo que el interprete del telefono acepta como fecha: exactamente `meses`, o `anio` (4 digitos) y `mes` (1 o 2 digitos), mas `importe` si es un gasto. */
function aceptaElTelefono(p: { herramienta: string; parametros: Record<string, string> }): boolean {
  const claves = Object.keys(p.parametros).filter((k) => k !== 'importe').sort().join('+')
  const v = p.parametros
  if (claves === 'meses') return /^[0-9]{1,4}$/.test(v.meses)
  if (claves === 'anio+mes') return /^[0-9]{4}$/.test(v.anio) && /^[0-9]{1,2}$/.test(v.mes)
  return false
}

test('un par mes-anio se entrega como anio y mes; el importe y la herramienta se conservan; desaparece el meses del modelo', () => {
  assert.deepEqual(aplicar('¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?', { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '3' } }), {
    herramienta: 'simular_gasto',
    parametros: { importe: '{IMPORTE_1}', anio: '2027', mes: '3' },
  })
  assert.deepEqual(aplicar('¿Qué mes es diciembre de 2026?', FECHA), { herramienta: 'resolver_fecha', parametros: { anio: '2026', mes: '12' } })
})

test('los casos de borde NO dependen de «hoy»: mismo mes, mes pasado, diciembre a enero, bisiesto y anio lejano se pasan tal cual al telefono', () => {
  const casos: Array<[string, { anio: string; mes: string }]> = [
    ['¿Puedo gastar {IMPORTE_1} en noviembre de 2026?', { anio: '2026', mes: '11' }], // mismo mes que hoy (segun el telefono)
    ['¿Puedo gastar {IMPORTE_1} en octubre de 2026?', { anio: '2026', mes: '10' }], // pasado: lo rechaza el resolutor (MES_PASADO)
    ['¿Puedo gastar {IMPORTE_1} en enero de 2027?', { anio: '2027', mes: '1' }], // diciembre -> enero
    ['¿Puedo gastar {IMPORTE_1} en febrero de 2028?', { anio: '2028', mes: '2' }], // anio bisiesto
    ['¿Puedo gastar {IMPORTE_1} en diciembre de 2099?', { anio: '2099', mes: '12' }], // lejano: lo rechaza el resolutor (horizonte)
    ['¿Puedo gastar {IMPORTE_1} en enero de 2000?', { anio: '2000', mes: '1' }],
  ]
  for (const [pregunta, esperado] of casos) {
    const r = aplicar(pregunta)
    assert.deepEqual(r, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', ...esperado } }, pregunta)
    assert.ok(aceptaElTelefono(r), pregunta)
  }
})

test('el resultado es el mismo con cualquier reloj: sin desfase de zona horaria entre el proxy y el telefono', async () => {
  const salidas: unknown[] = []
  // Instantes alrededor de un cambio de mes (UTC y zona de negocio no coinciden) y de anio.
  for (const iso of ['2026-11-30T20:00:00Z', '2026-12-01T06:59:59Z', '2026-12-01T07:00:00Z', '2027-01-01T06:59:59Z', '2027-01-01T07:00:00Z', '2028-03-01T03:00:00Z']) {
    const proveedor = new ProveedorSimulado()
    proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } }
    const r = await procesarConsulta({ uid: UID_A, pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?' }, { cuotas: new CuotasMemoria(), proveedor, ahora: relojFijo(iso) })
    assert.equal(r.tipo, 'PROPUESTA')
    if (r.tipo === 'PROPUESTA') salidas.push(r.propuesta)
  }
  for (const s of salidas) assert.deepEqual(s, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', anio: '2027', mes: '3' } })
})

test('reconoce mayusculas, acentos, «del», sin «de» y «setiembre»', () => {
  const f = (t: string) => extraerFechaCalendario(t)
  assert.deepEqual(f('MARZO DE 2027'), { tipo: 'MES_ANIO', mes: 3, anio: 2027 })
  assert.deepEqual(f('Septiembre del 2027'), { tipo: 'MES_ANIO', mes: 9, anio: 2027 })
  assert.deepEqual(f('en setiembre 2027'), { tipo: 'MES_ANIO', mes: 9, anio: 2027 })
  assert.deepEqual(f('en agosto de   2027'), { tipo: 'MES_ANIO', mes: 8, anio: 2027 })
})

test('todo mes del calendario produce un mes de 1 a 12 que el telefono acepta', () => {
  const nombres = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']
  nombres.forEach((n, i) => {
    const r = aplicar(`¿Qué pasa si gasto {IMPORTE_1} en ${n} de 2027?`)
    assert.equal(r.parametros.mes, String(i + 1), n)
    assert.ok(aceptaElTelefono(r), n)
  })
})

test('sin fecha de calendario no se toca nada: «dentro de N meses», «este mes», «mes pasado»', () => {
  for (const t of ['¿Puedo gastar {IMPORTE_1} dentro de 3 meses?', '¿Puedo gastar {IMPORTE_1} este mes?', '¿Qué mes es dentro de 12 meses?', '¿Y el mes pasado?', '¿Cuánto es {IMPORTE_1} por mes?']) {
    assert.deepEqual(extraerFechaCalendario(t), { tipo: 'NINGUNA' }, t)
    assert.deepEqual(aplicar(t), GASTO, t)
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
    assert.deepEqual(aplicar(t), FUERA, t)
  }
})

test('fuera_de_lista no se toca aunque la pregunta traiga una fecha', () => {
  assert.deepEqual(aplicarFechaCalendario('El clima de marzo de 2027', FUERA), FUERA)
})

test('la palabra «mes»/«meses» o un marcador no se confunden con un mes de calendario ni con un anio', () => {
  assert.deepEqual(extraerFechaCalendario('¿Puedo gastar {IMPORTE_20} dentro de 20 meses?'), { tipo: 'NINGUNA' })
  assert.deepEqual(extraerFechaCalendario('¿Puedo gastar {IMPORTE_2027}?'), { tipo: 'NINGUNA' })
})

// ---- Integracion con el servicio y con las cuotas

const montar = () => {
  const cuotas = new CuotasMemoria()
  const proveedor = new ProveedorSimulado()
  return { cuotas, proveedor, deps: { cuotas, proveedor, ahora: relojFijo('2026-11-30T20:00:00Z') } }
}

test('servicio: «marzo de 2027» sale como anio=2027 y mes=3, sin fallo y con UNA consulta', async () => {
  const { cuotas, proveedor, deps } = montar()
  proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '3' } }
  const r = await procesarConsulta({ uid: UID_A, pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?' }, deps)
  assert.equal(r.tipo, 'PROPUESTA')
  if (r.tipo === 'PROPUESTA') assert.deepEqual(r.propuesta, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', anio: '2027', mes: '3' } })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), diaDeNegocio(deps.ahora())), { consultas: 1, fallos: 0 })
})

test('servicio: una pregunta con mes y anio NO suma fallos, sea aceptada, pasada, ambigua o lejana', async () => {
  const { cuotas, proveedor, deps } = montar()
  const vistas: string[] = []
  for (const pregunta of [
    '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?',
    '¿Qué pasa si gasto {IMPORTE_1} en octubre de 2026?', // pasada: la rechaza el telefono, no es fallo del proxy
    '¿Qué pasa si gasto {IMPORTE_1} en marzo?', // ambigua -> fuera_de_lista
    '¿Qué pasa si gasto {IMPORTE_1} en 2027?', // ambigua -> fuera_de_lista
    '¿Qué pasa si gasto {IMPORTE_1} en enero de 2099?', // lejana: la rechaza el telefono
  ]) {
    proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '0' } }
    const r = await procesarConsulta({ uid: UID_A, pregunta }, deps)
    assert.equal(r.tipo, 'PROPUESTA', pregunta)
    if (r.tipo === 'PROPUESTA') vistas.push(r.propuesta.herramienta + ':' + (r.propuesta.parametros.anio ?? '-') + '-' + (r.propuesta.parametros.mes ?? '-'))
  }
  assert.deepEqual(vistas, ['simular_gasto:2027-3', 'simular_gasto:2026-10', 'fuera_de_lista:---', 'fuera_de_lista:---', 'simular_gasto:2099-1'])
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), diaDeNegocio(deps.ahora())), { consultas: 5, fallos: 0 })
})

test('servicio: SOLO una respuesta mal formada del modelo cuenta como fallo, incluso en una pregunta con mes y anio', async () => {
  const { cuotas, proveedor, deps } = montar()
  // El modelo ya no tiene permitido anio+mes: devolverlos es una respuesta invalida y suma UN fallo.
  proveedor.porOmision = { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', anio: '2027', mes: '3' } }
  const r = await procesarConsulta({ uid: UID_A, pregunta: '¿Qué pasa si gasto {IMPORTE_1} en marzo de 2027?' }, deps)
  assert.deepEqual(r, { tipo: 'FALLO', fallo: 'RESPUESTA_INVALIDA', estadoHttp: null })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), diaDeNegocio(deps.ahora())), { consultas: 0, fallos: 1 })
})
