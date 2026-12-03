import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'

// Las dependencias de ejecucion de la funcion estan FIJADAS y son las aprobadas por el usuario: solo `npm:postgres@3.4.9`. Cualquier otro import que no sea
// relativo (otro paquete npm, jsr:, una URL, una version distinta, un rango) rompe esta prueba.

const FUNCIONES = path.resolve(import.meta.dirname, '..', 'supabase', 'functions')
const archivos = (dir: string): string[] => readdirSync(dir).flatMap((n) => { const p = path.join(dir, n); return statSync(p).isDirectory() ? archivos(p) : [p] })
const ts = archivos(FUNCIONES).filter((p) => p.endsWith('.ts'))
const sinComentarios = (t: string) => t.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '')
const especificadores = (t: string) => [...sinComentarios(t).matchAll(/(?:from|import\s*\()\s*['"]([^'"]+)['"]/g)].map((m) => m[1])

const APROBADAS = new Set(['npm:postgres@3.4.9'])

test('los unicos imports que no son relativos son los aprobados', () => {
  const vistos = new Set<string>()
  for (const p of ts) {
    for (const e of especificadores(readFileSync(p, 'utf8'))) {
      if (e.startsWith('./') || e.startsWith('../')) continue
      vistos.add(e)
      assert.ok(APROBADAS.has(e), `${path.relative(FUNCIONES, p)} importa «${e}», que no esta aprobado`)
    }
  }
  assert.deepEqual([...vistos], ['npm:postgres@3.4.9'], 'debe usarse exactamente el paquete aprobado')
})

test('supabase-js ya no esta en ningun archivo de la funcion', () => {
  for (const p of ts) {
    const t = sinComentarios(readFileSync(p, 'utf8'))
    assert.ok(!/supabase-js|createClient/.test(t), path.relative(FUNCIONES, p))
  }
})

test('la funcion no usa la clave de servidor de Supabase (minimo privilegio)', () => {
  for (const p of ts) assert.ok(!/SERVICE_ROLE/.test(sinComentarios(readFileSync(p, 'utf8'))), path.relative(FUNCIONES, p))
})

test('el paquete aprobado se importa con version exacta, sin rangos ni etiquetas', () => {
  const index = readFileSync(path.join(FUNCIONES, 'asistente', 'index.ts'), 'utf8')
  assert.ok(/from 'npm:postgres@3\.4\.9'/.test(index))
  assert.ok(!/npm:postgres@(?!3\.4\.9')/.test(index))
})

test('el correo del usuario no se lee en el codigo de sesion', () => {
  for (const n of ['sesion.ts', 'sesion-supabase.ts']) assert.ok(!/\bemail\b/i.test(sinComentarios(readFileSync(path.join(FUNCIONES, '_compartido', n), 'utf8'))), n)
})

// ---- deno.lock: la integridad aprobada ------------------------------------------------------------------------------------------------------------

const LOCK = path.join(FUNCIONES, 'asistente', 'deno.lock')
const INTEGRIDAD_APROBADA = 'sha512-GD3qdB0x1z9xgFI6cdRD6xu2Sp2WCOEoe3mtnyB5Ee0XrrL5Pe+e4CCnJrRMnL1zYtRDZmQQVbvOttLnKDLnaw=='

test('el deno.lock existe y fija solo postgres@3.4.9 con la integridad aprobada', () => {
  const lock = JSON.parse(readFileSync(LOCK, 'utf8'))
  assert.deepEqual(Object.keys(lock.specifiers), ['npm:postgres@3.4.9'])
  assert.deepEqual(Object.keys(lock.npm), ['postgres@3.4.9'])
  assert.equal(lock.npm['postgres@3.4.9'].integrity, INTEGRIDAD_APROBADA)
  assert.equal(lock.npm['postgres@3.4.9'].dependencies, undefined, 'postgres@3.4.9 no tiene dependencias')
})

test('el deno.lock no trae modulos remotos, de JSR ni una seccion de workspace', () => {
  const lock = JSON.parse(readFileSync(LOCK, 'utf8'))
  for (const k of ['remote', 'jsr', 'redirects', 'workspace']) assert.equal(lock[k], undefined, `el lock no debe tener «${k}»`)
  assert.deepEqual(Object.keys(lock).sort(), ['npm', 'specifiers', 'version'])
})
