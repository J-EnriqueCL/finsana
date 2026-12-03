import { test, after } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import path from 'node:path'
import { crearGeminiFalso, proponerFalso } from '../herramientas-locales/gemini-falso.ts'
import type { GeminiFalso } from '../herramientas-locales/gemini-falso.ts'
import { ProveedorGemini } from '../supabase/functions/_compartido/gemini.ts'
import type { FetchGemini } from '../supabase/functions/_compartido/gemini.ts'
import { RepositorioSql } from '../supabase/functions/_compartido/repositorio-sql.ts'
import { manejarPeticion } from '../supabase/functions/_compartido/manejador.ts'
import type { DependenciasHttp } from '../supabase/functions/_compartido/manejador.ts'
import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { normalizarPropuesta } from '../supabase/functions/_compartido/propuesta.ts'
import { PREGUNTA_OK, UID_A, UID_B, peticion, relojFijo } from './ayudas.ts'

// INTEGRACION LOCAL EN NODE (no usa servicios externos): el manejador HTTP + las cuotas sobre PostgreSQL real en memoria (PGlite) + el proveedor de Gemini con
// `fetch` REAL contra un Gemini FALSO en 127.0.0.1. Prueba el cableado completo salvo lo que necesita Deno, Supabase local y la validacion real de sesion.

const pglite = await import('@electric-sql/pglite').catch(() => null)
const opcion = pglite ? {} : { skip: 'PGlite no esta instalado (ejecuta `npm install`)' }
const CARPETA = path.resolve(import.meta.dirname, '..', 'supabase', 'migrations')
const MIGRACION = readdirSync(CARPETA).filter((n) => n.endsWith('.sql')).sort().map((n) => readFileSync(path.join(CARPETA, n), 'utf8')).join(String.fromCharCode(10))
const CLAVE_FALSA = 'clave-falsa-solo-para-el-gemini-falso'

const falsos: GeminiFalso[] = []
after(async () => { for (const g of falsos) await g.cerrar() })

async function montar(opts: { tiempoMs?: number; demoraLentoMs?: number; uid?: string } = {}) {
  const gemini = await crearGeminiFalso({ clave: CLAVE_FALSA, demoraLentoMs: opts.demoraLentoMs })
  falsos.push(gemini)
  const db = new pglite!.PGlite()
  await db.exec(`
    create role anon nologin; create role authenticated nologin; create role service_role nologin bypassrls;
    grant usage on schema public to anon, authenticated, service_role;
    alter default privileges in schema public grant all on tables to anon, authenticated, service_role;`)
  await db.exec(MIGRACION)
  await db.exec('grant all on all tables in schema public to service_role')
  const sql = async (texto: string, parametros: unknown[]) => (await db.query(texto, parametros as any[])).rows as Array<Record<string, any>>
  const registros: string[] = []
  const uidActual = { valor: opts.uid ?? UID_A }
  const deps: DependenciasHttp = {
    cuotas: new RepositorioSql(sql),
    proveedor: new ProveedorGemini({
      clave: CLAVE_FALSA, modelo: 'modelo-falso-1', razonamiento: { thinkingBudget: 0 }, fetch: globalThis.fetch as unknown as FetchGemini,
      urlBase: `http://127.0.0.1:${gemini.puerto}/v1beta/models`, tiempoMs: opts.tiempoMs,
    }),
    ahora: relojFijo('2026-11-29T20:00:00Z'),
    autenticar: async () => uidActual.valor,
    registrar: (c) => registros.push(c),
  }
  const consultar = async (pregunta: string) => {
    const r = await manejarPeticion(peticion({ pregunta }), deps)
    return { estado: r.status, cuerpo: JSON.parse(await r.text()) }
  }
  return { gemini, db, sql, deps, registros, consultar, uidActual }
}
const fila = async (m: Awaited<ReturnType<typeof montar>>) => (await m.sql('select consultas, fallos from cuota_asistente', []))[0]

test('camino feliz de extremo a extremo: simular un gasto', opcion, async () => {
  const m = await montar()
  const r = await m.consultar(PREGUNTA_OK)
  assert.equal(r.estado, 200)
  assert.deepEqual(r.cuerpo, { herramienta: 'simular_gasto', parametros: { importe: '{IMPORTE_1}', meses: '2' }, consultasRestantes: 19, fallosRestantes: 5 })
  assert.equal(m.gemini.llamadas(), 1)
})

test('resolver una fecha y una pregunta fuera de lista', opcion, async () => {
  const m = await montar()
  const a = await m.consultar('¿Qué mes es dentro de 3 meses?')
  assert.deepEqual([a.estado, a.cuerpo.herramienta, a.cuerpo.parametros], [200, 'resolver_fecha', { meses: '3' }])
  const b = await m.consultar('¿Cómo está el clima hoy?')
  assert.deepEqual([b.estado, b.cuerpo.herramienta, b.cuerpo.parametros], [200, 'fuera_de_lista', {}])
})

