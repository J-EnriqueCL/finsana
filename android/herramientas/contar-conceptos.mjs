// Alcance D, fase D0 (docs/propuesta-alcance-d.md, P6 opción A): cuenta, desde un respaldo exportado de la app, cuántos movimientos tienen concepto y
// categoría en los últimos tres meses. Se ejecuta en SU computadora y SOLO IMPRIME CONTEOS: nunca conceptos, importes, nombres ni fechas de movimientos.
// No escribe ningún archivo ni usa la red. El respaldo NO está cifrado: guárdelo con cuidado y bórrelo cuando termine.
//
// Uso:  node herramientas/contar-conceptos.mjs <ruta-del-respaldo.finsana>
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

export const MINIMO_TOTAL = 300
export const MINIMO_POR_CATEGORIA = 20
export const MESES = 3
export const ZONA = 'America/Mazatlan'
/** Las categorías en las que la sugerencia puede aparecer (nunca «Otros»). */
export const CATEGORIAS_SUGERIBLES = ['VIVIENDA', 'ALIMENTACION', 'TRANSPORTE', 'SERVICIOS', 'SALUD', 'EDUCACION', 'ENTRETENIMIENTO', 'SALARIO', 'NEGOCIO']
const OTRAS = ['OTROS_GASTOS', 'OTROS_INGRESOS']

/** Los mensajes de error son fijos a propósito: los de `JSON.parse` citan trozos del archivo, y este guion no debe mostrar su contenido. */
export class ArchivoNoValido extends Error {}

function json(bytes, mensaje) {
  try {
    return JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes))
  } catch {
    throw new ArchivoNoValido(mensaje)
  }
}

export function leerRespaldo(bytes) {
  const salto = bytes.indexOf(0x0a)
  const noEs = 'El archivo no es un respaldo de FinSana sin cifrar.'
  if (salto <= 0) throw new ArchivoNoValido(noEs)
  const encabezado = json(bytes.subarray(0, salto), noEs)
  if (encabezado?.formato !== 'finsana-respaldo' || encabezado.version !== 1) throw new ArchivoNoValido(noEs)
  const cuerpo = bytes.subarray(salto + 1)
  if (encabezado.bytesCuerpo !== cuerpo.length || encabezado.huellaCuerpo !== createHash('sha256').update(cuerpo).digest('hex')) {
    throw new ArchivoNoValido('El respaldo está incompleto, dañado o fue modificado.')
  }
  const movimientos = json(cuerpo, 'El contenido del respaldo no es válido.')?.tablas?.movimiento
  const creadoEn = new Date(encabezado.creadoEn)
  if (!Array.isArray(movimientos) || Number.isNaN(creadoEn.getTime())) throw new ArchivoNoValido('El contenido del respaldo no es válido.')
  return { creadoEn, movimientos }
}

/** La ventana: los tres meses que terminan el día (en la zona de negocio) en que se creó el respaldo; `desde` queda excluido. */
export function ventana(creadoEn) {
  const hasta = new Intl.DateTimeFormat('en-CA', { timeZone: ZONA, year: 'numeric', month: '2-digit', day: '2-digit' }).format(creadoEn)
  const [a, m, d] = hasta.split('-').map(Number)
  const diasDelMes = new Date(Date.UTC(a, m - MESES, 0)).getUTCDate()
  const desde = new Date(Date.UTC(a, m - 1 - MESES, Math.min(d, diasDelMes))).toISOString().slice(0, 10)
  return { desde, hasta }
}

export function contar({ creadoEn, movimientos }) {
  const { desde, hasta } = ventana(creadoEn)
  const porCategoria = Object.fromEntries([...CATEGORIAS_SUGERIBLES, ...OTRAS].map((c) => [c, 0]))
  let total = 0
  for (const m of movimientos) {
    const conConcepto = typeof m?.concepto === 'string' && m.concepto.trim() !== ''
    // Solo se admiten los códigos del catálogo: así nada que venga del archivo puede acabar impreso.
    if (!conConcepto || !Object.hasOwn(porCategoria, m.categoria) || !(m.fecha > desde && m.fecha <= hasta)) continue
    porCategoria[m.categoria] += 1
    total += 1
  }
  const suficientes = CATEGORIAS_SUGERIBLES.filter((c) => porCategoria[c] >= MINIMO_POR_CATEGORIA)
  return { total, porCategoria, suficientes, totalCumple: total >= MINIMO_TOTAL }
}

export function informe(r) {
  const lineas = [`Movimientos con concepto y categoría en los ${MESES} meses anteriores al respaldo: ${r.total} (umbral: ${MINIMO_TOTAL})`, '']
  for (const [c, n] of Object.entries(r.porCategoria)) {
    const nota = CATEGORIAS_SUGERIBLES.includes(c) ? (n >= MINIMO_POR_CATEGORIA ? `llega a ${MINIMO_POR_CATEGORIA}` : `no llega a ${MINIMO_POR_CATEGORIA}`) : 'nunca se sugiere'
    lineas.push(`  ${c.padEnd(16)} ${String(n).padStart(5)}  (${nota})`)
  }
  lineas.push('')
  lineas.push(`Total: ${r.totalCumple ? 'ALCANZA' : 'NO alcanza'} el umbral. Categorías sugeribles con ${MINIMO_POR_CATEGORIA} o más: ${r.suficientes.length} de ${CATEGORIAS_SUGERIBLES.length}.`)
  lineas.push(r.totalCumple && r.suficientes.length > 0 ? 'Se podría considerar la fase D2 solo para las categorías que llegan.' : 'No se cumple la condición para la fase D2: queda la línea base.')
  return lineas.join('\n')
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    if (process.argv.length !== 3) throw new ArchivoNoValido('Uso: node herramientas/contar-conceptos.mjs <ruta-del-respaldo.finsana>')
    let bytes
    try {
      bytes = readFileSync(process.argv[2])
    } catch {
      throw new ArchivoNoValido('No se pudo leer el archivo indicado.')
    }
    console.log(informe(contar(leerRespaldo(bytes))))
  } catch (e) {
    console.error(e instanceof ArchivoNoValido ? e.message : 'Error inesperado al contar. No se muestra el detalle para no exponer datos del archivo.')
    process.exit(1)
  }
}
