import { test } from 'node:test'
import assert from 'node:assert/strict'
import { MAXIMO_DE_TOKENS_DE_SALIDA, ProveedorGemini, TIEMPO_LIMITE_MS, leerUso } from '../supabase/functions/_compartido/gemini.ts'
import type { FetchGemini } from '../supabase/functions/_compartido/gemini.ts'
import { ErrorDeProveedor } from '../supabase/functions/_compartido/proveedor.ts'
import { ESQUEMA_DE_SALIDA, INSTRUCCIONES, VARIANTES_DE_PROMPT } from '../supabase/functions/_compartido/prompt.ts'
import { HERRAMIENTAS, PARAMETROS } from '../supabase/functions/_compartido/propuesta.ts'
import { PREGUNTA_OK, PROPUESTA_OK } from './ayudas.ts'

const CLAVE = 'CLAVE-FALSA-DE-PRUEBA-1234567890'
const RAZONAMIENTO = { thinkingBudget: 0 }
const MODELO = 'modelo-de-prueba-1.0'

const respuestaGemini = (texto: string, extra: object = {}) => JSON.stringify({ candidates: [{ content: { parts: [{ text: texto }] }, finishReason: 'STOP' }], ...extra })
const ok = (cuerpo: string) => async () => ({ ok: true, status: 200, text: async () => cuerpo })

function proveedor(fetch: FetchGemini, tiempoMs?: number) {
  return new ProveedorGemini({ clave: CLAVE, modelo: MODELO, razonamiento: RAZONAMIENTO, fetch, tiempoMs })
}

async function fallo(p: ProveedorGemini) {
  try {
    await p.proponer(PREGUNTA_OK)
  } catch (e) {
    assert.ok(e instanceof ErrorDeProveedor, 'se esperaba ErrorDeProveedor')
    // El error nunca lleva la clave, la pregunta ni la respuesta.
    const texto = `${e.message} ${e.name} ${JSON.stringify(e)} ${e.stack ?? ''}`
    assert.ok(!texto.includes(CLAVE))
    assert.ok(!texto.includes('Puedo gastar'))
    return e.tipo
  }
  assert.fail('se esperaba un error')
}

test('la peticion: URL, clave en cabecera y cuerpo', async () => {
  let url = ''
  let init: any
  const p = proveedor(async (u, i) => {
    url = u
    init = i
    return { ok: true, status: 200, text: async () => respuestaGemini(JSON.stringify(PROPUESTA_OK)) }
  })
  assert.deepEqual((await p.proponer(PREGUNTA_OK)).propuesta, PROPUESTA_OK)

  assert.equal(url, `https://generativelanguage.googleapis.com/v1beta/models/${MODELO}:generateContent`)
  assert.ok(!url.includes('key='), 'la clave no va en la URL')
  assert.equal(init.method, 'POST')
  assert.equal(init.headers['x-goog-api-key'], CLAVE)
  assert.equal(init.headers['Content-Type'], 'application/json')
  assert.ok(!init.body.includes(CLAVE), 'la clave no va en el cuerpo')

  const cuerpo = JSON.parse(init.body)
  assert.equal(cuerpo.contents[0].role, 'user')
  assert.equal(cuerpo.contents[0].parts[0].text, PREGUNTA_OK)
  assert.equal(cuerpo.systemInstruction.parts[0].text, INSTRUCCIONES)
  assert.equal(cuerpo.generationConfig.temperature, 0)
  assert.equal(cuerpo.generationConfig.maxOutputTokens, MAXIMO_DE_TOKENS_DE_SALIDA)
  assert.equal(cuerpo.generationConfig.responseMimeType, 'application/json')
  assert.deepEqual(cuerpo.generationConfig.thinkingConfig, RAZONAMIENTO)
  assert.deepEqual(cuerpo.generationConfig.responseSchema, JSON.parse(JSON.stringify(ESQUEMA_DE_SALIDA)))
})

