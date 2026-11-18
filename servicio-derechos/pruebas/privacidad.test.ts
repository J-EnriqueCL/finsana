import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'

// Comprobaciones ESTATICAS de lo que el servicio promete no hacer: no registra ni copia el correo, no recibe ni guarda datos financieros y los secretos de
// Google viven solo en el servidor. No sustituyen a la revision, pero hacen que un descuido futuro rompa una prueba.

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

test('ningun archivo del servicio lee el correo del usuario (solo rtdn.ts menciona un correo: el de la CUENTA DE SERVICIO de Google)', () => {
  for (const p of ts) {
    if (nombre(p) === '_compartido/rtdn.ts') continue
    const t = sinComentarios(codigo(p))
    assert.ok(!/\bemail\b/i.test(t), `${nombre(p)} no debe tocar un correo`)
  }
})

test('el UID solo se usa para derivar el identificador ofuscado: nunca se guarda ni se registra', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    // ningun registro lleva datos: `registrar(` recibe solo codigos fijos y no existe ningun otro console.*
    if (nombre(p) !== '_compartido/entorno.ts') assert.ok(!/console\./.test(t), `${nombre(p)} no debe escribir en la consola`)
    assert.ok(!/registrar\([^)'`]*\b(uid|token|usuario|user)\b/i.test(t), `${nombre(p)} no debe registrar datos de la persona`)
  }
  const entorno = sinComentarios(codigo(path.join(FUNCIONES, '_compartido', 'entorno.ts')))
  assert.equal((entorno.match(/console\./g) ?? []).length, 1, 'un unico punto de registro (solo codigos fijos)')
})

test('las cabeceras de la peticion nunca se registran ni se devuelven', () => {
  for (const p of ts) {
    const t = sinComentarios(codigo(p))
    assert.ok(!/console\.[a-z]+\([^)]*(headers|Authorization)/i.test(t), nombre(p))
    assert.ok(!/responder\([^)]*Authorization/i.test(t), nombre(p))
  }
})

test('los secretos de Google se leen del entorno del servidor: ninguna clave privada ni credencial esta en el codigo', () => {
  for (const p of ts) {
    const t = codigo(p)
    assert.ok(!/BEGIN (RSA )?PRIVATE KEY/.test(t), nombre(p))
    assert.ok(!/"private_key"\s*:\s*"/.test(t), nombre(p))
    assert.ok(!/sb_secret_|service_role\s*=\s*['"]/.test(t), nombre(p))
  }
  assert.match(codigo(path.join(FUNCIONES, '_compartido', 'entorno.ts')), /requerido\('GOOGLE_SERVICE_ACCOUNT_JSON'\)/)
})

test('el servicio no tiene ninguna ruta que reciba datos financieros: los cuerpos solo traen token, tipo y producto', () => {
  const verificar = sinComentarios(codigo(path.join(FUNCIONES, 'verificar', 'index.ts')))
  assert.ok(/tokenDeCompra/.test(verificar) && /cuerpo\?\.tipo/.test(verificar) && /cuerpo\?\.producto/.test(verificar))
  for (const palabra of ['movimiento', 'saldo', 'deuda', 'activo', 'patrimonio', 'ingreso', 'analisis']) {
    for (const p of ts) assert.ok(!new RegExp(`\\b${palabra}`, 'i').test(sinComentarios(codigo(p))), `${nombre(p)} no debe hablar de «${palabra}»`)
  }
})

test('la migracion no tiene columnas de correo, UID, token ni datos financieros, y activa RLS en todas las tablas', () => {
  const sql = readFileSync(path.join(RAIZ, 'supabase', 'migrations', '20261118000000_derechos.sql'), 'utf8').replace(/--.*$/gm, '')
  assert.ok(!/\b(email|correo|uid|user_id|telefono|nombre|saldo|monto)\b/i.test(sql))
  assert.ok(!/\btoken\b/i.test(sql.replace(/huella_token/g, '')), 'solo existe la HUELLA del token')
  const tablas = [...sql.matchAll(/create table public\.(\w+)/g)].map((m) => m[1])
  assert.deepEqual(tablas.sort(), ['compras', 'derechos', 'notificaciones_google'])
  for (const t of tablas) {
    assert.match(sql, new RegExp(`alter table public\\.${t} enable row level security`))
    assert.match(sql, new RegExp(`alter table public\\.${t} force row level security`))
    assert.match(sql, new RegExp(`revoke all on public\\.${t} from anon, authenticated`))
  }
  assert.ok(!/create policy/i.test(sql), 'sin politicas: solo el rol de servidor accede')
})

test('la configuracion exige sesion de Supabase salvo en el receptor de Google, que se autentica con OIDC', () => {
  const t = readFileSync(path.join(RAIZ, 'supabase', 'config.toml'), 'utf8').replace(/^\s*#.*$/gm, '')
  // Cada seccion por separado: «verify_jwt» de una funcion no puede dar por buena la de otra.
  const secciones = new Map<string, string>()
  for (const m of t.matchAll(/\[functions\.([\w-]+)\]([^\[]*)/g)) secciones.set(m[1], m[2])
  assert.deepEqual([...secciones.keys()].sort(), ['borrar-cuenta', 'google-rtdn', 'verificar'])
  assert.match(secciones.get('verificar')!, /^\s*verify_jwt\s*=\s*true\s*$/m)
  assert.match(secciones.get('borrar-cuenta')!, /^\s*verify_jwt\s*=\s*true\s*$/m)
  assert.match(secciones.get('google-rtdn')!, /^\s*verify_jwt\s*=\s*false\s*$/m)
})
