import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { RepositorioSql } from '../supabase/functions/_compartido/repositorio-sql.ts'
import { aplicarNotificacion, verificarCompra } from '../supabase/functions/_compartido/servicio.ts'
import { idOfuscado, huellaDeToken } from '../supabase/functions/_compartido/identificador.ts'
import { GoogleSimulado, PRODUCTOS, UID_A, UID_B, dependencias } from './ayudas.ts'

// La MIGRACION real sobre un PostgreSQL real en memoria (PGlite): restricciones, unicidad de la huella, cascada y seguridad por fila. Si PGlite no esta
// instalado (`npm install`), estas pruebas se omiten y se dice; las demas no dependen de el.

const pglite = await import('@electric-sql/pglite').catch(() => null)
const opcion = pglite ? {} : { skip: 'PGlite no esta instalado (ejecuta `npm install`)' }
const MIGRACION = readFileSync(path.resolve(import.meta.dirname, '..', 'supabase', 'migrations', '20261118000000_derechos.sql'), 'utf8')

/** Base nueva con los roles que Supabase ya trae (anon, authenticated, service_role) y la migracion aplicada. */
async function baseNueva() {
  const db = new pglite!.PGlite()
  await db.exec(`
    create role anon nologin; create role authenticated nologin; create role service_role nologin bypassrls;
    grant usage on schema public to anon, authenticated, service_role;
    alter default privileges in schema public grant all on tables to anon, authenticated, service_role;`)
  await db.exec(MIGRACION)
  await db.exec('grant all on all tables in schema public to service_role') // el rol de servidor accede (e ignora RLS)
  return db
}
const H = (c: string) => c.repeat(64)

test('la migracion se aplica y crea las tres tablas', opcion, async () => {
  const db = await baseNueva()
  const r = await db.query<{ table_name: string }>("select table_name from information_schema.tables where table_schema = 'public' order by 1")
  assert.deepEqual(r.rows.map((x) => x.table_name), ['compras', 'derechos', 'notificaciones_google'])
})

test('las restricciones rechazan identificadores, huellas, tipos y estados invalidos', opcion, async () => {
  const db = await baseNueva()
  const malo = async (sql: string) => assert.rejects(db.query(sql), undefined, sql)
  await malo(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('corto', now())`)
  await malo(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('${'A'.repeat(64)}', now())`) // mayusculas
  await malo(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('ana@ejemplo.test', now())`) // un correo no cabe
  await db.query(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('${H('a')}', now())`)
  await malo(`insert into derechos (id_ofuscado, suscripcion_estado, ultima_confirmacion) values ('${H('b')}', 'ACTIVA', now())`) // estado sin vencimiento
  await malo(`insert into derechos (id_ofuscado, suscripcion_estado, suscripcion_hasta, ultima_confirmacion) values ('${H('b')}', 'INVENTADO', now(), now())`)
  await malo(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('${H('1')}', '${H('a')}', 'REGALO', 'x')`)
  await malo(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('token-en-claro', '${H('a')}', 'COMPRA_INICIAL', 'x')`) // el token no cabe: solo su huella
  await malo(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('${H('1')}', '${H('f')}', 'COMPRA_INICIAL', 'x')`) // cuenta inexistente
})

test('una huella de compra pertenece a UNA sola cuenta (clave primaria)', opcion, async () => {
  const db = await baseNueva()
  await db.query(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('${H('a')}', now()), ('${H('b')}', now())`)
  await db.query(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('${H('1')}', '${H('a')}', 'COMPRA_INICIAL', 'p')`)
  await assert.rejects(db.query(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('${H('1')}', '${H('b')}', 'COMPRA_INICIAL', 'p')`))
})

