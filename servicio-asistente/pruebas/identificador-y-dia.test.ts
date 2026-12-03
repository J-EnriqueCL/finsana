import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { ETIQUETA_CUENTA, idOfuscado, uidValido } from '../supabase/functions/_compartido/identificador.ts'
import { diaDeNegocio } from '../supabase/functions/_compartido/dia.ts'
import { UID_A, UID_B } from './ayudas.ts'

const sha = (t: string) => createHash('sha256').update(t).digest('hex')

test('el identificador ofuscado es SHA-256 de la etiqueta del asistente y el UID', async () => {
  assert.equal(ETIQUETA_CUENTA, 'finsana-asistente-v1')
  assert.equal(await idOfuscado(UID_A), sha(`finsana-asistente-v1:${UID_A}`))
  assert.match(await idOfuscado(UID_A), /^[0-9a-f]{64}$/)
})

test('no coincide con el identificador del servicio de derechos: las dos tablas no se pueden cruzar', async () => {
  assert.notEqual(await idOfuscado(UID_A), sha(`finsana-derecho-v1:${UID_A}`))
})

test('cuentas distintas dan identificadores distintos', async () => {
  assert.notEqual(await idOfuscado(UID_A), await idOfuscado(UID_B))
})

test('rechaza lo que no sea un UID canonico: nunca se ofusca un correo', async () => {
  for (const malo of ['', 'persona@ejemplo.com', 'AAAAAAAA-0000-4000-8000-000000000001', UID_A + 'x', ' ' + UID_A]) {
    assert.equal(uidValido(malo), false, malo)
    await assert.rejects(idOfuscado(malo))
  }
  assert.equal(uidValido(null), false)
  assert.equal(uidValido(5), false)
})

test('el dia es el de America/Mazatlan y no el de UTC', () => {
  // Mazatlan es UTC-7 todo el ano. 06:59:59 UTC del 30 son las 23:59:59 del 29; 07:00:00 UTC ya son las 00:00 del 30.
  assert.equal(diaDeNegocio(new Date('2026-11-30T06:59:59Z')), '2026-11-29')
  assert.equal(diaDeNegocio(new Date('2026-11-30T07:00:00Z')), '2026-11-30')
  assert.equal(diaDeNegocio(new Date('2026-11-29T20:00:00Z')), '2026-11-29')
})

test('el dia cruza fin de mes, de anio y anio bisiesto', () => {
  assert.equal(diaDeNegocio(new Date('2026-12-01T06:59:59Z')), '2026-11-30')
  assert.equal(diaDeNegocio(new Date('2027-01-01T07:00:00Z')), '2027-01-01')
  assert.equal(diaDeNegocio(new Date('2027-01-01T06:59:59Z')), '2026-12-31')
  assert.equal(diaDeNegocio(new Date('2028-03-01T06:59:59Z')), '2028-02-29')
})

test('una fecha invalida lanza', () => {
  assert.throws(() => diaDeNegocio(new Date('no es fecha')))
})