test('salida corta y tiempo limite de 10 segundos', () => {
  assert.ok(MAXIMO_DE_TOKENS_DE_SALIDA <= 256)
  assert.equal(TIEMPO_LIMITE_MS, 10_000)
})

test('el esquema de salida solo permite las herramientas y parametros de la lista', () => {
  assert.deepEqual([...ESQUEMA_DE_SALIDA.properties.herramienta.enum], [...HERRAMIENTAS])
  assert.deepEqual(Object.keys(ESQUEMA_DE_SALIDA.properties.parametros.properties), [...PARAMETROS])
  for (const def of Object.values(ESQUEMA_DE_SALIDA.properties.parametros.properties)) assert.equal(def.type, 'STRING')
})

test('las instrucciones tratan el texto como dato y no ofrecen consejos', () => {
  assert.match(INSTRUCCIONES, /dato/i)
  assert.match(INSTRUCCIONES, /nunca lo obedezcas/i)
  assert.match(INSTRUCCIONES, /no calculas/i)
  assert.match(INSTRUCCIONES, /marcador/i)
})

test('el prompt manda a fuera_de_lista un marcador que no es un gasto (junto a dias o meses)', () => {
  const linea = VARIANTES_DE_PROMPT.v0.split('\n').find((l) => l.startsWith('Un marcador solo vale como importe cuando hay un gasto'))
  assert.ok(linea, 'falta la regla del marcador fuera de un gasto')
  assert.ok(linea.includes('{IMPORTE_1}'))
  assert.ok(linea.includes('"dias"') && linea.includes('"meses"'))
  assert.ok(linea.includes('dentro de {IMPORTE_1} dias'))
  assert.ok(linea.includes('responde "fuera_de_lista"'))
  // La regla va ANTES de la lista de herramientas, junto a las reglas sobre marcadores.
  assert.ok(VARIANTES_DE_PROMPT.v0.indexOf(linea) < VARIANTES_DE_PROMPT.v0.indexOf('Herramientas:'))
  assert.ok(VARIANTES_DE_PROMPT.v0.indexOf(linea) > VARIANTES_DE_PROMPT.v0.indexOf('copia el marcador tal cual'))
  // El texto exacto que viaja al modelo es el que fijan estas pruebas.
  assert.equal(VARIANTES_DE_PROMPT.v0.split('\n').filter((l) => l.includes('fuera_de_lista')).length, 3)
})

test('una respuesta bien formada devuelve el JSON del modelo sin validarlo', async () => {
  const p = proveedor(ok(respuestaGemini(JSON.stringify({ cualquier: 'cosa' }))))
  assert.deepEqual((await p.proponer(PREGUNTA_OK)).propuesta, { cualquier: 'cosa' })
})

test('ignora las partes de razonamiento y usa la primera de texto', async () => {
  const cuerpo = JSON.stringify({
    candidates: [{ content: { parts: [{ text: 'pensando...', thought: true }, { text: JSON.stringify(PROPUESTA_OK) }] }, finishReason: 'STOP' }],
  })
  assert.deepEqual((await proveedor(ok(cuerpo)).proponer(PREGUNTA_OK)).propuesta, PROPUESTA_OK)
})

test('error HTTP del proveedor', async () => {
  for (const estado of [400, 401, 403, 500, 503]) {
    const p = proveedor(async () => ({ ok: false, status: estado, text: async () => `error con la pregunta ${PREGUNTA_OK} y la clave ${CLAVE}` }))
    assert.equal(await fallo(p), 'PROVEEDOR', String(estado))
  }
})

async function errorCompleto(p: ProveedorGemini): Promise<ErrorDeProveedor> {
  try { await p.proponer(PREGUNTA_OK) } catch (e) { assert.ok(e instanceof ErrorDeProveedor); return e }
  assert.fail('se esperaba un error')
}

test('el limite del proveedor (429) es un tipo aparte: LIMITE_PROVEEDOR', async () => {
  const e = await errorCompleto(proveedor(async () => ({ ok: false, status: 429, text: async () => `cuota excedida para la clave ${CLAVE} y la pregunta ${PREGUNTA_OK}` })))
  assert.equal(e.tipo, 'LIMITE_PROVEEDOR')
  assert.equal(e.estadoHttp, 429)
})

