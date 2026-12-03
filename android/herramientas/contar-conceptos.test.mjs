// Pruebas del guion de volumen, con respaldos FICTICIOS armados aquí. Uso: node --test herramientas/contar-conceptos.test.mjs
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { execFileSync, spawnSync } from 'node:child_process'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { ArchivoNoValido, contar, informe, leerRespaldo, ventana } from './contar-conceptos.mjs'

const GUION = fileURLToPath(new URL('./contar-conceptos.mjs', import.meta.url))
const SECRETO = 'CONCEPTO-FICTICIO-QUE-NO-DEBE-SALIR'
const mov = (categoria, fecha, concepto = SECRETO, extra = {}) => ({ tipo: 'GASTO', categoria, fecha, concepto, monto: '98765.43', ...extra })

function respaldo(movimientos, creadoEn = '2026-12-03T19:00:00Z') {
  const cuerpo = Buffer.from(JSON.stringify({ tablas: { movimiento: movimientos }, secuencias: {} }))
  const encabezado = { formato: 'finsana-respaldo', version: 1, esquema: 5, creadoEn, bytesCuerpo: cuerpo.length, huellaCuerpo: createHash('sha256').update(cuerpo).digest('hex') }
  return Buffer.concat([Buffer.from(JSON.stringify(encabezado) + '\n'), cuerpo])
}

test('la ventana son tres meses hasta el día del respaldo en la zona de negocio', () => {
  assert.deepEqual(ventana(new Date('2026-12-03T19:00:00Z')), { desde: '2026-09-03', hasta: '2026-12-03' })
  // 03:00 UTC todavía es el día anterior en Mazatlán
  assert.deepEqual(ventana(new Date('2026-12-03T03:00:00Z')), { desde: '2026-09-02', hasta: '2026-12-02' })
  // fin de mes: no se desborda al mes siguiente; y cruza de año
  assert.deepEqual(ventana(new Date('2026-05-31T19:00:00Z')), { desde: '2026-02-28', hasta: '2026-05-31' })
  assert.deepEqual(ventana(new Date('2027-01-15T19:00:00Z')), { desde: '2026-10-15', hasta: '2027-01-15' })
})

test('solo cuenta movimientos con concepto y categoría dentro de la ventana', () => {
  const r = contar(leerRespaldo(respaldo([
    mov('TRANSPORTE', '2026-12-03'), mov('TRANSPORTE', '2026-09-04'), mov('OTROS_GASTOS', '2026-11-01'),
    mov('TRANSPORTE', '2026-09-03'), // justo fuera
    mov('TRANSPORTE', '2026-12-04'), // posterior al respaldo
    mov('SALUD', '2026-11-01', null), mov('SALUD', '2026-11-01', '   '),
    mov(null, '2026-11-01', SECRETO, { tipo: 'PAGO_DEUDA' }), mov(SECRETO, '2026-11-01'),
  ])))
  assert.equal(r.total, 3)
  assert.equal(r.porCategoria.TRANSPORTE, 2)
  assert.equal(r.porCategoria.OTROS_GASTOS, 1)
  assert.equal(r.porCategoria.SALUD, 0)
})

test('los umbrales: 300 en total y 20 por categoría', () => {
  const muchos = (categoria, n) => Array.from({ length: n }, () => mov(categoria, '2026-11-01'))
  const justo = contar(leerRespaldo(respaldo([...muchos('ALIMENTACION', 280), ...muchos('TRANSPORTE', 20)])))
  assert.equal(justo.totalCumple, true)
  assert.deepEqual(justo.suficientes, ['ALIMENTACION', 'TRANSPORTE'])
  const corto = contar(leerRespaldo(respaldo([...muchos('ALIMENTACION', 280), ...muchos('TRANSPORTE', 19)])))
  assert.equal(corto.totalCumple, false)
  assert.deepEqual(corto.suficientes, ['ALIMENTACION'])
  assert.match(informe(corto), /NO alcanza/)
  // 300 solo en «Otros» no habilita nada: ninguna categoría sugerible llega
  assert.match(informe(contar(leerRespaldo(respaldo(muchos('OTROS_GASTOS', 300))))), /queda la línea base/)
})

test('un archivo que no es un respaldo o está alterado se rechaza con un mensaje fijo', () => {
  const bueno = respaldo([mov('SALUD', '2026-11-01')])
  const alterado = Buffer.from(bueno)
  alterado[alterado.length - 5] ^= 1
  for (const bytes of [Buffer.from(SECRETO), Buffer.from(SECRETO + '\n' + SECRETO), alterado, bueno.subarray(0, bueno.length - 3)]) {
    assert.throws(() => leerRespaldo(bytes), (e) => e instanceof ArchivoNoValido && !e.message.includes('FICTICIO'))
  }
})

test('ejecutado como guion imprime solo conteos: ni conceptos ni importes, tampoco al fallar', () => {
  const dir = mkdtempSync(path.join(os.tmpdir(), 'finsana-conteo-'))
  try {
    const bueno = path.join(dir, 'ficticio.finsana')
    writeFileSync(bueno, respaldo([mov('SALUD', '2026-11-01'), mov(SECRETO, '2026-11-01')]))
    const salida = execFileSync(process.execPath, [GUION, bueno], { encoding: 'utf8' })
    assert.match(salida, /SALUD\s+1/)
    for (const prohibido of ['FICTICIO', '98765', '2026-11-01']) assert.ok(!salida.includes(prohibido), prohibido)
    const malo = path.join(dir, 'malo.finsana')
    writeFileSync(malo, `{"formato": ${SECRETO}\n`)
    const r = spawnSync(process.execPath, [GUION, malo], { encoding: 'utf8' })
    assert.equal(r.status, 1)
    assert.ok(!(r.stdout + r.stderr).includes('FICTICIO'))
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
})
