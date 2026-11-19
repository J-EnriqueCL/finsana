import { test } from 'node:test'
import assert from 'node:assert/strict'
import { ErrorDeGoogle } from '../supabase/functions/_compartido/google.ts'
import { huellaDeToken, idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { ErrorDeServicio, aplicarNotificacion, borrarDerechos, consultarDerecho, verificarCompra } from '../supabase/functions/_compartido/servicio.ts'
import { GoogleSimulado, PRODUCTOS, RepoMemoria, UID_A, UID_B, dependencias } from './ayudas.ts'

const TOKEN_C = 'token-compra-inicial-0001'
const TOKEN_S = 'token-suscripcion-0002'
const AHORA = '2026-11-18T12:00:00.000Z'

async function escenario() {
  const repo = new RepoMemoria()
  const google = new GoogleSimulado()
  const idA = await idOfuscado(UID_A)
  google.compras.set(TOKEN_C, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: idA })
  google.suscripciones.set(TOKEN_S, { estado: 'ACTIVA', vigenteHasta: '2027-11-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
  return { repo, google, idA, deps: dependencias(repo, google) }
}
const compra = (uid = UID_A, token = TOKEN_C) => ({ uid, tokenDeCompra: token, tipo: 'COMPRA_INICIAL' as const, producto: PRODUCTOS.compraInicial })
const subs = (uid = UID_A, token = TOKEN_S) => ({ uid, tokenDeCompra: token, tipo: 'SUSCRIPCION' as const, producto: PRODUCTOS.suscripcion })
const codigo = (estado: number, c: string) => (e: unknown) => e instanceof ErrorDeServicio && e.estado === estado && e.codigo === c

// ------------------------------------------------------------------------------------------------ verificar
test('verificar una compra inicial la ata a la cuenta y devuelve el derecho con la confirmacion de ahora', async () => {
  const { deps, repo, idA } = await escenario()
  const r = await verificarCompra(compra(), deps)
  assert.ok(!r.pendiente)
  assert.deepEqual(r.derecho, {
    compraInicial: { compradaEn: '2026-11-01T10:00:00.000Z', reembolsada: false }, suscripcion: null, ultimaConfirmacion: AHORA, enRevision: false,
  })
  assert.equal(repo.compras.get(await huellaDeToken(TOKEN_C))?.idOfuscado, idA)
  assert.equal(repo.derechos.get(idA)?.compraEn, '2026-11-01T10:00:00.000Z')
})

test('verificar una suscripcion guarda su estado y su vencimiento, y no pisa la compra inicial', async () => {
  const { deps } = await escenario()
  await verificarCompra(compra(), deps)
  const r = await verificarCompra(subs(), deps)
  assert.ok(!r.pendiente)
  assert.deepEqual(r.derecho.suscripcion, { estado: 'ACTIVA', vigenteHasta: '2027-11-01T00:00:00.000Z' })
  assert.equal(r.derecho.compraInicial?.compradaEn, '2026-11-01T10:00:00.000Z')
})

test('el servidor NO guarda el token de compra ni el UID: solo la huella y el identificador ofuscado', async () => {
  const { deps, repo } = await escenario()
  await verificarCompra(compra(), deps)
  const guardado = JSON.stringify([...repo.derechos.values(), ...repo.compras.entries()])
  assert.ok(!guardado.includes(TOKEN_C) && !guardado.includes(UID_A) && !guardado.includes('@'))
})

test('una compra hecha para OTRA cuenta (identificador de Google distinto) no se ata a esta', async () => {
  const { deps, google, repo } = await escenario()
  google.compras.set(TOKEN_C, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: await idOfuscado(UID_B) })
  await assert.rejects(verificarCompra(compra(), deps), codigo(403, 'CUENTA_NO_COINCIDE'))
  assert.equal(repo.compras.size, 0)
})

test('una compra sin identificador de cuenta en Google tampoco se ata', async () => {
  const { deps, google } = await escenario()
  google.compras.set(TOKEN_C, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: null })
  await assert.rejects(verificarCompra(compra(), deps), codigo(403, 'CUENTA_NO_COINCIDE'))
})

test('una compra, una cuenta: la misma huella en otra cuenta se rechaza, y en la misma cuenta es idempotente', async () => {
  const { deps, google, repo } = await escenario()
  await verificarCompra(compra(), deps)
  await verificarCompra(compra(), deps) // repetir no rompe nada
  assert.equal(repo.compras.size, 1)
  // Google ahora dice que la compra es de B (p. ej. la cuenta de A fue borrada y reasignada): la huella ya es de A.
  google.compras.set(TOKEN_C, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: await idOfuscado(UID_B) })
  await assert.rejects(verificarCompra(compra(UID_B), deps), codigo(409, 'COMPRA_DE_OTRA_CUENTA'))
  assert.equal(repo.derechos.get(await idOfuscado(UID_B))?.compraEn ?? null, null, 'B no recibe derecho')
})