test('borrar el derecho de una cuenta borra sus compras en cascada y solo las suyas', opcion, async () => {
  const db = await baseNueva()
  await db.query(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('${H('a')}', now()), ('${H('b')}', now())`)
  await db.query(`insert into compras (huella_token, id_ofuscado, tipo, producto) values ('${H('1')}', '${H('a')}', 'COMPRA_INICIAL', 'p'), ('${H('2')}', '${H('b')}', 'SUSCRIPCION', 'p')`)
  await db.query(`delete from derechos where id_ofuscado = '${H('a')}'`)
  assert.deepEqual((await db.query<{ huella_token: string }>('select huella_token from compras')).rows.map((r) => r.huella_token), [H('2')])
})

test('seguridad por fila: RLS activa y forzada en todas las tablas, y anon y authenticated no leen ni escriben nada', opcion, async () => {
  const db = await baseNueva()
  const r = await db.query<{ relname: string; relrowsecurity: boolean; relforcerowsecurity: boolean }>(
    "select relname, relrowsecurity, relforcerowsecurity from pg_class where relnamespace = 'public'::regnamespace and relkind = 'r' order by 1",
  )
  assert.equal(r.rows.length, 3)
  for (const f of r.rows) assert.ok(f.relrowsecurity && f.relforcerowsecurity, `${f.relname} sin RLS`)
  assert.equal((await db.query("select count(*)::int as n from pg_policies where schemaname = 'public'")).rows[0].n, 0, 'sin politicas')
  await db.query(`insert into derechos (id_ofuscado, ultima_confirmacion) values ('${H('a')}', now())`)
  for (const rol of ['anon', 'authenticated']) {
    await db.exec(`set role ${rol}`)
    for (const sql of [
      'select * from derechos', 'select * from compras', 'select * from notificaciones_google',
      `insert into derechos (id_ofuscado, ultima_confirmacion) values ('${H('c')}', now())`, `update derechos set compra_reembolsada = true`, 'delete from derechos',
    ]) await assert.rejects(db.query(sql), /permission denied/, `${rol}: ${sql}`)
    await db.exec('reset role')
  }
  await db.exec('set role service_role') // el servidor si accede (ignora RLS)
  assert.equal((await db.query('select * from derechos')).rows.length, 1)
  await db.exec('reset role')
})

test('el repositorio sobre SQL real: verificar una compra, ligarla a una sola cuenta e idempotencia de mensajes', opcion, async () => {
  const db = await baseNueva()
  await db.exec('set role service_role')
  const repo = new RepositorioSql(async (t, p) => (await db.query(t, p as unknown[])).rows as Array<Record<string, any>>)
  const google = new GoogleSimulado()
  const idA = await idOfuscado(UID_A)
  const token = 'token-compra-inicial-0001'
  google.compras.set(token, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: idA })
  const deps = dependencias(repo, google)
  const r = await verificarCompra({ uid: UID_A, tokenDeCompra: token, tipo: 'COMPRA_INICIAL', producto: PRODUCTOS.compraInicial }, deps)
  assert.ok(!r.pendiente && r.derecho.compraInicial?.compradaEn === '2026-11-01T10:00:00.000Z' && r.derecho.ultimaConfirmacion === '2026-11-18T12:00:00.000Z')
  assert.equal((await db.query('select count(*)::int as n from compras')).rows[0].n, 1)
  assert.equal((await db.query<{ huella_token: string }>('select huella_token from compras')).rows[0].huella_token, await huellaDeToken(token))
  // otra cuenta con la misma huella: rechazada por la clave primaria
  google.compras.set(token, { estado: 'COMPRADA', compradaEn: '2026-11-01T10:00:00.000Z', cuentaOfuscada: await idOfuscado(UID_B) })
  await assert.rejects(verificarCompra({ uid: UID_B, tokenDeCompra: token, tipo: 'COMPRA_INICIAL', producto: PRODUCTOS.compraInicial }, deps), (e: any) => e.codigo === 'COMPRA_DE_OTRA_CUENTA')
  assert.equal((await db.query<{ n: number }>("select count(*)::int as n from derechos where id_ofuscado = $1", [await idOfuscado(UID_B)])).rows[0].n, 1, 'B queda sin compra')
  assert.equal((await db.query("select count(*)::int as n from compras where id_ofuscado = $1", [await idOfuscado(UID_B)])).rows[0].n, 0)
  // un reembolso por notificacion, y el mismo mensaje dos veces
  const anulada = { tipo: 'ANULADA', idMensaje: 'msg-1', token, esSuscripcion: false } as never
  assert.equal(await aplicarNotificacion(anulada, deps), 'PROCESADA')
  assert.equal(await aplicarNotificacion(anulada, deps), 'DUPLICADA')
  assert.equal((await db.query("select compra_reembolsada from derechos where id_ofuscado = $1", [idA])).rows[0].compra_reembolsada, true)
  assert.equal((await db.query('select count(*)::int as n from notificaciones_google')).rows[0].n, 1)
})
