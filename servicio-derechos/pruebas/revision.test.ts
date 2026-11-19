import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createVerify } from 'node:crypto'
import { ClienteGoogle, ErrorDeGoogle, mapearPedido } from '../supabase/functions/_compartido/google.ts'
import { preferenciaDeRevision } from '../supabase/functions/_compartido/entorno.ts'
import { idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { interpretarMensaje } from '../supabase/functions/_compartido/rtdn.ts'
import { REVISION_MINIMA_MS, aplicarNotificacion, consultarDerecho, verificarCompra } from '../supabase/functions/_compartido/servicio.ts'
import type { Derecho } from '../supabase/functions/_compartido/servicio.ts'
import { GoogleSimulado, PAQUETE, PRODUCTOS, RepoMemoria, UID_A, UID_B, dependencias, mensajePubSub, parDeClaves } from './ayudas.ts'

// Contracargos y reembolsos (docs/preparacion-publicacion.md §5): mientras Google revisa un contracargo la cuenta NO concede derecho; solo se libera si Google
// confirma que la compra sigue valida; un reembolso confirmado termina el derecho. Nada de esto toca datos financieros: el servicio no los tiene.

const TOKEN_C = 'token-compra-inicial-0001'
const TOKEN_S = 'token-suscripcion-0002'
const AHORA = new Date('2026-11-18T12:00:00.000Z')
const PEDIDO = 'GPA.1234-5678-9012-34567'
const TOKEN_REVISION = 'token-de-revision-0001'
const base = { version: '1.0', packageName: PAQUETE, eventTimeMillis: '1' }

async function escenario(ahora = AHORA) {
  const repo = new RepoMemoria()
  const google = new GoogleSimulado()
  const idA = await idOfuscado(UID_A)
  google.compras.set(TOKEN_C, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: idA })
  google.suscripciones.set(TOKEN_S, { estado: 'ACTIVA', vigenteHasta: '2027-11-01T00:00:00.000Z', cuentaOfuscada: idA, pendiente: false })
  let reloj = ahora
  const deps = { ...dependencias(repo, google), ahora: () => reloj }
  return { repo, google, idA, deps, avanzar: (ms: number) => { reloj = new Date(reloj.getTime() + ms) } }
}

/** El aviso de Google de un contracargo pendiente de revision (sin token de compra: trae la cuenta ofuscada y el pedido). */
const aviso = (idA: string, extra: Record<string, unknown> = {}, id = 'm-rev-1') =>
  interpretarMensaje(
    mensajePubSub({ ...base, pendingRefundReviewNotification: { version: '1.0', pendingRefundToken: TOKEN_REVISION, orderId: PEDIDO, refundReason: 7, obfuscatedAccountId: idA, ...extra } }, id),
    PAQUETE,
  )

async function conCompra() {
  const e = await escenario()
  await verificarCompra({ uid: UID_A, tokenDeCompra: TOKEN_C, tipo: 'COMPRA_INICIAL', producto: PRODUCTOS.compraInicial }, e.deps)
  return e
}
const aplicarAviso = async (e: Awaited<ReturnType<typeof escenario>>, m = aviso(e.idA)) => {
  assert.ok(m.ok && m.notificacion.tipo === 'REVISION', 'el aviso debe interpretarse como revision')
  return aplicarNotificacion(m.notificacion, e.deps)
}

// ------------------------------------------------------------------------------------------------ el aviso
test('el aviso de contracargo trae la cuenta ofuscada, el pedido y el token para responder, y ningun token de compra', () => {
  const m = aviso('a'.repeat(64))
  assert.deepEqual(m, { ok: true, notificacion: { tipo: 'REVISION', idMensaje: 'm-rev-1', idOfuscado: 'a'.repeat(64), idDePedido: PEDIDO, tokenDeRevision: TOKEN_REVISION } })
})

