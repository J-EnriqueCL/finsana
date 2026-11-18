import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createHash, createVerify } from 'node:crypto'
import { huellaDeToken, idOfuscado, uidValido } from '../supabase/functions/_compartido/identificador.ts'
import { ClienteGoogle, ErrorDeGoogle, firmarJwtDeServicio, mapearCompra, mapearSuscripcion } from '../supabase/functions/_compartido/google.ts'
import { PAQUETE, UID_A, parDeClaves } from './ayudas.ts'

const sha = (t: string) => createHash('sha256').update(t).digest('hex')

// ------------------------------------------------------------------------------------------------ identificadores
test('el identificador ofuscado es SHA-256("finsana-derecho-v1:" + UID) en 64 hexadecimales (contrato con la app)', async () => {
  const id = await idOfuscado(UID_A)
  assert.equal(id, sha(`finsana-derecho-v1:${UID_A}`))
  assert.match(id, /^[0-9a-f]{64}$/)
  assert.equal(id.length, 64) // el limite de Google para el identificador ofuscado
})

test('el identificador es determinista, distinto por cuenta y no contiene el UID', async () => {
  const a = await idOfuscado(UID_A)
  assert.equal(a, await idOfuscado(UID_A))
  assert.notEqual(a, await idOfuscado('bbbbbbbb-0000-4000-8000-000000000002'))
  assert.ok(!a.includes(UID_A.replaceAll('-', '')))
})

test('solo se ofusca un UID canonico: nunca un correo ni otro texto', async () => {
  for (const malo of ['ana@ejemplo.test', '', 'AAAAAAAA-0000-4000-8000-000000000001', 'no-es-uid', 'aaaaaaaa-0000-4000-8000-00000000000']) {
    await assert.rejects(idOfuscado(malo), /UID/)
    assert.equal(uidValido(malo), false)
  }
  assert.equal(uidValido(UID_A), true)
  assert.equal(uidValido(null), false)
})

test('la huella del token es otra funcion distinta de la del identificador y rechaza tokens absurdos', async () => {
  const t = 'token-de-compra-de-ejemplo-123456'
  const h = await huellaDeToken(t)
  assert.equal(h, sha(`finsana-compra-v1:${t}`))
  assert.notEqual(h, sha(t))
  for (const malo of ['', 'corto', 'x'.repeat(5000)]) await assert.rejects(huellaDeToken(malo))
})

// ------------------------------------------------------------------------------------------------ mapeo de Google
const susc = (estado: string, lineas: unknown[] = [{ productId: 'suscripcion_anual', expiryTime: '2027-01-01T00:00:00Z' }], cuenta = 'ofuscada') => ({
  subscriptionState: estado, lineItems: lineas, externalAccountIdentifiers: { obfuscatedExternalAccountId: cuenta },
})

test('cada estado de suscripcion de Google se traduce al del derecho', () => {
  const tabla: Array<[string, string | null]> = [
    ['SUBSCRIPTION_STATE_ACTIVE', 'ACTIVA'], ['SUBSCRIPTION_STATE_CANCELED', 'CANCELADA'], ['SUBSCRIPTION_STATE_IN_GRACE_PERIOD', 'EN_GRACIA_DE_PAGO'],
    ['SUBSCRIPTION_STATE_ON_HOLD', 'EN_RETENCION'], ['SUBSCRIPTION_STATE_PAUSED', 'PAUSADA'], ['SUBSCRIPTION_STATE_EXPIRED', 'VENCIDA'],
    ['SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED', 'VENCIDA'], ['SUBSCRIPTION_STATE_PENDING', null],
  ]
  for (const [g, esperado] of tabla) assert.equal(mapearSuscripcion(susc(g)).estado, esperado, g)
})

test('un estado desconocido NUNCA concede: se trata como vencido', () => {
  assert.equal(mapearSuscripcion(susc('SUBSCRIPTION_STATE_NUEVO_DE_GOOGLE')).estado, 'VENCIDA')
  assert.equal(mapearSuscripcion({}).estado, 'VENCIDA')
  assert.equal(mapearSuscripcion(null).estado, 'VENCIDA')
})

test('la compra pendiente no concede ni se guarda', () => {
  const r = mapearSuscripcion(susc('SUBSCRIPTION_STATE_PENDING'))
  assert.deepEqual([r.pendiente, r.estado, r.vigenteHasta], [true, null, null])
})

