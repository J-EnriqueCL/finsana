import { test } from 'node:test'
import assert from 'node:assert/strict'
import { proveedorDesdeEntorno, registrar, requerido } from '../supabase/functions/_compartido/entorno.ts'
import { URL_BASE_OFICIAL } from '../supabase/functions/_compartido/gemini.ts'
import { PREGUNTA_OK } from './ayudas.ts'

// El cableado del entorno de Deno, probado en Node con un `Deno.env` falso. Las variables son SIMULADAS: ningun valor real.

function conEntorno<T>(vars: Record<string, string>, accion: () => T): T {
  const g = globalThis as any
  const anterior = g.Deno
  g.Deno = { env: { get: (n: string) => vars[n] } }
  try {
    return accion()
  } finally {
    g.Deno = anterior
  }
}

const BASE = { GEMINI_API_KEY: 'clave-falsa-de-prueba', GEMINI_MODELO: 'modelo-de-prueba', GEMINI_RAZONAMIENTO: '{"thinkingBudget":0}' }

async function urlUsada(vars: Record<string, string>): Promise<string> {
  let url = ''
  const fetchFalso = async (u: string) => { url = u; return { ok: true, status: 200, text: async () => JSON.stringify({ candidates: [{ content: { parts: [{ text: '{}' }] }, finishReason: 'STOP' }] }) } }
  const p = conEntorno(vars, () => proveedorDesdeEntorno(fetchFalso))
  await p.proponer(PREGUNTA_OK)
  return url
}

test('sin GEMINI_URL_BASE se usa la URL oficial', async () => {
  assert.equal(await urlUsada(BASE), `${URL_BASE_OFICIAL}/modelo-de-prueba:generateContent`)
  assert.equal(await urlUsada({ ...BASE, GEMINI_URL_BASE: '' }), `${URL_BASE_OFICIAL}/modelo-de-prueba:generateContent`)
})

test('GEMINI_URL_BASE cambia la URL solo si es local', async () => {
  assert.equal(await urlUsada({ ...BASE, GEMINI_URL_BASE: 'http://host.docker.internal:54399/v1beta/models' }), 'http://host.docker.internal:54399/v1beta/models/modelo-de-prueba:generateContent')
  assert.throws(() => conEntorno({ ...BASE, GEMINI_URL_BASE: 'https://ejemplo.invalid/v1beta/models' }, () => proveedorDesdeEntorno(fetch)), /URL base/)
})

test('sin clave, sin modelo o sin razonamiento la funcion no arranca: no hay valores por omision', () => {
  for (const falta of ['GEMINI_API_KEY', 'GEMINI_MODELO', 'GEMINI_RAZONAMIENTO']) {
    const vars: Record<string, string> = { ...BASE }
    delete vars[falta]
    assert.throws(() => conEntorno(vars, () => proveedorDesdeEntorno(fetch)), (e: Error) => e.message === `falta el secreto ${falta}`, falta)
  }
})

test('el razonamiento debe ser un objeto JSON', () => {
  for (const malo of ['no es json', '[]', 'null', '5', '"texto"']) {
    assert.throws(() => conEntorno({ ...BASE, GEMINI_RAZONAMIENTO: malo }, () => proveedorDesdeEntorno(fetch)), undefined, malo)
  }
})

test('el mensaje de un secreto faltante nunca incluye valores', () => {
  try {
    conEntorno({ GEMINI_RAZONAMIENTO: '{}', GEMINI_MODELO: 'm' }, () => proveedorDesdeEntorno(fetch))
    assert.fail('debia lanzar')
  } catch (e) {
    assert.equal((e as Error).message, 'falta el secreto GEMINI_API_KEY')
  }
  assert.throws(() => conEntorno({}, () => requerido('X')), /falta el secreto X/)
})

test('registrar escribe un solo JSON con un evento fijo', () => {
  const originales = console.log
  const vistos: string[] = []
  console.log = (...a: unknown[]) => { vistos.push(a.join(' ')) }
  try { registrar('ASISTENTE_OK') } finally { console.log = originales }
  assert.deepEqual(vistos, ['{"evento":"ASISTENTE_OK"}'])
})
