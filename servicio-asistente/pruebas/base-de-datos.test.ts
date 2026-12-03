import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync, readdirSync } from 'node:fs'
import path from 'node:path'
import { DIAS_QUE_SE_CONSERVAN, RepositorioSql } from '../supabase/functions/_compartido/repositorio-sql.ts'
import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from '../supabase/functions/_compartido/cuotas.ts'
import { idOfuscado } from '../supabase/functions/_compartido/identificador.ts'
import { procesarConsulta } from '../supabase/functions/_compartido/servicio.ts'
import { ErrorDeProveedor } from '../supabase/functions/_compartido/proveedor.ts'
import { PREGUNTA_OK, ProveedorSimulado, UID_A, UID_B, relojFijo } from './ayudas.ts'

// La MIGRACION real sobre un PostgreSQL real en memoria (PGlite): restricciones, atomicidad, limpieza y seguridad por fila. Si PGlite no esta instalado
// (`npm install`), estas pruebas se omiten y se dice. PGlite atiende una consulta a la vez: demuestra que la sentencia SQL es correcta bajo
// intercalado de peticiones, pero NO prueba bloqueos de filas de un PostgreSQL con varias conexiones.

const pglite = await import('@electric-sql/pglite').catch(() => null)
const opcion = pglite ? {} : { skip: 'PGlite no esta instalado (ejecuta `npm install`)' }
const CARPETA = path.resolve(import.meta.dirname, '..', 'supabase', 'migrations')
const MIGRACION = readdirSync(CARPETA).filter((n) => n.endsWith('.sql')).sort().map((n) => readFileSync(path.join(CARPETA, n), 'utf8')).join(String.fromCharCode(10))

async function baseNueva() {
  const db = new pglite!.PGlite()
  await db.exec(`
    create role anon nologin; create role authenticated nologin; create role service_role nologin bypassrls;
    grant usage on schema public to anon, authenticated, service_role;
    alter default privileges in schema public grant all on tables to anon, authenticated, service_role;`)
  await db.exec(MIGRACION)
  await db.exec('grant all on all tables in schema public to service_role')
  const sql = async (texto: string, parametros: unknown[]) => (await db.query(texto, parametros as any[])).rows as Array<Record<string, any>>
  return { db, repo: new RepositorioSql(sql), sql }
}
const H = (c: string) => c.repeat(64)
const DIA = '2026-11-29'

test('la migracion crea la tabla de cuotas y nada mas', opcion, async () => {
  const { db } = await baseNueva()
  const r = await db.query<{ table_name: string }>("select table_name from information_schema.tables where table_schema = 'public' order by 1")
  assert.deepEqual(r.rows.map((x) => x.table_name), ['cuota_asistente'])
})

test('la tabla no guarda texto de conversaciones: solo identificador, dia y dos contadores', opcion, async () => {
  const { db } = await baseNueva()
  const r = await db.query<{ column_name: string; data_type: string }>(
    "select column_name, data_type from information_schema.columns where table_schema = 'public' and table_name = 'cuota_asistente' order by 1",
  )
  assert.deepEqual(r.rows.map((x) => [x.column_name, x.data_type]), [['consultas', 'smallint'], ['dia', 'date'], ['fallos', 'smallint'], ['id_ofuscado', 'text']])
})

test('los limites de la migracion coinciden con los del codigo', () => {
  assert.match(MIGRACION, new RegExp(`consultas\\s+smallint not null default 0 check \\(consultas between 0 and ${CONSULTAS_POR_DIA}\\)`))
  assert.match(MIGRACION, new RegExp(`fallos\\s+smallint not null default 0 check \\(fallos between 0 and ${FALLOS_POR_DIA}\\)`))
})