test('solo el contracargo (motivo 7) y un aviso completo y bien formado afectan al derecho; todo lo demas se acusa sin efecto', () => {
  const ignorada = { ok: true, notificacion: { tipo: 'IGNORADA', idMensaje: 'm-rev-1' } }
  assert.deepEqual(aviso('a'.repeat(64), { refundReason: 1 }), ignorada)
  assert.deepEqual(aviso('a'.repeat(64), { refundReason: 'siete' }), ignorada)
  assert.deepEqual(aviso('no-es-un-identificador'), ignorada)
  assert.deepEqual(aviso('A'.repeat(64)), ignorada, 'el identificador son 64 hexadecimales en minuscula')
  assert.deepEqual(aviso(undefined as unknown as string), ignorada)
  assert.deepEqual(aviso('a'.repeat(64), { orderId: undefined }), ignorada)
  assert.deepEqual(aviso('a'.repeat(64), { orderId: 'GPA 1; drop table' }), ignorada, 'un pedido solo puede llevar letras, cifras y . _ -')
  assert.deepEqual(aviso('a'.repeat(64), { orderId: 'x'.repeat(101) }), ignorada)
  assert.deepEqual(aviso('a'.repeat(64), { pendingRefundToken: undefined }), ignorada)
  assert.deepEqual(aviso('a'.repeat(64), { pendingRefundToken: 'x'.repeat(3000) }), ignorada)
})

test('un aviso de otra aplicacion se rechaza, tambien el de contracargo', () => {
  const r = interpretarMensaje(mensajePubSub({ ...base, packageName: 'com.otra.app', pendingRefundReviewNotification: { pendingRefundToken: 'x', orderId: PEDIDO, refundReason: 7, obfuscatedAccountId: 'a'.repeat(64) } }), PAQUETE)
  assert.deepEqual(r, { ok: false, motivo: 'PAQUETE' })
})

test('una compra anulada trae el pedido si es valido, y nada si no lo es', () => {
  const v = (orderId: unknown) => interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: 'tok-123456789', orderId, productType: 2, refundType: 1 } }), PAQUETE)
  assert.equal((v(PEDIDO) as any).notificacion.idDePedido, PEDIDO)
  assert.equal((v('con espacios') as any).notificacion.idDePedido, null)
  assert.equal((v(undefined) as any).notificacion.idDePedido, null)
})

// ------------------------------------------------------------------------------------------------ pasa a revision
test('un contracargo pendiente suspende el derecho de inmediato, guarda el pedido y le responde a Google', async () => {
  const e = await conCompra()
  assert.equal(await aplicarAviso(e), 'PROCESADA')
  const d = e.repo.derechos.get(e.idA)!
  assert.deepEqual(d.pedidosEnRevision, [PEDIDO])
  assert.equal(d.enRevisionDesde, AHORA.toISOString())
  assert.equal((await consultarDerecho(UID_A, e.deps)).enRevision, true, 'la app se entera: en revision')
  assert.deepEqual(e.google.respuestasDeRevision, [{ idDePedido: PEDIDO, tokenDeRevision: TOKEN_REVISION, preferencia: 'NEUTRAL' }])
  assert.equal(e.repo.compras.size, 1, 'no se pierde ninguna compra ni se borra nada')
})

test('la preferencia que se le sugiere a Google es la configurada, y solo una de las tres que acepta', async () => {
  const e = await conCompra()
  e.deps.preferenciaDeRevision = 'DECLINE'
  await aplicarAviso(e)
  assert.equal(e.google.respuestasDeRevision[0].preferencia, 'DECLINE')
  assert.equal(preferenciaDeRevision('APPROVE'), 'APPROVE')
  assert.equal(preferenciaDeRevision('DECLINE'), 'DECLINE')
  for (const raro of [undefined, '', 'neutral', 'REFUND_PREFERENCE_UNSPECIFIED', 'cualquiera']) assert.equal(preferenciaDeRevision(raro), 'NEUTRAL')
})

