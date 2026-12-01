import { test } from 'node:test'
import assert from 'node:assert/strict'
import { procesarConsulta } from '../supabase/functions/_compartido/servicio.ts'
import type { Dependencias } from '../supabase/functions/_compartido/servicio.ts'
import { ErrorDeProveedor } from '../supabase/functions/_compartido/proveedor.ts'
import { idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { CuotasMemoria, PREGUNTA_OK, PROPUESTA_OK, ProveedorSimulado, UID_A, UID_B, relojFijo } from './ayudas.ts'

const DIA = '2026-11-29'
function montar(iso = '2026-11-29T20:00:00Z') {
  const cuotas = new CuotasMemoria()
  const proveedor = new ProveedorSimulado()
  const deps: Dependencias = { cuotas, proveedor, ahora: relojFijo(iso) }
  return { cuotas, proveedor, deps }
}

test('una consulta valida devuelve la propuesta normalizada y las cuotas restantes', async () => {
  const { deps, proveedor } = montar()
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r, { tipo: 'PROPUESTA', propuesta: PROPUESTA_OK, consultasRestantes: 19, fallosRestantes: 5, uso: null })
  assert.deepEqual(proveedor.preguntas, [PREGUNTA_OK])
})

test('una pregunta invalida no gasta cuota ni llega al proveedor', async () => {
  const { deps, proveedor, cuotas } = montar()
  const r = await procesarConsulta({ uid: UID_A, pregunta: 'gastar 5000' }, deps)
  assert.deepEqual(r, { tipo: 'PREGUNTA_INVALIDA', motivo: 'CONTIENE_IMPORTE' })
  assert.equal(proveedor.preguntas.length, 0)
  assert.equal(cuotas.filas.size, 0)
})

test('la consulta 21 del dia se rechaza sin llamar al proveedor', async () => {
  const { deps, proveedor } = montar()
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)).tipo, 'PROPUESTA')
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r, { tipo: 'CUOTA_AGOTADA', motivo: 'CONSULTAS' })
  assert.equal(proveedor.preguntas.length, CONSULTAS_POR_DIA)
})

test('las cuotas son por cuenta', async () => {
  const { deps } = montar()
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)).tipo, 'CUOTA_AGOTADA')
  assert.equal((await procesarConsulta({ uid: UID_B, pregunta: PREGUNTA_OK }, deps)).tipo, 'PROPUESTA')
})

test('veinte consultas simultaneas mas diez: exactamente 20 pasan', async () => {
  const { deps } = montar()
  const rs = await Promise.all(Array.from({ length: 30 }, () => procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)))
  assert.equal(rs.filter((r) => r.tipo === 'PROPUESTA').length, 20)
  assert.equal(rs.filter((r) => r.tipo === 'CUOTA_AGOTADA').length, 10)
})

test('una llamada fallida no gasta la cuota de 20 y suma un fallo', async () => {
  const { deps, proveedor, cuotas } = montar()
  proveedor.cola.push(new ErrorDeProveedor('TIEMPO_AGOTADO'))
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r, { tipo: 'FALLO', fallo: 'TIEMPO_AGOTADO', estadoHttp: null })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), DIA), { consultas: 0, fallos: 1 })
})

test('los tres tipos de fallo: proveedor, tiempo agotado y respuesta invalida', async () => {
  for (const [entrada, esperado] of [
    [new ErrorDeProveedor('PROVEEDOR'), 'PROVEEDOR'],
    [new ErrorDeProveedor('TIEMPO_AGOTADO'), 'TIEMPO_AGOTADO'],
    [new ErrorDeProveedor('RESPUESTA_INVALIDA'), 'RESPUESTA_INVALIDA'],
    [new Error('algo inesperado con la pregunta {IMPORTE_1}'), 'PROVEEDOR'],
  ] as const) {
    const { deps, proveedor } = montar()
    proveedor.cola.push(entrada)
    assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: esperado, estadoHttp: null })
  }
})

test('una propuesta que no encaja es una respuesta invalida y cuenta como fallo', async () => {
  for (const mala of [null, 'texto', { herramienta: 'leer_saldos', parametros: {} }, { herramienta: 'simular_gasto', parametros: { importe: '5000' } }, { ...PROPUESTA_OK, extra: 1 }]) {
    const { deps, proveedor, cuotas } = montar()
    proveedor.cola.push(mala)
    assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: 'RESPUESTA_INVALIDA', estadoHttp: null })
    assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), DIA), { consultas: 0, fallos: 1 })
  }
})

test('cinco fallos agotan la cuota de fallos y la sexta consulta no llega al proveedor', async () => {
  const { deps, proveedor, cuotas } = montar()
  for (let i = 0; i < FALLOS_POR_DIA; i++) {
    proveedor.cola.push(new ErrorDeProveedor('PROVEEDOR'))
    assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)).tipo, 'FALLO')
  }
  assert.equal(proveedor.preguntas.length, FALLOS_POR_DIA)
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r, { tipo: 'CUOTA_AGOTADA', motivo: 'FALLOS' })
  assert.equal(proveedor.preguntas.length, FALLOS_POR_DIA)
  // Los fallos no gastaron la cuota de 20.
  assert.equal(cuotas.estado(await idOfuscado(UID_A), DIA)!.consultas, 0)
})