test('las restricciones rechazan identificadores y contadores invalidos', opcion, async () => {
  const { db } = await baseNueva()
  const malo = async (sql: string) => assert.rejects(db.query(sql), undefined, sql)
  await malo(`insert into cuota_asistente (id_ofuscado, dia) values ('corto', '${DIA}')`)
  await malo(`insert into cuota_asistente (id_ofuscado, dia) values ('${H('A')}', '${DIA}')`)
  await malo(`insert into cuota_asistente (id_ofuscado, dia, consultas) values ('${H('a')}', '${DIA}', 21)`)
  await malo(`insert into cuota_asistente (id_ofuscado, dia, consultas) values ('${H('a')}', '${DIA}', -1)`)
  await malo(`insert into cuota_asistente (id_ofuscado, dia, fallos) values ('${H('a')}', '${DIA}', 6)`)
  await db.exec(`insert into cuota_asistente (id_ofuscado, dia) values ('${H('a')}', '${DIA}')`)
  await malo(`insert into cuota_asistente (id_ofuscado, dia) values ('${H('a')}', '${DIA}')`) // clave primaria
})

test('reservar: 20 pasan y la 21 se rechaza; una cuenta no afecta a otra', opcion, async () => {
  const { repo } = await baseNueva()
  const a = await idOfuscado(UID_A)
  const b = await idOfuscado(UID_B)
  for (let i = 1; i <= CONSULTAS_POR_DIA; i++) assert.deepEqual(await repo.reservar(a, DIA), { estado: 'RESERVADA', consultas: i, fallos: 0 })
  assert.deepEqual(await repo.reservar(a, DIA), { estado: 'CONSULTAS_AGOTADAS' })
  assert.deepEqual(await repo.reservar(b, DIA), { estado: 'RESERVADA', consultas: 1, fallos: 0 })
})

test('un dia nuevo empieza de cero', opcion, async () => {
  const { repo } = await baseNueva()
  const a = await idOfuscado(UID_A)
  for (let i = 0; i < CONSULTAS_POR_DIA; i++) await repo.reservar(a, DIA)
  assert.equal((await repo.reservar(a, DIA)).estado, 'CONSULTAS_AGOTADAS')
  assert.deepEqual(await repo.reservar(a, '2026-11-30'), { estado: 'RESERVADA', consultas: 1, fallos: 0 })
})

test('un fallo devuelve la consulta y suma un fallo; el quinto agota los fallos', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const a = await idOfuscado(UID_A)
  for (let i = 1; i <= FALLOS_POR_DIA; i++) {
    assert.equal((await repo.reservar(a, DIA)).estado, 'RESERVADA')
    await repo.registrarFallo(a, DIA)
    assert.deepEqual((await sql('select consultas, fallos from cuota_asistente where id_ofuscado = $1', [a]))[0], { consultas: 0, fallos: i })
  }
  assert.deepEqual(await repo.reservar(a, DIA), { estado: 'FALLOS_AGOTADOS' })
})

test('los fallos se miran antes que las consultas', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const a = await idOfuscado(UID_A)
  await sql('insert into cuota_asistente (id_ofuscado, dia, consultas, fallos) values ($1, $2, $3, $4)', [a, DIA, CONSULTAS_POR_DIA, FALLOS_POR_DIA])
  assert.deepEqual(await repo.reservar(a, DIA), { estado: 'FALLOS_AGOTADOS' })
})

test('registrar fallo nunca baja de 0 ni pasa de 5', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const a = await idOfuscado(UID_A)
  await repo.reservar(a, DIA)
  for (let i = 0; i < 9; i++) await repo.registrarFallo(a, DIA)
  assert.deepEqual((await sql('select consultas, fallos from cuota_asistente where id_ofuscado = $1', [a]))[0], { consultas: 0, fallos: FALLOS_POR_DIA })
  await repo.registrarFallo(await idOfuscado(UID_B), DIA) // sin fila: no crea nada ni falla
  assert.equal((await sql('select count(*)::int as n from cuota_asistente', []))[0].n, 1)
})

test('cuarenta reservas intercaladas: exactamente 20 pasan', opcion, async () => {
  const { repo } = await baseNueva()
  const a = await idOfuscado(UID_A)
  const rs = await Promise.all(Array.from({ length: 40 }, () => repo.reservar(a, DIA)))
  assert.equal(rs.filter((r) => r.estado === 'RESERVADA').length, CONSULTAS_POR_DIA)
  assert.equal(rs.filter((r) => r.estado === 'CONSULTAS_AGOTADAS').length, 40 - CONSULTAS_POR_DIA)
})

