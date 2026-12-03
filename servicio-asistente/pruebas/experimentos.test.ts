import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'

// El modo experimentos (tramo 2) esta APAGADO por omision: solo se enciende con una variable explicita y solo en entorno.ts. Comprobaciones ESTATICAS.

const FUNCIONES = path.resolve(import.meta.dirname, '..', 'supabase', 'functions')
const archivos = (dir: string): string[] => readdirSync(dir).flatMap((n) => { const p = path.join(dir, n); return statSync(p).isDirectory() ? archivos(p) : [p] })
const ts = archivos(FUNCIONES).filter((p) => p.endsWith('.ts'))
const sinComentarios = (t: string) => t.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '')
const leer = (...partes: string[]) => sinComentarios(readFileSync(path.join(FUNCIONES, ...partes), 'utf8'))
const nombre = (p: string) => path.relative(FUNCIONES, p).replaceAll('\\', '/')

test('el modo experimentos solo se enciende con ASISTENTE_EXPERIMENTOS exactamente igual a 1, y solo se lee en entorno.ts', () => {
  for (const p of ts) {
    const t = sinComentarios(readFileSync(p, 'utf8'))
    if (nombre(p) === '_compartido/entorno.ts') assert.ok(/Deno\.env\.get\('ASISTENTE_EXPERIMENTOS'\) === '1'/.test(t))
    else assert.ok(!/ASISTENTE_EXPERIMENTOS/.test(t), `${nombre(p)} no debe leer la variable del modo experimentos`)
  }
})

test('la cabecera de variante y el uso de tokens solo se usan con deps.experimentos === true', () => {
  const t = leer('_compartido', 'manejador.ts')
  assert.ok(/deps\.experimentos === true \? varianteDeLaCabecera\(req\) : undefined/.test(t))
  assert.ok(/deps\.experimentos === true && r\.uso !== null/.test(t))
  assert.equal((t.match(/X-Variante-Prompt/g) ?? []).length, 1, 'la cabecera se lee en un solo lugar')
})

test('el index.ts toma el modo experimentos de la variable de entorno y no lo enciende fijo', () => {
  const t = leer('asistente', 'index.ts')
  assert.ok(/experimentos: experimentosActivados\(\)/.test(t))
  assert.ok(!/experimentos: true/.test(t))
})

test('la respuesta de error nunca lleva el cuerpo del proveedor: solo codigo, tipo y numero de estado', () => {
  const t = leer('_compartido', 'manejador.ts')
  assert.ok(/estadoProveedor: r\.estadoHttp/.test(t))
  const g = leer('_compartido', 'gemini.ts')
  assert.ok(!/respuesta\.text\(\)[^\n]*(ErrorDeProveedor|throw)/.test(g), 'el cuerpo de una respuesta con error no se lee ni se pasa al error')
})