test('si responderle a Google falla, la suspension ya esta guardada y el reintento no la duplica ni reinicia su fecha', async () => {
  const e = await conCompra()
  e.google.falloAlResponder = true
  await assert.rejects(aplicarAviso(e))
  const primero = e.repo.derechos.get(e.idA)!
  assert.deepEqual(primero.pedidosEnRevision, [PEDIDO], 'el derecho ya quedo suspendido')
  assert.ok(!e.repo.mensajes.has('m-rev-1'), 'el mensaje se olvida para que Pub/Sub reintente')
  e.avanzar(3_600_000)
  e.google.falloAlResponder = false
  assert.equal(await aplicarAviso(e), 'PROCESADA')
  const d = e.repo.derechos.get(e.idA)!
  assert.deepEqual(d.pedidosEnRevision, [PEDIDO])
  assert.equal(d.enRevisionDesde, primero.enRevisionDesde, 'la fecha de inicio es la primera')
  assert.equal(e.google.respuestasDeRevision.length, 1)
})

test('el mismo mensaje no se procesa dos veces', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  assert.equal(await aplicarAviso(e), 'DUPLICADA')
  assert.equal(e.google.respuestasDeRevision.length, 1)
})

test('un aviso de una cuenta que no existe no guarda nada ni le responde a Google', async () => {
  const e = await escenario()
  assert.equal(await aplicarAviso(e, aviso(await idOfuscado(UID_B))), 'SIN_CUENTA')
  assert.equal(e.repo.derechos.size, 0)
  assert.equal(e.google.respuestasDeRevision.length, 0)
})

test('dos contracargos distintos quedan los dos en revision, y el limite de pedidos protege la base', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  await aplicarAviso(e, aviso(e.idA, { orderId: 'GPA.0000-0000-0000-00002' }, 'm-rev-2'))
  assert.deepEqual(e.repo.derechos.get(e.idA)!.pedidosEnRevision, [PEDIDO, 'GPA.0000-0000-0000-00002'])
  for (let i = 0; i < 15; i++) await aplicarAviso(e, aviso(e.idA, { orderId: `GPA.${i}` }, `m-x-${i}`))
  assert.equal(e.repo.derechos.get(e.idA)!.pedidosEnRevision.length, 10)
})

test('verificar o restaurar una compra mientras hay revision NO la levanta', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  const r = await verificarCompra({ uid: UID_A, tokenDeCompra: TOKEN_C, tipo: 'COMPRA_INICIAL', producto: PRODUCTOS.compraInicial }, e.deps)
  assert.ok(!r.pendiente)
  assert.equal(r.derecho.enRevision, true)
  assert.deepEqual(e.repo.derechos.get(e.idA)!.pedidosEnRevision, [PEDIDO])
})

// ------------------------------------------------------------------------------------------------ se resuelve (solo si Google lo confirma)
const conPedido = async (estado: string, productos: string[] = [PRODUCTOS.compraInicial]) => {
  const e = await conCompra()
  await aplicarAviso(e)
  e.google.pedidos.set(PEDIDO, { estado, productos } as never)
  return e
}

test('Google dice «procesado» pero es demasiado pronto: sigue en revision', async () => {
  const e = await conPedido('PROCESADO')
  e.avanzar(REVISION_MINIMA_MS - 1000)
  assert.equal((await consultarDerecho(UID_A, e.deps)).enRevision, true)
  assert.deepEqual(e.repo.derechos.get(e.idA)!.pedidosEnRevision, [PEDIDO])
})

test('Google confirma «procesado» pasado el minimo: la revision termina y la compra sigue siendo valida', async () => {
  const e = await conPedido('PROCESADO')
  e.avanzar(REVISION_MINIMA_MS)
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.enRevision, false)
  assert.equal(r.compraInicial?.reembolsada, false)
  const d = e.repo.derechos.get(e.idA)!
  assert.deepEqual(d.pedidosEnRevision, [])
  assert.equal(d.enRevisionDesde, null)
})