test('al abrir un dia nuevo se borran los contadores de hace mas de 7 dias, y solo esos', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const a = await idOfuscado(UID_A)
  assert.equal(DIAS_QUE_SE_CONSERVAN, 7)
  for (const d of ['2026-11-01', '2026-11-21', '2026-11-22', '2026-11-28']) await sql('insert into cuota_asistente (id_ofuscado, dia) values ($1, $2)', [a, d])
  await repo.reservar(a, DIA) // abre el 29: se borra lo anterior al 22
  const dias = (await sql('select dia::text as dia from cuota_asistente order by 1', [])).map((f) => f.dia)
  assert.deepEqual(dias, ['2026-11-22', '2026-11-28', '2026-11-29'])
})

test('seguridad por fila activa y forzada, sin permisos para anon ni authenticated', opcion, async () => {
  const { db } = await baseNueva()
  const t = (await db.query<{ relrowsecurity: boolean; relforcerowsecurity: boolean }>("select relrowsecurity, relforcerowsecurity from pg_class where relname = 'cuota_asistente'")).rows[0]
  assert.equal(t.relrowsecurity, true)
  assert.equal(t.relforcerowsecurity, true)
  for (const rol of ['anon', 'authenticated']) {
    for (const permiso of ['select', 'insert', 'update', 'delete']) {
      const r = await db.query<{ ok: boolean }>(`select has_table_privilege('${rol}', 'public.cuota_asistente', '${permiso}') as ok`)
      assert.equal(r.rows[0].ok, false, `${rol} no debe tener ${permiso}`)
    }
  }
  const politicas = await db.query("select 1 from pg_policies where tablename = 'cuota_asistente'")
  assert.equal(politicas.rows.length, 0)
})

test('flujo completo sobre SQL real: consultas, fallo y agotamiento sin guardar texto', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const proveedor = new ProveedorSimulado()
  const deps = { cuotas: repo, proveedor, ahora: relojFijo('2026-11-29T20:00:00Z') }
  assert.equal((await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps)).tipo, 'PROPUESTA')
  proveedor.cola.push(new ErrorDeProveedor('TIEMPO_AGOTADO'))
  assert.deepEqual(await procesarConsulta({ uid: UID_A, pregunta: PREGUNTA_OK }, deps), { tipo: 'FALLO', fallo: 'TIEMPO_AGOTADO', estadoHttp: null })
  const fila = (await sql('select * from cuota_asistente', []))[0]
  assert.deepEqual(Object.keys(fila).sort(), ['consultas', 'dia', 'fallos', 'id_ofuscado'])
  assert.equal(fila.consultas, 1)
  assert.equal(fila.fallos, 1)
  assert.ok(!JSON.stringify(fila).includes('Puedo gastar'))
  assert.ok(!JSON.stringify(fila).includes(UID_A))
})

test('devolverConsulta devuelve UNA consulta, no suma fallos y nunca baja de 0', opcion, async () => {
  const { repo, sql } = await baseNueva()
  const a = await idOfuscado(UID_A)
  await repo.reservar(a, DIA)
  await repo.reservar(a, DIA)
  await repo.devolverConsulta(a, DIA)
  assert.deepEqual((await sql('select consultas, fallos from cuota_asistente where id_ofuscado = $1', [a]))[0], { consultas: 1, fallos: 0 })
  for (let i = 0; i < 5; i++) await repo.devolverConsulta(a, DIA)
  assert.deepEqual((await sql('select consultas, fallos from cuota_asistente where id_ofuscado = $1', [a]))[0], { consultas: 0, fallos: 0 })
  await repo.devolverConsulta(await idOfuscado(UID_B), DIA) // sin fila: no crea nada ni falla
  assert.equal((await sql('select count(*)::int as n from cuota_asistente', []))[0].n, 1)
})