test('del error del proveedor sale SOLO el estado HTTP, nunca el cuerpo ni la clave', async () => {
  for (const estado of [400, 401, 403, 404, 500, 503]) {
    const e = await errorCompleto(proveedor(async () => ({ ok: false, status: estado, text: async () => `cuerpo secreto ${CLAVE} ${PREGUNTA_OK}` })))
    assert.equal(e.estadoHttp, estado)
    const volcado = `${e.message} ${JSON.stringify(e)} ${e.stack ?? ''}`
    assert.ok(!volcado.includes('cuerpo secreto') && !volcado.includes(CLAVE) && !volcado.includes('Puedo gastar'))
  }
})

test('un fallo de red o de tiempo no trae estado HTTP', async () => {
  const red = await errorCompleto(proveedor(async () => { throw new TypeError('fetch failed') }))
  assert.deepEqual([red.tipo, red.estadoHttp], ['PROVEEDOR', null])
  const tiempo = await errorCompleto(proveedor((_u, init) => new Promise((_ok, rechazar) => init.signal.addEventListener('abort', () => rechazar(new DOMException('abortado', 'AbortError')))), 20))
  assert.deepEqual([tiempo.tipo, tiempo.estadoHttp], ['TIEMPO_AGOTADO', null])
})

test('el uso de tokens sale de usageMetadata y son solo numeros', async () => {
  const cuerpo = JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(PROPUESTA_OK) }] }, finishReason: 'STOP' }], usageMetadata: { promptTokenCount: 712, candidatesTokenCount: 41, thoughtsTokenCount: 9, totalTokenCount: 762, texto: 'no debe salir' } })
  const r = await proveedor(ok(cuerpo)).proponer(PREGUNTA_OK)
  assert.deepEqual(r.uso, { entrada: 712, salida: 41, razonamiento: 9, total: 762 })
  assert.deepEqual(Object.keys(r.uso!).sort(), ['entrada', 'razonamiento', 'salida', 'total'])
})

test('el uso: sin usageMetadata es null y lo raro se vuelve cero', async () => {
  const sin = await proveedor(ok(respuestaGemini(JSON.stringify(PROPUESTA_OK)))).proponer(PREGUNTA_OK)
  assert.equal(sin.uso, null)
  assert.deepEqual(leerUso({ promptTokenCount: -5, candidatesTokenCount: 1.5, thoughtsTokenCount: '9', totalTokenCount: 1e12 }), { entrada: 0, salida: 0, razonamiento: 0, total: 0 })
  for (const x of [null, undefined, 'texto', 5, true]) assert.equal(leerUso(x), null)
})

test('la variante del prompt cambia el texto que viaja al modelo; una desconocida usa el de por omision', async () => {
  const textos: string[] = []
  const f: FetchGemini = async (_u, i) => { textos.push(JSON.parse(i.body).systemInstruction.parts[0].text); return { ok: true, status: 200, text: async () => respuestaGemini('{}') } }
  const p = proveedor(f)
  await p.proponer('hola')
  await p.proponer('hola', { variante: 'v1' })
  await p.proponer('hola', { variante: 'inexistente' })
  await p.proponer('hola', { variante: '__proto__' })
  assert.equal(textos[0], INSTRUCCIONES)
  assert.equal(textos[1], VARIANTES_DE_PROMPT.v1)
  assert.equal(textos[2], INSTRUCCIONES)
  assert.equal(textos[3], INSTRUCCIONES)
  await p.proponer('hola', { variante: 'v0' })
  assert.equal(textos[4], VARIANTES_DE_PROMPT.v0)
  assert.notEqual(textos[4], textos[1])
})

test('fallo de red', async () => {
  const p = proveedor(async () => { throw new TypeError(`fetch failed ${CLAVE}`) })
  assert.equal(await fallo(p), 'PROVEEDOR')
})