test('sin confirmacion de Google nunca se libera: pedido pendiente de reembolso, pendiente, estado nuevo, error o pedido que Google no conoce', async () => {
  for (const estado of ['PENDIENTE_DE_REEMBOLSO', 'PENDIENTE', 'DESCONOCIDO']) {
    const e = await conPedido(estado)
    e.avanzar(30 * REVISION_MINIMA_MS)
    assert.equal((await consultarDerecho(UID_A, e.deps)).enRevision, true, estado)
  }
  const falla = await conPedido('PROCESADO')
  falla.google.pedidos.set(PEDIDO, new ErrorDeGoogle(503, 'GOOGLE_NO_DISPONIBLE'))
  falla.avanzar(30 * REVISION_MINIMA_MS)
  assert.equal((await consultarDerecho(UID_A, falla.deps)).enRevision, true, 'un fallo de Google no libera ni rompe la consulta')
  const desconocido = await conPedido('PROCESADO')
  desconocido.google.pedidos.delete(PEDIDO)
  desconocido.avanzar(30 * REVISION_MINIMA_MS)
  assert.equal((await consultarDerecho(UID_A, desconocido.deps)).enRevision, true)
})

test('Google reembolso el pedido: la compra inicial deja de dar derecho y la revision termina', async () => {
  const e = await conPedido('REEMBOLSADO', [PRODUCTOS.compraInicial])
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.enRevision, false)
  assert.equal(r.compraInicial?.reembolsada, true)
  assert.deepEqual(e.repo.derechos.get(e.idA)!.pedidosEnRevision, [])
})

test('un reembolso parcial o un pedido cancelado tambien terminan el derecho de esa fuente', async () => {
  for (const estado of ['REEMBOLSO_PARCIAL', 'CANCELADO']) {
    const e = await conPedido(estado)
    assert.equal((await consultarDerecho(UID_A, e.deps)).compraInicial?.reembolsada, true, estado)
  }
})

test('si el pedido reembolsado es el de la suscripcion, la suscripcion queda REEMBOLSADA y la compra inicial no se toca', async () => {
  const e = await escenario()
  await verificarCompra({ uid: UID_A, tokenDeCompra: TOKEN_C, tipo: 'COMPRA_INICIAL', producto: PRODUCTOS.compraInicial }, e.deps)
  await verificarCompra({ uid: UID_A, tokenDeCompra: TOKEN_S, tipo: 'SUSCRIPCION', producto: PRODUCTOS.suscripcion }, e.deps)
  await aplicarAviso(e)
  e.google.pedidos.set(PEDIDO, { estado: 'REEMBOLSADO', productos: [PRODUCTOS.suscripcion] })
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.suscripcion?.estado, 'REEMBOLSADA')
  assert.equal(r.compraInicial?.reembolsada, false)
  assert.equal(r.enRevision, false)
})

test('un pedido reembolsado de un producto que no es de FinSana no se atribuye a ninguna fuente: sigue en revision', async () => {
  const e = await conPedido('REEMBOLSADO', ['otro_producto'])
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.enRevision, true)
  assert.equal(r.compraInicial?.reembolsada, false)
})

test('con dos pedidos en revision, uno se libera y el otro sigue: la cuenta sigue sin conceder', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  await aplicarAviso(e, aviso(e.idA, { orderId: 'GPA.otro' }, 'm-rev-2'))
  e.google.pedidos.set(PEDIDO, { estado: 'PROCESADO', productos: [PRODUCTOS.compraInicial] })
  e.google.pedidos.set('GPA.otro', { estado: 'PENDIENTE_DE_REEMBOLSO', productos: [PRODUCTOS.compraInicial] })
  e.avanzar(REVISION_MINIMA_MS)
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.enRevision, true)
  assert.deepEqual(e.repo.derechos.get(e.idA)!.pedidosEnRevision, ['GPA.otro'])
  assert.ok(e.repo.derechos.get(e.idA)!.enRevisionDesde, 'la fecha de inicio se conserva mientras quede alguno')
})

test('consultar sin revision no le pregunta nada a Google', async () => {
  const e = await conCompra()
  const n = e.google.llamadas.length
  await consultarDerecho(UID_A, e.deps)
  assert.equal(e.google.llamadas.length, n)
})