test('una compra pendiente de pago no concede nada y no se guarda', async () => {
  const { deps, google, repo } = await escenario()
  google.compras.set(TOKEN_C, { estado: 'PENDIENTE', compradaEn: null, cuentaOfuscada: await idOfuscado(UID_A) })
  google.suscripciones.set(TOKEN_S, { estado: null, vigenteHasta: null, cuentaOfuscada: await idOfuscado(UID_A), pendiente: true })
  assert.deepEqual(await verificarCompra(compra(), deps), { pendiente: true })
  assert.deepEqual(await verificarCompra(subs(), deps), { pendiente: true })
  assert.equal(repo.derechos.size + repo.compras.size, 0)
})

test('una compra ya reembolsada se guarda como reembolsada (sin derecho)', async () => {
  const { deps, google, idA } = await escenario()
  google.compras.set(TOKEN_C, { estado: 'CANCELADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: idA })
  const r = await verificarCompra(compra(), deps)
  assert.ok(!r.pendiente && r.derecho.compraInicial?.reembolsada === true)
})

test('un producto ajeno, o uno que no corresponde al tipo, no se consulta siquiera', async () => {
  const { deps, google } = await escenario()
  await assert.rejects(verificarCompra({ ...compra(), producto: 'otro_producto' }, deps), codigo(400, 'PRODUCTO_DESCONOCIDO'))
  await assert.rejects(verificarCompra({ ...compra(), producto: PRODUCTOS.suscripcion }, deps), codigo(400, 'PRODUCTO_DESCONOCIDO'))
  assert.equal(google.llamadas.length, 0)
})

test('un identificador que no es UID se rechaza antes de consultar a nadie', async () => {
  const { deps, google } = await escenario()
  await assert.rejects(verificarCompra(compra('ana@ejemplo.test'), deps), /UID/)
  assert.equal(google.llamadas.length, 0)
})

test('si Google no conoce el token es 404 y si falla es 502; en ningun caso se guarda nada', async () => {
  const { deps, google, repo } = await escenario()
  await assert.rejects(verificarCompra(compra(UID_A, 'token-desconocido-9999'), deps), codigo(404, 'COMPRA_NO_ENCONTRADA'))
  google.compras.set(TOKEN_C, new ErrorDeGoogle(503, 'GOOGLE_NO_DISPONIBLE'))
  await assert.rejects(verificarCompra(compra(), deps), codigo(502, 'GOOGLE_NO_DISPONIBLE'))
  assert.equal(repo.derechos.size + repo.compras.size, 0)
})

// ------------------------------------------------------------------------------------------------ consultar y borrar
test('consultar confirma con la hora del servicio lo ya guardado, sin tocar a Google', async () => {
  const { deps, repo, idA } = await escenario()
  await verificarCompra(compra(), deps)
  repo.derechos.set(idA, { ...repo.derechos.get(idA)!, ultimaConfirmacion: '2026-01-01T00:00:00.000Z' }) // una confirmación vieja
  assert.equal((await consultarDerecho(UID_A, deps)).ultimaConfirmacion, AHORA, 'la respuesta del servicio es una confirmación de ahora')
})

test('consultar devuelve lo guardado sin tocar a Google, y sin nada si la cuenta no tiene derecho', async () => {
  const { deps, google } = await escenario()
  assert.deepEqual(await consultarDerecho(UID_A, deps), { compraInicial: null, suscripcion: null, ultimaConfirmacion: null, enRevision: false })
  await verificarCompra(compra(), deps)
  const n = google.llamadas.length
  assert.equal((await consultarDerecho(UID_A, deps)).compraInicial?.compradaEn, '2026-11-01T10:00:00.000Z')
  assert.equal(google.llamadas.length, n)
  assert.deepEqual(await consultarDerecho(UID_B, deps), { compraInicial: null, suscripcion: null, ultimaConfirmacion: null, enRevision: false }, 'cada cuenta ve solo lo suyo')
})

test('borrar la cuenta quita su derecho y sus compras, y no toca las de otra cuenta', async () => {
  const { deps, google, repo } = await escenario()
  google.compras.set('token-de-b-0000000003', { estado: 'COMPRADA', compradaEn: '2026-10-01T00:00:00.000Z', cuentaOfuscada: await idOfuscado(UID_B) })
  await verificarCompra(compra(), deps)
  await verificarCompra(compra(UID_B, 'token-de-b-0000000003'), deps)
  await borrarDerechos(UID_A, deps)
  assert.equal(repo.derechos.has(await idOfuscado(UID_A)), false)
  assert.equal(repo.compras.has(await huellaDeToken(TOKEN_C)), false)
  assert.equal(repo.derechos.has(await idOfuscado(UID_B)), true)
  assert.equal(repo.compras.size, 1)
})

// ------------------------------------------------------------------------------------------------ notificaciones
const notif = (tipo: 'SUSCRIPCION' | 'COMPRA' | 'ANULADA', token: string, id = 'm-1', extra: object = {}) =>
  ({ tipo, idMensaje: id, token, notificacion: 2, producto: PRODUCTOS.compraInicial, esSuscripcion: true, ...extra }) as never

test('una renovacion vuelve a consultar a Google y actualiza el vencimiento (el estado no sale del mensaje)', async () => {
  const { deps, google, idA, repo } = await escenario()
  await verificarCompra(subs(), deps)
  google.suscripciones.set(TOKEN_S, { estado: 'ACTIVA', vigenteHasta: '2028-11-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S), deps), 'PROCESADA')
  assert.equal(repo.derechos.get(idA)?.suscripcionHasta, '2028-11-01T00:00:00.000Z')
  assert.ok(google.llamadas.at(-1)!.startsWith('suscripcion:'))
})

test('cancelacion, gracia, retencion y vencimiento llegan tal como los informa Google', async () => {
  const { deps, google, idA, repo } = await escenario()
  await verificarCompra(subs(), deps)
  let n = 0
  for (const estado of ['CANCELADA', 'EN_GRACIA_DE_PAGO', 'EN_RETENCION', 'VENCIDA'] as const) {
    google.suscripciones.set(TOKEN_S, { estado, vigenteHasta: '2027-12-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
    await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, `m-${++n}`), deps)
    assert.equal(repo.derechos.get(idA)?.suscripcionEstado, estado)
  }
})

test('un reembolso de la compra unica la marca reembolsada y uno de la suscripcion la deja REEMBOLSADA, sin consultar a Google', async () => {
  const { deps, google, idA, repo } = await escenario()
  await verificarCompra(compra(), deps)
  await verificarCompra(subs(), deps)
  const llamadas = google.llamadas.length
  await aplicarNotificacion(notif('ANULADA', TOKEN_C, 'm-a', { esSuscripcion: false }), deps)
  await aplicarNotificacion(notif('ANULADA', TOKEN_S, 'm-b'), deps)
  assert.equal(repo.derechos.get(idA)?.compraReembolsada, true)
  assert.equal(repo.derechos.get(idA)?.suscripcionEstado, 'REEMBOLSADA')
  assert.equal(google.llamadas.length, llamadas)
})

test('idempotencia: el mismo messageId no se procesa dos veces', async () => {
  const { deps, google, idA } = await escenario()
  await verificarCompra(subs(), deps)
  google.suscripciones.set(TOKEN_S, { estado: 'ACTIVA', vigenteHasta: '2028-11-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, 'm-dup'), deps), 'PROCESADA')
  const n = google.llamadas.length
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, 'm-dup'), deps), 'DUPLICADA')
  assert.equal(google.llamadas.length, n, 'un duplicado no repite llamadas a Google')
})

test('reintentos: si el procesamiento falla se relanza el error y el mensaje se puede reenviar con exito', async () => {
  const { deps, google, idA, repo } = await escenario()
  await verificarCompra(subs(), deps)
  google.suscripciones.set(TOKEN_S, new ErrorDeGoogle(503, 'GOOGLE_NO_DISPONIBLE'))
  await assert.rejects(aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, 'm-retry'), deps), (e) => e instanceof ErrorDeGoogle)
  assert.equal(repo.mensajes.has('m-retry'), false, 'el mensaje fallido se olvida para que el reintento lo procese')
  google.suscripciones.set(TOKEN_S, { estado: 'ACTIVA', vigenteHasta: '2029-01-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, 'm-retry'), deps), 'PROCESADA')
  assert.equal(repo.derechos.get(idA)?.suscripcionHasta, '2029-01-01T00:00:00.000Z')
})

test('un token que ninguna cuenta ha atado todavia se acusa sin efecto; prueba e ignoradas, tambien', async () => {
  const { deps, repo, google } = await escenario()
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', 'token-sin-cuenta-00001'), deps), 'SIN_CUENTA')
  assert.equal(await aplicarNotificacion({ tipo: 'PRUEBA', idMensaje: 'p' }, deps), 'IGNORADA')
  assert.equal(await aplicarNotificacion({ tipo: 'IGNORADA', idMensaje: 'i' }, deps), 'IGNORADA')
  assert.equal(repo.derechos.size, 0)
  assert.equal(google.llamadas.length, 0)
})

test('una notificacion pendiente no cambia nada', async () => {
  const { deps, google, idA, repo } = await escenario()
  await verificarCompra(subs(), deps)
  const antes = JSON.stringify(repo.derechos.get(idA))
  google.suscripciones.set(TOKEN_S, { estado: null, vigenteHasta: null, cuentaOfuscada: idA, pendiente: true })
  assert.equal(await aplicarNotificacion(notif('SUSCRIPCION', TOKEN_S, 'm-p'), deps), 'IGNORADA')
  assert.equal(JSON.stringify(repo.derechos.get(idA)), antes)
})
