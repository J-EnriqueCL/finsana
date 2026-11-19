import { test } from 'node:test'
import assert from 'node:assert/strict'
import { interpretarMensaje, verificarOidc } from '../supabase/functions/_compartido/rtdn.ts'
import { PAQUETE, firmarJwt, mensajePubSub, parDeClaves } from './ayudas.ts'

const AUD = 'https://proyecto.supabase.co/functions/v1/google-rtdn'
const CUENTA = 'pubsub-push@proyecto.iam.gserviceaccount.com'
const AHORA = 1_800_000_000

const k = parDeClaves('kid-1')
const certificados = async () => ({ keys: [k.jwk] })
const cargaBuena = { iss: 'https://accounts.google.com', aud: AUD, email: CUENTA, email_verified: true, iat: AHORA - 10, exp: AHORA + 3000 }
const jwt = (carga: object = cargaBuena, cab: object = { alg: 'RS256', kid: 'kid-1', typ: 'JWT' }, clave = k.privateKey) => firmarJwt(clave, cab, carga)
const verificar = (cabecera: string | null | undefined, ahora = AHORA) => verificarOidc(cabecera, { audiencia: AUD, correoEsperado: CUENTA, certificados, ahoraSegundos: ahora })

// ------------------------------------------------------------------------------------------------ autenticidad
test('un token OIDC de Pub/Sub valido se acepta', async () => {
  assert.deepEqual(await verificar(`Bearer ${jwt()}`), { ok: true })
  assert.deepEqual(await verificar(`Bearer ${jwt({ ...cargaBuena, iss: 'accounts.google.com' })}`), { ok: true })
})

test('sin cabecera, con otro esquema o mal formado se rechaza', async () => {
  for (const c of [null, undefined, '', 'Bearer', `Basic ${jwt()}`, 'Bearer a.b', 'Bearer a.b.c.d', 'Bearer sin-puntos']) {
    assert.equal((await verificar(c)).ok, false, String(c))
  }
})

test('una firma de OTRA clave, aunque el resto sea perfecto, se rechaza', async () => {
  const otra = parDeClaves('kid-1')
  const r = await verificar(`Bearer ${jwt(cargaBuena, { alg: 'RS256', kid: 'kid-1' }, otra.privateKey)}`)
  assert.deepEqual(r, { ok: false, motivo: 'FIRMA' })
})

test('una clave desconocida o un algoritmo distinto se rechazan (incluido alg none)', async () => {
  assert.equal((await verificar(`Bearer ${jwt(cargaBuena, { alg: 'RS256', kid: 'otra-clave' })}`)).ok, false)
  assert.deepEqual(await verificar(`Bearer ${jwt(cargaBuena, { alg: 'none', kid: 'kid-1' })}`), { ok: false, motivo: 'ALGORITMO' })
  assert.deepEqual(await verificar(`Bearer ${jwt(cargaBuena, { alg: 'HS256', kid: 'kid-1' })}`), { ok: false, motivo: 'ALGORITMO' })
  const sinFirma = `${Buffer.from('{"alg":"none"}').toString('base64url')}.${Buffer.from(JSON.stringify(cargaBuena)).toString('base64url')}.`
  assert.equal((await verificar(`Bearer ${sinFirma}`)).ok, false)
})

test('audiencia, emisor, cuenta de servicio y correo verificado se comprueban uno por uno', async () => {
  const casos: Array<[string, object, string]> = [
    ['audiencia', { ...cargaBuena, aud: 'https://otro.example.com' }, 'AUDIENCIA'],
    ['emisor', { ...cargaBuena, iss: 'https://otro-emisor.example.com' }, 'EMISOR'],
    ['cuenta', { ...cargaBuena, email: 'atacante@proyecto.iam.gserviceaccount.com' }, 'CUENTA'],
    ['correo sin verificar', { ...cargaBuena, email_verified: false }, 'CUENTA'],
    ['correo verificado como texto', { ...cargaBuena, email_verified: 'true' }, 'CUENTA'],
    ['sin correo', { ...cargaBuena, email: undefined }, 'CUENTA'],
  ]
  for (const [nombre, carga, motivo] of casos) assert.deepEqual(await verificar(`Bearer ${jwt(carga)}`), { ok: false, motivo }, nombre)
})

test('un token caducado o emitido en el futuro se rechaza', async () => {
  assert.deepEqual(await verificar(`Bearer ${jwt({ ...cargaBuena, exp: AHORA - 1 })}`), { ok: false, motivo: 'CADUCADO' })
  assert.deepEqual(await verificar(`Bearer ${jwt({ ...cargaBuena, exp: AHORA })}`), { ok: false, motivo: 'CADUCADO' })
  assert.deepEqual(await verificar(`Bearer ${jwt({ ...cargaBuena, iat: AHORA + 3600 })}`), { ok: false, motivo: 'DEL_FUTURO' })
  assert.equal((await verificar(`Bearer ${jwt({ ...cargaBuena, exp: undefined })}`)).ok, false)
})