// ------------------------------------------------------------------------------------------------ anulada y reembolsada
test('el aviso de compra anulada del mismo pedido da por resuelta la revision y la compra deja de dar derecho', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  const anulada = interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: TOKEN_C, orderId: PEDIDO, productType: 2, refundType: 1 } }, 'm-void-1'), PAQUETE)
  assert.ok(anulada.ok)
  assert.equal(await aplicarNotificacion(anulada.notificacion, e.deps), 'PROCESADA')
  const d = e.repo.derechos.get(e.idA)!
  assert.equal(d.compraReembolsada, true)
  assert.deepEqual(d.pedidosEnRevision, [])
  assert.equal(d.enRevisionDesde, null)
})

test('una compra anulada de OTRO pedido no levanta la revision de este', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  const anulada = interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: TOKEN_C, orderId: 'GPA.ajeno', productType: 2, refundType: 1 } }, 'm-void-2'), PAQUETE)
  assert.ok(anulada.ok)
  await aplicarNotificacion(anulada.notificacion, e.deps)
  const d = e.repo.derechos.get(e.idA)!
  assert.equal(d.compraReembolsada, true)
  assert.deepEqual(d.pedidosEnRevision, [PEDIDO])
})

test('un reembolso confirmado por Google se refleja de inmediato en la siguiente consulta, sin esperar nada', async () => {
  const e = await conCompra()
  const anulada = interpretarMensaje(mensajePubSub({ ...base, voidedPurchaseNotification: { purchaseToken: TOKEN_C, orderId: PEDIDO, productType: 2, refundType: 1 } }, 'm-void-3'), PAQUETE)
  assert.ok(anulada.ok)
  await aplicarNotificacion(anulada.notificacion, e.deps)
  const r = await consultarDerecho(UID_A, e.deps)
  assert.equal(r.compraInicial?.reembolsada, true)
  assert.equal(r.ultimaConfirmacion, AHORA.toISOString(), 'la consulta es una confirmacion de ahora: no hay gracia que valga')
})

// ------------------------------------------------------------------------------------------------ Google: pedidos y respuesta
test('un pedido se traduce con sus productos, y un estado que no se conoce es DESCONOCIDO', () => {
  assert.deepEqual(mapearPedido({ state: 'PROCESSED', lineItems: [{ productId: 'a' }, { productId: 'b' }, {}] }), { estado: 'PROCESADO', productos: ['a', 'b'] })
  const todos: Record<string, string> = { PENDING_REFUND: 'PENDIENTE_DE_REEMBOLSO', REFUNDED: 'REEMBOLSADO', PARTIALLY_REFUNDED: 'REEMBOLSO_PARCIAL', CANCELED: 'CANCELADO', PENDING: 'PENDIENTE' }
  for (const [crudo, esperado] of Object.entries(todos)) assert.equal(mapearPedido({ state: crudo }).estado, esperado)
  for (const raro of [undefined, '', 'NUEVO_ESTADO', 'STATE_UNSPECIFIED']) assert.deepEqual(mapearPedido({ state: raro }), { estado: 'DESCONOCIDO', productos: [] })
  assert.deepEqual(mapearPedido(null), { estado: 'DESCONOCIDO', productos: [] })
})

function fetchDeGoogle(k: ReturnType<typeof parDeClaves>, pedido: unknown, bitacora: Array<{ metodo: string; url: string; cuerpo?: any; cabeceras?: Record<string, string> }>, estado = 200) {
  return async (url: string, init?: { method?: string; headers?: Record<string, string>; body?: string }) => {
    if (url === 'https://oauth2.googleapis.com/token') {
      const [a, b, c] = decodeURIComponent(init!.body!.split('assertion=')[1]).split('.')
      assert.ok(createVerify('RSA-SHA256').update(`${a}.${b}`).verify(k.publicKey, Buffer.from(c, 'base64url')))
      return { ok: true, status: 200, json: async () => ({ access_token: 'acceso-de-google', expires_in: 3600 }) }
    }
    bitacora.push({ metodo: init?.method ?? 'GET', url, cuerpo: init?.body ? JSON.parse(init.body) : undefined, cabeceras: init?.headers })
    return { ok: estado >= 200 && estado < 300, status: estado, json: async () => pedido }
  }
}

