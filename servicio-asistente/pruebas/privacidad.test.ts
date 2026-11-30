import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'

// Comprobaciones ESTATICAS de lo que el proxy promete no hacer: no registrar la pregunta ni las cabeceras, no guardar texto, no llevar claves en el codigo, no
// poner la clave en la URL. No sustituyen a la revision, pero hacen que un descuido futuro rompa una prueba.

const RAIZ = path.resolve(import.meta.dirname, '..')
const FUNCIONES = path.join(RAIZ, 'supabase', 'functions')

function archivos(dir: string): string[] {
  return readdirSync(dir).flatMap((n) => {
    const p = path.join(dir, n)
    return statSync(p).isDirectory() ? archivos(p) : [p]
  })
}
const codigo = (p: string) => readFileSync(p, 'utf8')
const sinComentarios = (t: string) => t.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, '').replace(/\s\/\/ .*$/gm, '')
const ts = archivos(FUNCIONES).filter((p) => p.endsWith('.ts'))
const nombre = (p: string) => path.relative(FUNCIONES, p).replaceAll('\\', '/')

test('hay archivos que revisar', () => {
  assert.ok(ts.length >= 12, `solo se encontraron ${ts.length} archivos`)
})

test('ningun archivo escribe en la consola salvo el unico punto de registro de entorno.ts', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    if (nombre(p) === '_compartido/entorno.ts') assert.equal((t.match(/console\./g) ?? []).length, 1, 'un unico punto de registro')
    else assert.ok(!/console\./.test(t), `${nombre(p)} no debe escribir en la consola`)
  }
})

test('registrar recibe solo codigos fijos', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    for (const m of t.matchAll(/\bregistrar\(([^)]*)\)/g)) {
      const arg = m[1].trim()
      if (arg === 'codigo: string') continue // la firma de la interfaz
      const esCodigoFijo = /^'ASISTENTE_[A-Z_]+'$/.test(arg) || arg === '`ASISTENTE_FALLO_${r.fallo}`' // `fallo` es un enum de tres valores fijos
      assert.ok(esCodigoFijo, `${nombre(p)}: registrar(${arg}) no es un codigo fijo`)
    }
  }
})

test('ni la pregunta, ni las cabeceras, ni el UID se escriben ni se devuelven', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    assert.ok(!/console\.[a-z]+\([^)]*(headers|Authorization|pregunta|uid)/i.test(t), nombre(p))
    assert.ok(!/responder\([^)]*(Authorization|uid)/i.test(t), nombre(p))
  }
})

test('el manejador solo devuelve codigos, motivos y la propuesta; nunca la pregunta', () => {
  const t = sinComentarios(codigo(path.join(FUNCIONES, '_compartido', 'manejador.ts')))
  const respuestas = [...t.matchAll(/responder\(\d+, (\{[^}]*\})\)/g)].map((m) => m[1])
  assert.ok(respuestas.length >= 10)
  for (const r of respuestas) assert.ok(!/pregunta|cuerpo|texto|uid/.test(r), `una respuesta menciona datos de la persona: ${r}`)
})

test('la clave de Gemini solo se lee del entorno del servidor y nunca esta en el codigo', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    assert.ok(!/AIza[0-9A-Za-z_\-]{20,}/.test(t), `${nombre(p)} parece contener una clave de Google`)
    assert.ok(!/(api[_-]?key|secret|password)\s*[:=]\s*['"][^'"]{8,}['"]/i.test(t), `${nombre(p)} parece contener una credencial`)
    if (nombre(p) !== '_compartido/entorno.ts') assert.ok(!/GEMINI_API_KEY/.test(t), `${nombre(p)} no debe leer la clave directamente`)
  }
})

test('la clave viaja en una cabecera y nunca en la URL', () => {
  const t = sinComentarios(codigo(path.join(FUNCIONES, '_compartido', 'gemini.ts')))
  assert.ok(/'x-goog-api-key'/.test(t))
  assert.ok(!/[?&]key=/.test(t))
  assert.ok(!/\$\{this\.clave\}/.test(t.replace(/'x-goog-api-key': this\.clave/, '')), 'la clave no se interpola en ninguna cadena')
})

test('el modelo no esta fijado en el codigo', () => {
  const t = sinComentarios(codigo(path.join(FUNCIONES, '_compartido', 'gemini.ts')) + codigo(path.join(FUNCIONES, '_compartido', 'entorno.ts')))
  assert.ok(!/gemini-[0-9]/.test(t), 'no debe haber un nombre de modelo literal')
})

test('el correo del usuario nunca se lee', () => {
  for (const p of ts) assert.ok(!/\bemail\b/i.test(sinComentarios(codigo(p))), `${nombre(p)} no debe tocar un correo`)
})

test('el entorno real (Deno) solo se toca en entorno.ts y en los adaptadores', () => {
  for (const p of ts) {
    const permitido = ['_compartido/entorno.ts', 'asistente/index.ts', '_compartido/sesion-supabase.ts']
    if (permitido.includes(nombre(p))) continue
    assert.ok(!/\bDeno\b/.test(sinComentarios(codigo(p))), `${nombre(p)} no debe depender de Deno`)
  }
})

test('los secretos locales estan fuera de Git', () => {
  const g = readFileSync(path.join(RAIZ, '.gitignore'), 'utf8')
  assert.match(g, /supabase\/functions\/\.env/)
  assert.match(g, /^\.env$/m)
  assert.match(g, /node_modules\//)
  assert.match(g, /^\.herramientas\/$/m) // binarios portables (Deno, CLI de Supabase): nunca en Git
  assert.match(g, /^supabase\/\.temp\/$/m) // estado local del CLI de Supabase
  assert.match(g, /^supabase\/\.branches\/$/m) // rama local del CLI de Supabase
})

test('la funcion exige la sesion de Supabase', () => {
  const c = readFileSync(path.join(RAIZ, 'supabase', 'config.toml'), 'utf8')
  assert.match(c, /\[functions\.asistente\]\s*[\s\S]*?verify_jwt = true/)
})

test('la migracion no tiene columnas de texto libre ni referencias a datos de la persona', () => {
  const sql = readdirSync(path.join(RAIZ, 'supabase', 'migrations')).map((n) => readFileSync(path.join(RAIZ, 'supabase', 'migrations', n), 'utf8')).join('\n')
  const sinComentariosSql = sql.replace(/--.*$/gm, '')
  assert.ok(!/\b(email|correo|uid|pregunta|mensaje|conversacion|respuesta)\b/i.test(sinComentariosSql))
  assert.equal((sinComentariosSql.match(/\btext\b/g) ?? []).length, 1, 'solo el identificador ofuscado es texto')
})
