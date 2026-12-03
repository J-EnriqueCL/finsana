// Genera tres respaldos FICTICIOS (volumen bajo, medio y alto) para ejercitar `contar-conceptos.mjs` (docs/propuesta-umbral-d2.md).
// Solo llevan la tabla `movimiento`: sirven para contar, NO para restaurarlos en la app. El reparto por categoría es inventado, no medido.
// Es determinista: la misma ejecución produce los mismos archivos. Uso: node herramientas/generar-respaldos-ficticios.mjs <carpeta-de-salida>
import { createHash } from 'node:crypto'
import { mkdirSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { pathToFileURL } from 'node:url'

export const CREADO_EN = '2026-12-03T19:00:00Z'

/** Reparto supuesto, en tantos por ciento de los movimientos con concepto. */
export const REPARTO = {
  ALIMENTACION: 35, TRANSPORTE: 20, SERVICIOS: 10, ENTRETENIMIENTO: 10, OTROS_GASTOS: 8, SALUD: 5, SALARIO: 4, VIVIENDA: 3, EDUCACION: 3, NEGOCIO: 1, OTROS_INGRESOS: 1,
}

/** Movimientos con concepto dentro de la ventana de tres meses. */
export const VOLUMENES = { bajo: 100, medio: 400, alto: 1500 }

const INGRESOS = new Set(['SALARIO', 'NEGOCIO', 'OTROS_INGRESOS'])
const DIA = 86_400_000

function movimiento(categoria, diasAtras, concepto) {
  const fecha = new Date(Date.parse(CREADO_EN) - diasAtras * DIA).toISOString().slice(0, 10)
  return { tipo: INGRESOS.has(categoria) ? 'INGRESO' : 'GASTO', categoria, fecha, concepto, monto: '10.00' }
}

export function movimientos(conConcepto) {
  const lista = []
  for (const [categoria, pct] of Object.entries(REPARTO)) {
    const n = Math.round((conConcepto * pct) / 100)
    for (let i = 0; i < n; i++) lista.push(movimiento(categoria, i % 85, `ficticio ${categoria} ${i}`))
  }
  // Relleno que NO debe contarse: sin concepto (la mitad de los anteriores) y con concepto fuera de la ventana (una cuarta parte).
  for (let i = 0; i < conConcepto / 2; i++) lista.push(movimiento('ALIMENTACION', i % 85, null))
  for (let i = 0; i < conConcepto / 4; i++) lista.push(movimiento('TRANSPORTE', 120 + (i % 60), `ficticio antiguo ${i}`))
  return lista
}

export function respaldo(lista) {
  const cuerpo = Buffer.from(JSON.stringify({ tablas: { movimiento: lista }, secuencias: {} }))
  const encabezado = { formato: 'finsana-respaldo', version: 1, esquema: 5, creadoEn: CREADO_EN, bytesCuerpo: cuerpo.length, huellaCuerpo: createHash('sha256').update(cuerpo).digest('hex') }
  return Buffer.concat([Buffer.from(JSON.stringify(encabezado) + '\n'), cuerpo])
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const salida = process.argv[2]
  if (!salida) {
    console.error('Uso: node herramientas/generar-respaldos-ficticios.mjs <carpeta-de-salida>')
    process.exit(1)
  }
  mkdirSync(salida, { recursive: true })
  for (const [nombre, n] of Object.entries(VOLUMENES)) {
    const archivo = path.join(salida, `ficticio-${nombre}.finsana`)
    writeFileSync(archivo, respaldo(movimientos(n)))
    console.log(`${archivo}: ${n} movimientos con concepto en la ventana (reparto supuesto)`)
  }
}