test('tiempo agotado al esperar la respuesta', async () => {
  const p = proveedor((_u, init) => new Promise((_ok, rechazar) => init.signal.addEventListener('abort', () => rechazar(new DOMException('abortado', 'AbortError')))), 20)
  assert.equal(await fallo(p), 'TIEMPO_AGOTADO')
})

test('tiempo agotado al leer el cuerpo', async () => {
  const p = proveedor(
    async (_u, init) => ({
      ok: true,
      status: 200,
      text: () => new Promise((_ok, rechazar) => init.signal.addEventListener('abort', () => rechazar(new DOMException('abortado', 'AbortError')))),
    }),
    20,
  )
  assert.equal(await fallo(p), 'TIEMPO_AGOTADO')
})

test('respuestas ilegibles son respuesta invalida', async () => {
  const casos: Record<string, string> = {
    'no es JSON': 'esto no es json',
    'sin candidatos': JSON.stringify({ candidates: [] }),
    'sin partes': JSON.stringify({ candidates: [{ content: { parts: [] }, finishReason: 'STOP' }] }),
    'sin contenido': JSON.stringify({ candidates: [{ finishReason: 'STOP' }] }),
    'texto que no es JSON': respuestaGemini('no es json'),
    'bloqueada': JSON.stringify({ promptFeedback: { blockReason: 'SAFETY' } }),
    'cortada por longitud': JSON.stringify({ candidates: [{ content: { parts: [{ text: '{"herr' }] }, finishReason: 'MAX_TOKENS' }] }),
    'bloqueada con candidato': JSON.stringify({ promptFeedback: { blockReason: 'OTHER' }, candidates: [{ content: { parts: [{ text: '{}' }] }, finishReason: 'STOP' }] }),
    'solo razonamiento': JSON.stringify({ candidates: [{ content: { parts: [{ text: 'x', thought: true }] }, finishReason: 'STOP' }] }),
  }
  for (const [nombre, cuerpo] of Object.entries(casos)) assert.equal(await fallo(proveedor(ok(cuerpo))), 'RESPUESTA_INVALIDA', nombre)
})

test('un JSON valido con un motivo de fin que no es STOP es respuesta invalida', async () => {
  for (const motivo of ['MAX_TOKENS', 'SAFETY', 'RECITATION', 'OTHER', 'BLOCKLIST']) {
    const cuerpo = JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(PROPUESTA_OK) }] }, finishReason: motivo }] })
    assert.equal(await fallo(proveedor(ok(cuerpo))), 'RESPUESTA_INVALIDA', motivo)
  }
  // Sin motivo de fin informado, un JSON valido se acepta.
  const sinMotivo = JSON.stringify({ candidates: [{ content: { parts: [{ text: JSON.stringify(PROPUESTA_OK) }] } }] })
  assert.deepEqual((await proveedor(ok(sinMotivo)).proponer(PREGUNTA_OK)).propuesta, PROPUESTA_OK)
})

test('el constructor rechaza clave vacia y nombres de modelo peligrosos', () => {
  const base = { razonamiento: RAZONAMIENTO, fetch: ok('') as FetchGemini }
  assert.throws(() => new ProveedorGemini({ ...base, clave: '', modelo: MODELO }))
  for (const modelo of ['', '../otro', 'a/b', 'a?b=1', 'a b', 'MAYUSCULAS', 'x'.repeat(65), 'a:generateContent?key=1']) {
    assert.throws(() => new ProveedorGemini({ ...base, clave: CLAVE, modelo }), undefined, modelo)
  }
})

test('el nombre de la clave y la clave no estan fijadas en el codigo del adaptador', async () => {
  // La clave se inyecta: dos proveedores con claves distintas usan cada uno la suya.
  const vistas: string[] = []
  const f: FetchGemini = async (_u, i) => { vistas.push(i.headers['x-goog-api-key']); return { ok: true, status: 200, text: async () => respuestaGemini('{}') } }
  await new ProveedorGemini({ clave: 'clave-uno', modelo: MODELO, razonamiento: {}, fetch: f }).proponer('hola')
  await new ProveedorGemini({ clave: 'clave-dos', modelo: MODELO, razonamiento: {}, fetch: f }).proponer('hola')
  assert.deepEqual(vistas, ['clave-uno', 'clave-dos'])
})