test('si los certificados no se pueden obtener, se rechaza (nunca se supone autentico)', async () => {
  const r = await verificarOidc(`Bearer ${jwt()}`, { audiencia: AUD, correoEsperado: CUENTA, certificados: async () => { throw new Error('sin red') }, ahoraSegundos: AHORA })
  assert.deepEqual(r, { ok: false, motivo: 'INVALIDO' })
})

// ------------------------------------------------------------------------------------------------ el mensaje
const base = { version: '1.0', packageName: PAQUETE, eventTimeMillis: '1700000000000' }

test('una notificacion de suscripcion trae el token y su tipo', () => {
  const r = interpretarMensaje(mensajePubSub({ ...base, subscriptionNotification: { version: '1.0', notificationType: 2, purchaseToken: 'tok-123456789' } }, 'm-77'), PAQUETE)
  assert.deepEqual(r, { ok: true, notificacion: { tipo: 'SUSCRIPCION', idMensaje: 'm-77', token: 'tok-123456789', notificacion: 2 } })
})

test('una compra unica trae token, producto y tipo', () => {
  const r = interpretarMensaje(mensajePubSub({ ...base, oneTimeProductNotification: { version: '1.0', notificationType: 1, purchaseToken: 'tok-123456789', sku: 'compra_inicial_12m' } }), PAQUETE)
  assert.deepEqual(r, { ok: true, notificacion: { tipo: 'COMPRA', idMensaje: 'm-1', token: 'tok-123456789', producto: 'compra_inicial_12m', notificacion: 1 } })
})

test('una compra anulada distingue suscripcion de compra unica', () => {
  const s = interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: 'tok-123456789', orderId: 'GS.1', productType: 1, refundType: 1 } }), PAQUETE)
  const u = interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: 'tok-123456789', orderId: 'GS.1', productType: 2, refundType: 1 } }), PAQUETE)
  assert.deepEqual(s, { ok: true, notificacion: { tipo: 'ANULADA', idMensaje: 'm-1', token: 'tok-123456789', esSuscripcion: true, idDePedido: 'GS.1' } })
  assert.deepEqual(u, { ok: true, notificacion: { tipo: 'ANULADA', idMensaje: 'm-1', token: 'tok-123456789', esSuscripcion: false, idDePedido: 'GS.1' } })
})

test('la prueba de la consola y los tipos que no afectan al derecho se aceptan sin efecto', () => {
  assert.deepEqual(interpretarMensaje(mensajePubSub({ ...base, testNotification: { version: '1.0' } }), PAQUETE), { ok: true, notificacion: { tipo: 'PRUEBA', idMensaje: 'm-1' } })
  const otra = interpretarMensaje(mensajePubSub({ ...base, pendingRefundReviewNotification: { version: '1.0', pendingRefundToken: 'x', orderId: 'o', refundReason: 7 } }), PAQUETE)
  assert.deepEqual(otra, { ok: true, notificacion: { tipo: 'IGNORADA', idMensaje: 'm-1' } })
})

test('un mensaje de OTRA aplicacion o mal formado se rechaza', () => {
  const malos: Array<[string, unknown, string]> = [
    ['otro paquete', mensajePubSub({ ...base, packageName: 'com.otra.app', subscriptionNotification: { notificationType: 2, purchaseToken: 'tok-123456789' } }), 'PAQUETE'],
    ['prueba de otro paquete', mensajePubSub({ ...base, packageName: 'com.otra.app', testNotification: { version: '1.0' } }), 'PAQUETE'],
    ['sin paquete', mensajePubSub({ subscriptionNotification: { notificationType: 2, purchaseToken: 'tok-123456789' } }), 'PAQUETE'],
    ['sin messageId', { message: { data: 'e30=' } }, 'FORMA'],
    ['sin data', { message: { messageId: 'm' } }, 'FORMA'],
    ['cuerpo nulo', null, 'FORMA'],
    ['data que no es JSON', { message: { data: Buffer.from('no json').toString('base64'), messageId: 'm' } }, 'DATOS'],
    ['token ausente', mensajePubSub({ ...base, subscriptionNotification: { notificationType: 2 } }), 'TOKEN'],
    ['token corto', mensajePubSub({ ...base, subscriptionNotification: { notificationType: 2, purchaseToken: 'x' } }), 'TOKEN'],
    ['sku ausente', mensajePubSub({ ...base, oneTimeProductNotification: { notificationType: 1, purchaseToken: 'tok-123456789' } }), 'TOKEN'],
  ]
  for (const [nombre, cuerpo, motivo] of malos) assert.deepEqual(interpretarMensaje(cuerpo, PAQUETE), { ok: false, motivo }, nombre)
})