test('un marcador junto a dias o meses va a fuera_de_lista', opcion, async () => {
  const m = await montar()
  for (const p of ['¿Puedo gastar algo dentro de {IMPORTE_1} días?', 'en {IMPORTE_1} meses', '¿Qué fecha es dentro de {IMPORTE_1} semanas?']) {
    const r = await m.consultar(p)
    assert.equal(r.cuerpo.herramienta, 'fuera_de_lista', p)
  }
})

test('el proxy manda la clave en la cabecera: con otra clave el Gemini falso responde 403 y cuenta como fallo del proveedor', opcion, async () => {
  const m = await montar()
  const otro = new ProveedorGemini({
    clave: 'otra-clave', modelo: 'modelo-falso-1', razonamiento: {}, fetch: globalThis.fetch as unknown as FetchGemini,
    urlBase: `http://127.0.0.1:${m.gemini.puerto}/v1beta/models`,
  })
  m.deps.proveedor = otro
  const r = await m.consultar(PREGUNTA_OK)
  assert.deepEqual([r.estado, r.cuerpo], [502, { codigo: 'FALLO_DEL_PROVEEDOR', fallo: 'PROVEEDOR', estadoProveedor: 403 }])
  assert.equal(m.gemini.llamadas(), 0, 'el falso no cuenta las llamadas con clave equivocada')
})

test('cada tipo de fallo da 502 con su tipo y se cuenta como fallo sin gastar la cuota de 20', opcion, async () => {
  const casos: Array<[string, string]> = [
    ['FALLAHTTP', 'PROVEEDOR'], ['BASURA', 'RESPUESTA_INVALIDA'], ['BLOQUEADA', 'RESPUESTA_INVALIDA'],
    ['CORTADA', 'RESPUESTA_INVALIDA'], ['PROPUESTAMALA', 'RESPUESTA_INVALIDA'],
  ]
  for (const [clave, tipo] of casos) {
    const m = await montar()
    const r = await m.consultar(`¿Qué mes es dentro de 2 meses? ${clave}`)
    assert.equal(r.estado, 502, clave)
    assert.equal(r.cuerpo.codigo, 'FALLO_DEL_PROVEEDOR', clave)
    assert.equal(r.cuerpo.fallo, tipo, clave)
    assert.deepEqual(await fila(m), { consultas: 0, fallos: 1 }, clave)
  }
})

test('tiempo agotado: el proxy corta la espera y lo cuenta como fallo', opcion, async () => {
  const m = await montar({ tiempoMs: 300, demoraLentoMs: 3000 })
  const t0 = Date.now()
  const r = await m.consultar('¿Qué mes es dentro de 2 meses? LENTO')
  assert.deepEqual([r.estado, r.cuerpo], [502, { codigo: 'FALLO_DEL_PROVEEDOR', fallo: 'TIEMPO_AGOTADO', estadoProveedor: null }])
  assert.ok(Date.now() - t0 < 2500, 'no debe esperar a la respuesta lenta')
  assert.deepEqual(await fila(m), { consultas: 0, fallos: 1 })
})

test('cinco fallos agotan los fallos y despues el Gemini falso ya no recibe llamadas', opcion, async () => {
  const m = await montar()
  for (let i = 0; i < FALLOS_POR_DIA; i++) assert.equal((await m.consultar('¿Qué mes es dentro de 2 meses? FALLAHTTP')).estado, 502)
  assert.equal(m.gemini.llamadas(), FALLOS_POR_DIA)
  const r = await m.consultar(PREGUNTA_OK)
  assert.deepEqual([r.estado, r.cuerpo], [429, { codigo: 'CUOTA_AGOTADA', motivo: 'FALLOS' }])
  assert.equal(m.gemini.llamadas(), FALLOS_POR_DIA, 'una cuota agotada no llama al proveedor')
  assert.deepEqual(await fila(m), { consultas: 0, fallos: FALLOS_POR_DIA })
})

test('veinte consultas pasan y la veintiuna se rechaza sin llamar al Gemini falso', opcion, async () => {
  const m = await montar()
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) assert.equal((await m.consultar(PREGUNTA_OK)).estado, 200)
  const r = await m.consultar(PREGUNTA_OK)
  assert.deepEqual([r.estado, r.cuerpo], [429, { codigo: 'CUOTA_AGOTADA', motivo: 'CONSULTAS' }])
  assert.equal(m.gemini.llamadas(), CONSULTAS_POR_DIA)
})

test('treinta peticiones simultaneas con la funcion completa: exactamente 20 llegan al Gemini falso', opcion, async () => {
  const m = await montar()
  const rs = await Promise.all(Array.from({ length: 30 }, () => m.consultar(PREGUNTA_OK)))
  assert.equal(rs.filter((r) => r.estado === 200).length, CONSULTAS_POR_DIA)
  assert.equal(rs.filter((r) => r.estado === 429).length, 30 - CONSULTAS_POR_DIA)
  assert.equal(m.gemini.llamadas(), CONSULTAS_POR_DIA)
})

