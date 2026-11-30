import { test } from 'node:test'
import assert from 'node:assert/strict'
import { TIEMPO_LIMITE_SESION_MS, uidDeLaSesion } from '../supabase/functions/_compartido/sesion.ts'
import type { FetchSesion } from '../supabase/functions/_compartido/sesion.ts'
import { UID_A } from './ayudas.ts'

// La validacion de sesion con un `fetch` FALSO. Los valores (URL, claves, tokens) son SIMULADOS. NO se probo contra un GoTrue real: ver el encabezado de sesion.ts.

const URL_BASE = 'http://kong:8000'
const CLAVE = 'clave-publica-falsa'
const JWT = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ4In0.firma-falsa-123'
const req = (autorizacion?: string) => new Request('https://ejemplo.invalid/f', { method: 'POST', headers: autorizacion === undefined ? {} : { Authorization: autorizacion } })
const ok = (cuerpo: unknown, estado = 200): FetchSesion => async () => ({ ok: estado >= 200 && estado < 300, status: estado, json: async () => cuerpo })
const con = (fetch: FetchSesion, extra: object = {}) => ({ urlBase: URL_BASE, claveApi: CLAVE, fetch, ...extra })

test('una sesion valida devuelve solo el id', async () => {
  assert.equal(await uidDeLaSesion(req(`Bearer ${JWT}`), con(ok({ id: UID_A, email: 'persona@ejemplo.com', phone: '123' }))), UID_A)
})

test('la peticion a GoTrue: URL, metodo y cabeceras', async () => {
  let visto: any
  const f: FetchSesion = async (url, init) => { visto = { url, init }; return { ok: true, status: 200, json: async () => ({ id: UID_A }) } }
  await uidDeLaSesion(req(`Bearer ${JWT}`), con(f))
  assert.equal(visto.url, 'http://kong:8000/auth/v1/user')
  assert.equal(visto.init.method, 'GET')
  assert.deepEqual(visto.init.headers, { apikey: CLAVE, Authorization: `Bearer ${JWT}` })
  assert.ok(visto.init.signal instanceof AbortSignal)
})

test('la barra final de la URL base no duplica la ruta', async () => {
  let url = ''
  const f: FetchSesion = async (u) => { url = u; return { ok: true, status: 200, json: async () => ({ id: UID_A }) } }
  await uidDeLaSesion(req(`Bearer ${JWT}`), { urlBase: 'https://proyecto.ejemplo.invalid//', claveApi: CLAVE, fetch: f })
  assert.equal(url, 'https://proyecto.ejemplo.invalid/auth/v1/user')
})

test('cabecera ausente o mal formada: null y GoTrue ni se consulta', async () => {
  let llamadas = 0
  const f: FetchSesion = async () => { llamadas++; return { ok: true, status: 200, json: async () => ({ id: UID_A }) } }
  for (const c of [undefined, '', 'Bearer', 'Bearer ', 'bearer abc', `Basic ${JWT}`, `Bearer ${JWT} extra`, 'Bearer a b', 'Bearer ñandú', `Bearer ${'a'.repeat(4097)}`, 'Bearer a;b', 'Bearer a"b']) {
    assert.equal(await uidDeLaSesion(req(c), con(f)), null, String(c))
  }
  assert.equal(llamadas, 0)
})

test('GoTrue rechaza la sesion (400, 401, 403, 404): null', async () => {
  for (const estado of [400, 401, 403, 404]) {
    assert.equal(await uidDeLaSesion(req(`Bearer ${JWT}`), con(ok({ msg: 'invalid JWT' }, estado))), null, String(estado))
  }
})

test('si GoTrue falla (5xx, 429, 408) NO es una sesion invalida: lanza un error de codigo fijo', async () => {
  for (const estado of [408, 429, 500, 502, 503]) {
    await assert.rejects(uidDeLaSesion(req(`Bearer ${JWT}`), con(ok({}, estado))), (e: Error) => e.message === 'SESION_NO_DISPONIBLE', String(estado))
  }
})

test('red caida: lanza SESION_NO_DISPONIBLE sin repetir el token ni la clave', async () => {
  const f: FetchSesion = async () => { throw new TypeError(`fetch failed ${JWT} ${CLAVE}`) }
  await assert.rejects(uidDeLaSesion(req(`Bearer ${JWT}`), con(f)), (e: Error) => {
    assert.equal(e.message, 'SESION_NO_DISPONIBLE')
    assert.ok(!(e.stack ?? '').includes(JWT) && !(e.stack ?? '').includes(CLAVE))
    return true
  })
})

test('tiempo agotado: lanza SESION_NO_DISPONIBLE', async () => {
  const f: FetchSesion = (_u, init) => new Promise((_ok, rechazar) => init.signal.addEventListener('abort', () => rechazar(new DOMException('abortado', 'AbortError'))))
  const t0 = Date.now()
  await assert.rejects(uidDeLaSesion(req(`Bearer ${JWT}`), con(f, { tiempoMs: 30 })), (e: Error) => e.message === 'SESION_NO_DISPONIBLE')
  assert.ok(Date.now() - t0 < 2000)
  assert.equal(TIEMPO_LIMITE_SESION_MS, 5000)
})

test('respuesta 200 sin id valido o ilegible: null', async () => {
  for (const cuerpo of [{}, { id: 5 }, { id: null }, { id: 'persona@ejemplo.com' }, { id: UID_A.toUpperCase() }, { id: ` ${UID_A}` }, null, 'texto', [], [UID_A]]) {
    assert.equal(await uidDeLaSesion(req(`Bearer ${JWT}`), con(ok(cuerpo))), null, JSON.stringify(cuerpo))
  }
  const ilegible: FetchSesion = async () => ({ ok: true, status: 200, json: async () => { throw new SyntaxError('no es json') } })
  assert.equal(await uidDeLaSesion(req(`Bearer ${JWT}`), con(ilegible)), null)
})

test('solo se usa el id: el correo y lo demas de la respuesta no salen', async () => {
  const r = await uidDeLaSesion(req(`Bearer ${JWT}`), con(ok({ id: UID_A, email: 'persona@ejemplo.com', user_metadata: { nombre: 'Persona' } })))
  assert.equal(typeof r, 'string')
  assert.ok(!JSON.stringify(r).includes('persona@ejemplo.com'))
})

test('la clave enviada es la que se inyecta, no una fija', async () => {
  const vistas: string[] = []
  const f: FetchSesion = async (_u, i) => { vistas.push(i.headers.apikey); return { ok: true, status: 200, json: async () => ({ id: UID_A }) } }
  await uidDeLaSesion(req(`Bearer ${JWT}`), { urlBase: URL_BASE, claveApi: 'uno', fetch: f })
  await uidDeLaSesion(req(`Bearer ${JWT}`), { urlBase: URL_BASE, claveApi: 'dos', fetch: f })
  assert.deepEqual(vistas, ['uno', 'dos'])
})