test('el cliente consulta el pedido por su identificador y responde la revision con el cuerpo que pide Google', async () => {
  const k = parDeClaves()
  const bitacora: Array<{ metodo: string; url: string; cuerpo?: any; cabeceras?: Record<string, string> }> = []
  const g = new ClienteGoogle({ client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }, PAQUETE, fetchDeGoogle(k, { state: 'PENDING_REFUND', lineItems: [{ productId: PRODUCTOS.compraInicial }] }, bitacora), () => 1_000_000)
  assert.deepEqual(await g.pedido(PEDIDO), { estado: 'PENDIENTE_DE_REEMBOLSO', productos: [PRODUCTOS.compraInicial] })
  await g.responderRevision({ idDePedido: PEDIDO, tokenDeRevision: TOKEN_REVISION, preferencia: 'NEUTRAL' })
  const base = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PAQUETE}`
  assert.equal(bitacora[0].metodo, 'GET')
  assert.equal(bitacora[0].url, `${base}/orders/${PEDIDO}`)
  assert.equal(bitacora[1].metodo, 'POST')
  assert.equal(bitacora[1].url, `${base}/orders/${PEDIDO}:reviewrefund`)
  assert.deepEqual(bitacora[1].cuerpo, { pendingRefundToken: TOKEN_REVISION, sampleContentProvided: true, refundPreference: 'NEUTRAL' })
  assert.equal(bitacora[1].cabeceras?.['Content-Type'], 'application/json')
  assert.equal(bitacora[1].cabeceras?.Authorization, 'Bearer acceso-de-google')
})

test('la respuesta a la revision no envia datos de la persona: ni correo, ni cuenta, ni uso, ni datos financieros', async () => {
  const k = parDeClaves()
  const bitacora: Array<{ metodo: string; url: string; cuerpo?: any }> = []
  const g = new ClienteGoogle({ client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }, PAQUETE, fetchDeGoogle(k, null, bitacora), () => 1_000_000)
  await g.responderRevision({ idDePedido: PEDIDO, tokenDeRevision: TOKEN_REVISION, preferencia: 'APPROVE' })
  assert.deepEqual(Object.keys(bitacora[0].cuerpo).sort(), ['pendingRefundToken', 'refundPreference', 'sampleContentProvided'])
})

test('un pedido que Google no conoce es COMPRA_NO_ENCONTRADA y un fallo suyo es GOOGLE_NO_DISPONIBLE; responder a la revision tambien falla en voz alta', async () => {
  const k = parDeClaves()
  const cuenta = { client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }
  const g404 = new ClienteGoogle(cuenta, PAQUETE, fetchDeGoogle(k, {}, [], 404), () => 1)
  await assert.rejects(g404.pedido(PEDIDO), (e: unknown) => e instanceof ErrorDeGoogle && e.codigo === 'COMPRA_NO_ENCONTRADA')
  const g500 = new ClienteGoogle(cuenta, PAQUETE, fetchDeGoogle(k, {}, [], 500), () => 1)
  await assert.rejects(g500.pedido(PEDIDO), (e: unknown) => e instanceof ErrorDeGoogle && e.codigo === 'GOOGLE_NO_DISPONIBLE')
  await assert.rejects(g500.responderRevision({ idDePedido: PEDIDO, tokenDeRevision: TOKEN_REVISION, preferencia: 'NEUTRAL' }), (e: unknown) => e instanceof ErrorDeGoogle)
})

test('el servicio sigue sin guardar token de compra ni correo: el derecho de una cuenta en revision solo lleva identificador, estado, fechas y pedidos', async () => {
  const e = await conCompra()
  await aplicarAviso(e)
  const d: Derecho = e.repo.derechos.get(e.idA)!
  assert.deepEqual(Object.keys(d).sort(), ['compraEn', 'compraReembolsada', 'enRevisionDesde', 'idOfuscado', 'pedidosEnRevision', 'suscripcionEstado', 'suscripcionHasta', 'ultimaConfirmacion'])
  const texto = JSON.stringify([...e.repo.derechos.values()]) + JSON.stringify([...e.repo.compras.keys()])
  assert.ok(!texto.includes(TOKEN_C) && !texto.includes(TOKEN_REVISION) && !texto.includes(UID_A))
})