test('dos cuentas no comparten cuota', opcion, async () => {
  const m = await montar()
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) await m.consultar(PREGUNTA_OK)
  assert.equal((await m.consultar(PREGUNTA_OK)).estado, 429)
  m.uidActual.valor = UID_B
  assert.equal((await m.consultar(PREGUNTA_OK)).estado, 200)
})

test('una pregunta con un importe sin enmascarar ni siquiera llega al Gemini falso', opcion, async () => {
  const m = await montar()
  const r = await m.consultar('¿Puedo gastar 5000 dentro de 2 meses?')
  assert.equal(r.estado, 422)
  assert.equal(m.gemini.llamadas(), 0)
  assert.equal((await m.sql('select count(*)::int as n from cuota_asistente', []))[0].n, 0)
})

test('lo que se guarda en la base despues de todo esto son solo contadores', opcion, async () => {
  const m = await montar()
  await m.consultar(PREGUNTA_OK)
  await m.consultar('¿Qué mes es dentro de 2 meses? FALLAHTTP')
  const texto = JSON.stringify(await m.sql('select * from cuota_asistente', []))
  for (const prohibido of ['Puedo gastar', 'FALLAHTTP', 'IMPORTE', UID_A, CLAVE_FALSA]) assert.ok(!texto.includes(prohibido), prohibido)
})

// ---- el Gemini falso por si solo ----------------------------------------------------------------------------------------------------------------------

test('el Gemini falso: propuestas razonables y propuestas validas para el proxy', () => {
  for (const [pregunta, herramienta] of [
    ['¿Puedo gastar {IMPORTE_1} dentro de 2 meses?', 'simular_gasto'],
    ['¿Puedo gastar {IMPORTE_1} este mes?', 'simular_gasto'],
    ['¿Qué mes es dentro de 5 meses?', 'resolver_fecha'],
    ['dentro de {IMPORTE_1} días', 'fuera_de_lista'],
    ['hola', 'fuera_de_lista'],
  ] as const) {
    const p = proponerFalso(pregunta)
    assert.equal((p as any).herramienta, herramienta, pregunta)
    assert.notEqual(normalizarPropuesta(p), null, `el proxy debe aceptar la propuesta del falso: ${pregunta}`)
  }
})

test('el Gemini falso no escribe contenido: solo cuenta llamadas', async () => {
  const codigo = readFileSync(path.resolve(import.meta.dirname, '..', 'herramientas-locales', 'gemini-falso.ts'), 'utf8')
  const sinComentarios = codigo.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '')
  const consolas = sinComentarios.match(/console\.[a-z]+\([^)]*\)/g) ?? []
  for (const c of consolas) assert.ok(!/pregunta|cuerpo|texto/.test(c), `el falso no debe escribir contenido: ${c}`)
  assert.ok(!/AIza|api[_-]?key\s*[:=]\s*['"]/.test(sinComentarios), 'el falso no debe contener claves reales')
})

test('el Gemini falso rechaza rutas desconocidas y claves distintas', async () => {
  const g = await crearGeminiFalso({ clave: CLAVE_FALSA })
  falsos.push(g)
  const base = `http://127.0.0.1:${g.puerto}`
  assert.equal((await fetch(`${base}/otra-ruta`, { method: 'POST' })).status, 404)
  assert.equal((await fetch(`${base}/v1beta/models/m:generateContent`, { method: 'POST', headers: { 'x-goog-api-key': 'mala' }, body: '{}' })).status, 403)
  assert.equal((await fetch(`${base}/v1beta/models/m:generateContent`, { method: 'POST', headers: { 'x-goog-api-key': CLAVE_FALSA }, body: 'no es json' })).status, 400)
  assert.deepEqual(await (await fetch(`${base}/__estado`)).json(), { llamadas: 1 }) // solo cuenta las llamadas con la clave correcta
})

test('el limite del proveedor (429) de extremo a extremo: 503, sin fallo y sin gastar la consulta', opcion, async () => {
  const m = await montar()
  const r = await m.consultar('¿Qué mes es dentro de 2 meses? FALLALIMITE')
  assert.deepEqual([r.estado, r.cuerpo], [503, { codigo: 'PROVEEDOR_SATURADO', estadoProveedor: 429 }])
  assert.deepEqual(await fila(m), { consultas: 0, fallos: 0 })
  // Repetirlo muchas veces nunca agota los fallos de la persona.
  for (let i = 0; i < 8; i++) assert.equal((await m.consultar('¿Qué mes es dentro de 2 meses? FALLALIMITE')).estado, 503)
  assert.deepEqual(await fila(m), { consultas: 0, fallos: 0 })
  assert.equal((await m.consultar(PREGUNTA_OK)).estado, 200)
})