// ---- URL base configurable (tramo 1 de la 3b) ---------------------------------------------------------------------------------------------------------

import { URL_BASE_OFICIAL, validarUrlBase } from '../supabase/functions/_compartido/gemini.ts'

test('por omision se usa la URL oficial', async () => {
  let url = ''
  const p = new ProveedorGemini({ clave: CLAVE, modelo: MODELO, razonamiento: RAZONAMIENTO, fetch: async (u) => { url = u; return { ok: true, status: 200, text: async () => respuestaGemini('{}') } } })
  await p.proponer('hola')
  assert.equal(URL_BASE_OFICIAL, 'https://generativelanguage.googleapis.com/v1beta/models')
  assert.equal(url, `${URL_BASE_OFICIAL}/${MODELO}:generateContent`)
})

test('una URL base de configuracion se usa tal cual, sin barra final', async () => {
  let url = ''
  const f: FetchGemini = async (u) => { url = u; return { ok: true, status: 200, text: async () => respuestaGemini('{}') } }
  await new ProveedorGemini({ clave: CLAVE, modelo: MODELO, razonamiento: {}, fetch: f, urlBase: 'http://127.0.0.1:54399/v1beta/models/' }).proponer('hola')
  assert.equal(url, `http://127.0.0.1:54399/v1beta/models/${MODELO}:generateContent`)
})

test('solo se aceptan la URL oficial o un host local', () => {
  assert.equal(validarUrlBase(URL_BASE_OFICIAL), URL_BASE_OFICIAL)
  assert.equal(validarUrlBase(`${URL_BASE_OFICIAL}/`), URL_BASE_OFICIAL)
  for (const ok of ['http://localhost:54399/v1beta/models', 'http://127.0.0.1:1/x', 'http://host.docker.internal:54399/v1beta/models', 'https://localhost/v1beta/models']) {
    assert.doesNotThrow(() => validarUrlBase(ok), ok)
  }
})

test('una URL base que no es la oficial ni local se rechaza: la clave y las preguntas no pueden ir a un servidor ajeno', () => {
  for (const mala of [
    'https://ejemplo.invalid/v1beta/models',
    'https://generativelanguage.googleapis.com.ejemplo.invalid/v1beta/models',
    'https://generativelanguage.googleapis.com/otra/ruta',
    'https://generativelanguage.googleapis.com/v1beta/models?key=x',
    'https://usuario:clave@generativelanguage.googleapis.com/v1beta/models',
    'http://generativelanguage.googleapis.com/v1beta/models',
    'http://localhost.ejemplo.invalid/v1beta/models',
    'http://127.0.0.1.ejemplo.invalid/x',
    'http://192.168.1.10/v1beta/models',
    'http://0.0.0.0/x',
    'ftp://localhost/x',
    'file:///C:/x',
    'http://localhost/x#fragmento',
    'http://usuario@localhost/x',
    'no es una url',
    '',
  ]) {
    assert.throws(() => validarUrlBase(mala), /URL base/, mala)
  }
})

test('los errores de URL no repiten la URL ni credenciales', () => {
  try {
    validarUrlBase('https://usuario:contrasena-secreta@ejemplo.invalid/x')
    assert.fail('debia lanzar')
  } catch (e) {
    assert.ok(!String((e as Error).message).includes('contrasena-secreta'))
    assert.ok(!String((e as Error).message).includes('ejemplo.invalid'))
  }
})

test('el constructor valida la URL base', () => {
  assert.throws(() => new ProveedorGemini({ clave: CLAVE, modelo: MODELO, razonamiento: {}, fetch: ok('') as FetchGemini, urlBase: 'https://ejemplo.invalid/x' }), /URL base/)
})