test('los fallos se miran antes que las consultas: con ambas agotadas el motivo es FALLOS', async () => {
  const { deps, cuotas } = montar()
  cuotas.filas.set(`${await idOfuscado(UID_A)}|${DIA}`, { consultas: CONSULTAS_POR_DIA, fallos: FALLOS_POR_DIA })
  assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'CUOTA_AGOTADA', motivo: 'FALLOS' })
})

test('la cuota se reinicia a la medianoche de Mazatlan, no a la de UTC', async () => {
  const antes = montar('2026-11-30T06:59:59Z') // 23:59:59 del 29
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, antes.deps)
  assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, antes.deps)).tipo, 'CUOTA_AGOTADA')
  // Mismas cuotas, un segundo despues: ya es el 30 en Mazatlan.
  const despues: Dependencias = { ...antes.deps, ahora: relojFijo('2026-11-30T07:00:00Z') }
  assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, despues)).tipo, 'PROPUESTA')
  // A las 00:00 UTC del 30 (17:00 del 29 en Mazatlan) todavia es el dia anterior.
  const aMedianocheUtc: Dependencias = { ...antes.deps, ahora: relojFijo('2026-11-30T00:00:00Z') }
  assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, aMedianocheUtc)).tipo, 'CUOTA_AGOTADA')
})

test('un uid que no es canonico lanza y no gasta cuota', async () => {
  const { deps, cuotas } = montar()
  await assert.rejects(procesarConsulta({ uid: 'persona@ejemplo.com', pregunta: PREGUNTA_OK }, deps))
  assert.equal(cuotas.filas.size, 0)
})

test('si las cuotas fallan, el error se propaga y no se llama al proveedor', async () => {
  const { deps, proveedor } = montar()
  deps.cuotas = { reservar: async () => { throw new Error('base caida') }, registrarFallo: async () => {} }
  await assert.rejects(procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps))
  assert.equal(proveedor.preguntas.length, 0)
})

test('el resultado no contiene nada mas que la propuesta y los contadores', async () => {
  const { deps } = montar()
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(Object.keys(r).sort(), ['consultasRestantes', 'fallosRestantes', 'propuesta', 'tipo', 'uso'])
  const texto = JSON.stringify(r)
  assert.ok(!texto.includes(UID_A))
  assert.ok(!texto.includes('Puedo gastar'))
})

// ---- limite del proveedor (429), estado HTTP, uso de tokens y variantes ----------------------------------------------------------------------------

test('el limite del proveedor (429) devuelve la consulta y NO cuenta como fallo de la persona', async () => {
  const { deps, proveedor, cuotas } = montar()
  proveedor.cola.push(new ErrorDeProveedor('LIMITE_PROVEEDOR', 429))
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r, { tipo: 'FALLO', fallo: 'LIMITE_PROVEEDOR', estadoHttp: 429 })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), DIA), { consultas: 0, fallos: 0 })
})

test('veinte limites seguidos del proveedor nunca agotan la cuota de fallos de la persona', async () => {
  const { deps, proveedor } = montar()
  for (let i = 0; i < 20; i++) proveedor.cola.push(new ErrorDeProveedor('LIMITE_PROVEEDOR', 429))
  for (let i = 0; i < 20; i++) assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)).tipo, 'FALLO')
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.equal(r.tipo, 'PROPUESTA')
  assert.equal(r.tipo === 'PROPUESTA' ? r.fallosRestantes : -1, 5)
})

test('un fallo normal del proveedor lleva su estado HTTP y SI cuenta', async () => {
  const { deps, proveedor, cuotas } = montar()
  proveedor.cola.push(new ErrorDeProveedor('PROVEEDOR', 503))
  assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: 'PROVEEDOR', estadoHttp: 503 })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), DIA), { consultas: 0, fallos: 1 })
})

test('un error que no es del proveedor no trae estado HTTP', async () => {
  const { deps, proveedor } = montar()
  proveedor.cola.push(new Error('boom'))
  assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: 'PROVEEDOR', estadoHttp: null })
})

test('el uso de tokens que informa el proveedor llega al resultado', async () => {
  const { deps, proveedor } = montar()
  proveedor.uso = { entrada: 700, salida: 40, razonamiento: 0, total: 740 }
  const r = await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  assert.deepEqual(r.tipo === 'PROPUESTA' ? r.uso : null, { entrada: 700, salida: 40, razonamiento: 0, total: 740 })
})

test('la variante se pasa al proveedor solo si se pide', async () => {
  const { deps, proveedor } = montar()
  await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)
  await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK, variante: 'v0' }, deps)
  assert.deepEqual(proveedor.opciones, [undefined, { variante: 'v0' }])
})

test('una combinacion de fecha invalida del modelo es una respuesta invalida y SI cuenta como fallo', async () => {
  const { deps, proveedor, cuotas } = montar()
  proveedor.cola.push({ herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', mes: '3', meses: '2027' } })
  assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: 'RESPUESTA_INVALIDA', estadoHttp: null })
  assert.deepEqual(cuotas.estado(await idOfuscado(UID_A), DIA), { consultas: 0, fallos: 1 })
})