test('el vencimiento es el mayor de las lineas del producto pedido', () => {
  const r = mapearSuscripcion(susc('SUBSCRIPTION_STATE_ACTIVE', [
    { productId: 'otra', expiryTime: '2030-01-01T00:00:00Z' },
    { productId: 'suscripcion_anual', expiryTime: '2027-01-01T00:00:00Z' },
    { productId: 'suscripcion_anual', expiryTime: '2027-06-01T00:00:00Z' },
  ]), 'suscripcion_anual')
  assert.equal(r.vigenteHasta, '2027-06-01T00:00:00.000Z')
})

test('sin vencimiento valido no hay nada que conceder', () => {
  for (const lineas of [[], [{ productId: 'suscripcion_anual' }], [{ productId: 'suscripcion_anual', expiryTime: 'ayer' }]]) {
    const r = mapearSuscripcion(susc('SUBSCRIPTION_STATE_ACTIVE', lineas))
    assert.equal(r.estado, 'VENCIDA')
    assert.equal(r.vigenteHasta, new Date(0).toISOString())
  }
})

test('el identificador de cuenta de Google se lee de donde Google lo informa, y falta si no viene', () => {
  assert.equal(mapearSuscripcion(susc('SUBSCRIPTION_STATE_ACTIVE', undefined, 'abc')).cuentaOfuscada, 'abc')
  assert.equal(mapearSuscripcion({ subscriptionState: 'SUBSCRIPTION_STATE_ACTIVE', lineItems: [] }).cuentaOfuscada, null)
  assert.equal(mapearCompra({ purchaseState: 0, purchaseTimeMillis: '1700000000000', obfuscatedExternalAccountId: 'abc' }).cuentaOfuscada, 'abc')
})

test('compra unica: 0 comprada, 1 cancelada, 2 pendiente; cualquier otra cosa no concede', () => {
  const c = (purchaseState: unknown, ms: unknown = '1700000000000') => mapearCompra({ purchaseState, purchaseTimeMillis: ms })
  assert.equal(c(0).estado, 'COMPRADA')
  assert.equal(c(0).compradaEn, new Date(1700000000000).toISOString())
  assert.equal(c(1).estado, 'CANCELADA')
  assert.equal(c(2).estado, 'PENDIENTE')
  assert.equal(c(7).estado, 'CANCELADA')
  assert.equal(c(undefined).estado, 'CANCELADA')
  assert.equal(c(0, '0').estado, 'CANCELADA') // comprada sin fecha valida: no concede
  assert.equal(c(0, 'x').estado, 'CANCELADA')
})

// ------------------------------------------------------------------------------------------------ cliente y cuenta de servicio
test('el JWT de la cuenta de servicio se firma con RS256, con el alcance de Play y con la clave privada correcta', async () => {
  const k = parDeClaves()
  const jwt = await firmarJwtDeServicio({ client_email: 'servicio@proyecto.iam.gserviceaccount.com', private_key: k.pem }, 1_000)
  const [a, b, c] = jwt.split('.')
  assert.equal(JSON.parse(Buffer.from(a, 'base64url').toString()).alg, 'RS256')
  const carga = JSON.parse(Buffer.from(b, 'base64url').toString())
  assert.equal(carga.iss, 'servicio@proyecto.iam.gserviceaccount.com')
  assert.equal(carga.scope, 'https://www.googleapis.com/auth/androidpublisher')
  assert.equal(carga.aud, 'https://oauth2.googleapis.com/token')
  assert.equal(carga.exp - carga.iat, 3600)
  assert.ok(createVerify('RSA-SHA256').update(`${a}.${b}`).verify(k.publicKey, Buffer.from(c, 'base64url')))
})

function fetchSimulado(k: ReturnType<typeof parDeClaves>, respuestas: Record<string, { status: number; cuerpo: unknown }>, bitacora: string[]) {
  return async (url: string, init?: { method?: string; headers?: Record<string, string>; body?: string }) => {
    bitacora.push(`${init?.method ?? 'GET'} ${url.replace(/tokens\/.*/, 'tokens/…')}`)
    if (url === 'https://oauth2.googleapis.com/token') {
      const asercion = decodeURIComponent(init!.body!.split('assertion=')[1])
      const [a, b, c] = asercion.split('.')
      assert.ok(createVerify('RSA-SHA256').update(`${a}.${b}`).verify(k.publicKey, Buffer.from(c, 'base64url')), 'el servidor de Google debe poder verificar la firma')
      return { ok: true, status: 200, json: async () => ({ access_token: 'acceso-de-google', expires_in: 3600 }) }
    }
    assert.equal(init?.headers?.Authorization, 'Bearer acceso-de-google')
    const r = Object.entries(respuestas).find(([clave]) => url.includes(clave))?.[1] ?? { status: 404, cuerpo: {} }
    return { ok: r.status >= 200 && r.status < 300, status: r.status, json: async () => r.cuerpo }
  }
}

