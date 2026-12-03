// Uso: node --test herramientas/generar-respaldos-ficticios.test.mjs
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { contar, leerRespaldo } from './contar-conceptos.mjs'
import { REPARTO, VOLUMENES, movimientos, respaldo } from './generar-respaldos-ficticios.mjs'

test('el reparto suma 100 y cada volumen se cuenta entero, sin el relleno', () => {
  assert.equal(Object.values(REPARTO).reduce((a, b) => a + b, 0), 100)
  for (const n of Object.values(VOLUMENES)) {
    const lista = movimientos(n)
    assert.ok(lista.length > n, 'debe haber relleno que no cuenta')
    const r = contar(leerRespaldo(respaldo(lista)))
    assert.equal(r.total, n)
    for (const [c, pct] of Object.entries(REPARTO)) assert.equal(r.porCategoria[c], Math.round((n * pct) / 100), c)
  }
})

test('es determinista', () => {
  assert.ok(respaldo(movimientos(VOLUMENES.bajo)).equals(respaldo(movimientos(VOLUMENES.bajo))))
})
