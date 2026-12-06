import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { RUTA_JSON, generarSalidas } from './salidas-del-proxy.ts'

test('el JSON que lee la prueba de Kotlin esta al dia con lo que produce el proxy', async () => {
  const enDisco = JSON.parse(readFileSync(RUTA_JSON, 'utf8'))
  assert.deepEqual(enDisco, await generarSalidas(), 'regenerar con: node pruebas/salidas-del-proxy.ts --escribir')
})

test('las salidas con mes y anio llevan anio y mes (y ningun meses); las demas, lo del modelo', async () => {
  const s = await generarSalidas()
  const por = (c: string) => (s.find((x) => x.caso.startsWith(c))!.propuesta as { herramienta: string; parametros: Record<string, string> })
  assert.deepEqual(por('marzo de 2027').parametros, { importe: '{IMPORTE_1}', anio: '2027', mes: '3' })
  assert.deepEqual(por('mes sin anio'), { herramienta: 'fuera_de_lista', parametros: {} })
  assert.deepEqual(por('dentro de 4 meses').parametros, { importe: '{IMPORTE_1}', meses: '4' })
  assert.deepEqual(por('viabilidad sin costo'), { herramienta: 'viabilidad_gasto', parametros: { meses: '1' } })
  assert.deepEqual(por('viabilidad con costo').parametros, { importe: '{IMPORTE_1}', anio: '2027', mes: '7' })
  assert.equal(s.length, 12)
})