test('el cliente pide el token una vez, lo reutiliza y consulta las URL correctas de androidpublisher v3', async () => {
  const k = parDeClaves()
  const bitacora: string[] = []
  const f = fetchSimulado(k, {
    'subscriptionsv2': { status: 200, cuerpo: susc('SUBSCRIPTION_STATE_ACTIVE') },
    'purchases/products': { status: 200, cuerpo: { purchaseState: 0, purchaseTimeMillis: '1700000000000' } },
  }, bitacora)
  const g = new ClienteGoogle({ client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }, PAQUETE, f, () => 1_000_000)
  assert.equal((await g.suscripcion('tok-123456789', 'suscripcion_anual')).estado, 'ACTIVA')
  assert.equal((await g.compra('compra_inicial_12m', 'tok-123456789')).estado, 'COMPRADA')
  assert.equal(bitacora.filter((x) => x.startsWith('POST https://oauth2')).length, 1, 'un solo intercambio de token')
  assert.ok(bitacora.includes(`GET https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PAQUETE}/purchases/subscriptionsv2/tokens/…`))
  assert.ok(bitacora.includes(`GET https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PAQUETE}/purchases/products/compra_inicial_12m/tokens/…`))
})

test('un token que Google no conoce es COMPRA_NO_ENCONTRADA; un fallo de Google es GOOGLE_NO_DISPONIBLE; sin autenticacion, GOOGLE_AUTENTICACION', async () => {
  const k = parDeClaves()
  const cuenta = { client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }
  for (const [estado, codigo] of [[404, 'COMPRA_NO_ENCONTRADA'], [410, 'COMPRA_NO_ENCONTRADA'], [400, 'COMPRA_NO_ENCONTRADA'], [500, 'GOOGLE_NO_DISPONIBLE'], [429, 'GOOGLE_NO_DISPONIBLE']] as const) {
    const g = new ClienteGoogle(cuenta, PAQUETE, fetchSimulado(k, { subscriptionsv2: { status: estado, cuerpo: {} } }, []), () => 1)
    await assert.rejects(g.suscripcion('tok-123456789'), (e: unknown) => e instanceof ErrorDeGoogle && e.codigo === codigo)
  }
  const sinAuth = new ClienteGoogle(cuenta, PAQUETE, async () => ({ ok: false, status: 401, json: async () => ({}) }), () => 1)
  await assert.rejects(sinAuth.suscripcion('tok-123456789'), (e: unknown) => e instanceof ErrorDeGoogle && e.codigo === 'GOOGLE_AUTENTICACION')
})

test('el token de acceso de Google se renueva al caducar', async () => {
  const k = parDeClaves()
  const bitacora: string[] = []
  let reloj = 0
  const g = new ClienteGoogle({ client_email: 'x@y.iam.gserviceaccount.com', private_key: k.pem }, PAQUETE, fetchSimulado(k, { subscriptionsv2: { status: 200, cuerpo: susc('SUBSCRIPTION_STATE_ACTIVE') } }, bitacora), () => reloj)
  await g.suscripcion('tok-123456789')
  reloj = 3_600_000 // pasada la hora
  await g.suscripcion('tok-123456789')
  assert.equal(bitacora.filter((x) => x.startsWith('POST https://oauth2')).length, 2)
})

test('vectores compartidos con la app (IdentificadorDeCuentaTest en Kotlin)', async () => {
  assert.equal(await idOfuscado('aaaaaaaa-0000-4000-8000-000000000001'), 'be9feafc13828264f7fd12c7c12a407e7a1fa2279d186073263b262778d0912d')
  assert.equal(await idOfuscado('cccccccc-0000-4000-8000-0000000000a1'), '23274f42794f6b279f0680ae050d4cb259849ed1320201364353433844ec45a5')
  assert.equal(await huellaDeToken('token-compra-inicial-0001'), '798e1fece8d1d8c40a9bf14d12e42ca1f3a8d5d81143a019d96fe95c2a20e3eb')
})
