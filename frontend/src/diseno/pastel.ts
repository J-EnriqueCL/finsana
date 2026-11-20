import type { Activo, CategoriaTotal } from '../api/tipos'
import { aCentavos, deCentavos } from '../util/importes'
import { etiqueta } from '../util/formato'

/**
 * Datos de la dona «¿A dónde fue tu dinero este mes?». SOLO PRESENTACIÓN: reparte las salidas que ya entregó la capa de datos (gastos por categoría y pagos de
 * deuda) en porciones. No calcula nada financiero: los importes que se muestran son las cadenas originales y la única cifra derivada es el porcentaje de cada
 * porción, hecho en centavos enteros (nunca por `number`) para que sumen 100 %.
 *
 * Reglas:
 * - Solo salidas: los ingresos nunca entran (no son parte de «a dónde fue»).
 * - Los pagos de deuda son una porción aparte y siempre con nombre propio (cuentan dentro del máximo).
 * - Máximo `MAX_PORCIONES` porciones con nombre; lo demás se junta en «Otras», que va siempre al final.
 * - Orden de mayor a menor (el mismo en la dona y en la leyenda).
 * - Si las porciones no suman exactamente las salidas totales del mes, NO se dibuja (devuelve `null`): nunca se muestra una gráfica que no cuadra.
 */
export const MAX_PORCIONES = 5

/**
 * Nombre del color (el final de un token `--c-*` de la hoja de estilos), no un valor: así sigue el tema claro u oscuro. Cada categoría de gasto tiene SIEMPRE el
 * mismo color (en la dona, en la leyenda y en las filas de movimientos), no uno según su lugar en el orden. Una categoría que no se conoce usa el de «Otras».
 */
export type ColorDePorcion =
  | 'vivienda'
  | 'alimentacion'
  | 'transporte'
  | 'servicios'
  | 'salud'
  | 'educacion'
  | 'entretenimiento'
  | 'otros-gastos'
  | 'deuda'
  | 'otras'
  | 'activo-liquido'
  | 'activo-inversion'
  | 'activo-inmueble'
  | 'activo-vehiculo'
  | 'activo-otro'
const COLOR_POR_CATEGORIA: Record<string, ColorDePorcion> = {
  VIVIENDA: 'vivienda',
  ALIMENTACION: 'alimentacion',
  TRANSPORTE: 'transporte',
  SERVICIOS: 'servicios',
  SALUD: 'salud',
  EDUCACION: 'educacion',
  ENTRETENIMIENTO: 'entretenimiento',
  OTROS_GASTOS: 'otros-gastos',
}
const COLOR_POR_TIPO_DE_ACTIVO: Record<string, ColorDePorcion> = {
  LIQUIDO: 'activo-liquido',
  INVERSION: 'activo-inversion',
  INMUEBLE: 'activo-inmueble',
  VEHICULO: 'activo-vehiculo',
  OTRO: 'activo-otro',
}
export const TOKENS_DE_COLOR: readonly ColorDePorcion[] = [...new Set(Object.values(COLOR_POR_CATEGORIA)), 'deuda', 'otras']
export const TOKENS_DE_ACTIVO: readonly ColorDePorcion[] = Object.values(COLOR_POR_TIPO_DE_ACTIVO)

/** El color de un tipo de activo. Misma paleta que la dona de salidas (ver los tokens `--c-activo-*`); un tipo que no se conoce usa el de «Otras». */
export function colorDeActivo(tipo: string | null | undefined): ColorDePorcion {
  return (tipo && COLOR_POR_TIPO_DE_ACTIVO[tipo]) || 'otras'
}

export function colorDeCategoria(codigo: string | null | undefined): ColorDePorcion {
  return (codigo && COLOR_POR_CATEGORIA[codigo]) || 'otras'
}

/** El color de un movimiento: pagos de deuda con el suyo, gastos con el de su categoría. Los ingresos no entran en la dona y se quedan con el verde de siempre. */
export function colorDeMovimiento(tipo: string, categoria: string | null | undefined): ColorDePorcion | 'ingreso' {
  if (tipo === 'INGRESO') return 'ingreso'
  if (tipo === 'PAGO_DEUDA') return 'deuda'
  return colorDeCategoria(categoria)
}

export interface Porcion {
  clave: string
  nombre: string
  /** `CATEGORIA` es una porción con nombre propio: una categoría de gasto o un tipo de activo. */
  tipo: 'CATEGORIA' | 'DEUDA' | 'OTRAS'
  /** El importe tal como lo entregó la capa de datos (o la suma exacta en centavos, en «Otras»). */
  importe: string
  centavos: bigint
  /** Entero; los de todas las porciones suman 100. */
  porcentaje: number
  /** «37 %», o «<1 %» si es menos del uno por ciento. */
  porcentajeTexto: string
  color: ColorDePorcion
  /** Solo en «Otras»: las categorías que junta, de mayor a menor. */
  incluye: Array<{ nombre: string; importe: string }>
}

export interface Pastel {
  /** El total repartido, tal como lo entregó la capa de datos (las salidas del mes, o todo lo que tienes). */
  total: string
  porciones: Porcion[]
}
export type PastelDeSalidas = Pastel

interface Candidata {
  clave: string
  nombre: string
  tipo: 'CATEGORIA' | 'DEUDA'
  centavos: bigint
  importe: string
}

const mayorPrimero = (a: Candidata, b: Candidata) => (a.centavos === b.centavos ? a.nombre.localeCompare(b.nombre, 'es') : a.centavos > b.centavos ? -1 : 1)

export function textoDePorcentaje(porcentaje: number): string {
  return porcentaje === 0 ? '<1 %' : `${porcentaje} %`
}

/** Porcentajes enteros que suman exactamente 100 (método del resto mayor), en centavos enteros. */
export function porcentajesQueSuman100(centavos: bigint[]): number[] {
  const total = centavos.reduce((s, c) => s + c, 0n)
  if (total <= 0n) return centavos.map(() => 0)
  const base = centavos.map((c) => Number((c * 100n) / total))
  const resto = centavos.map((c, i) => ({ i, r: (c * 100n) % total }))
  let faltan = 100 - base.reduce((s, b) => s + b, 0)
  resto.sort((a, b) => (a.r === b.r ? a.i - b.i : a.r > b.r ? -1 : 1))
  for (const { i } of resto) {
    if (faltan <= 0) break
    base[i] += 1
    faltan -= 1
  }
  return base
}

export function pastelDeSalidas(categorias: readonly CategoriaTotal[], pagosDeDeuda: string, salidasTotales: string): PastelDeSalidas | null {
  const gastos: Candidata[] = []
  for (const c of categorias) {
    if (c.tipo !== 'GASTO') continue
    const centavos = aCentavos(c.total)
    if (centavos === null) return null
    if (centavos > 0n) gastos.push({ clave: c.categoria, nombre: etiqueta(c.categoria), tipo: 'CATEGORIA', centavos, importe: c.total })
  }
  const deuda = aCentavos(pagosDeDeuda)
  const total = aCentavos(salidasTotales)
  if (deuda === null || total === null || total <= 0n) return null
  const suma = gastos.reduce((s, g) => s + g.centavos, 0n) + (deuda > 0n ? deuda : 0n)
  if (suma !== total) return null

  gastos.sort(mayorPrimero)
  const hayDeuda = deuda > 0n
  const conNombre = Math.max(0, MAX_PORCIONES - (hayDeuda ? 1 : 0))
  const visibles = gastos.slice(0, conNombre)
  const resto = gastos.slice(conNombre)

  const candidatas: Candidata[] = [...visibles]
  if (hayDeuda) candidatas.push({ clave: 'PAGOS_DE_DEUDA', nombre: 'Pagos de deuda', tipo: 'DEUDA', centavos: deuda, importe: pagosDeDeuda })
  candidatas.sort(mayorPrimero)

  const porciones: Porcion[] = candidatas.map((c) => ({
    clave: c.clave,
    nombre: c.nombre,
    tipo: c.tipo,
    importe: c.importe,
    centavos: c.centavos,
    porcentaje: 0,
    porcentajeTexto: '',
    color: c.tipo === 'DEUDA' ? 'deuda' : colorDeCategoria(c.clave),
    incluye: [],
  }))
  if (resto.length > 0) {
    const centavos = resto.reduce((s, g) => s + g.centavos, 0n)
    porciones.push({
      clave: 'OTRAS',
      nombre: 'Otras',
      tipo: 'OTRAS',
      importe: deCentavos(centavos),
      centavos,
      porcentaje: 0,
      porcentajeTexto: '',
      color: 'otras',
      incluye: resto.map((g) => ({ nombre: g.nombre, importe: g.importe })),
    })
  }
  const pct = porcentajesQueSuman100(porciones.map((p) => p.centavos))
  porciones.forEach((p, i) => {
    p.porcentaje = pct[i]
    p.porcentajeTexto = textoDePorcentaje(pct[i])
  })
  return { total: salidasTotales, porciones }
}

/** La alternativa en texto de la dona, con todas las cifras (para quien no la ve): «Salidas del mes 9,650.00: Vivienda 4,800.00 (50 %), …». */
export function textoAccesibleDelPastel(p: Pastel, importe: (valor: string) => string, encabezado = 'Salidas del mes'): string {
  const partes = p.porciones.map((x) => `${x.nombre} ${importe(x.importe)} (${x.porcentajeTexto})`)
  return `${encabezado} ${importe(p.total)}, repartidas así: ${partes.join('; ')}.`
}

/**
 * Datos de la dona «Lo que tienes» de «Mis cuentas» (P4): los activos registrados, agrupados por TIPO. Usa la LISTA de activos, no los saldos declarados.
 * Mismas reglas que la dona de salidas: máximo `MAX_PORCIONES` porciones con nombre más «Otras» al final, de mayor a menor, porcentajes enteros que suman 100,
 * colores fijos por tipo y, si las porciones no suman exactamente lo que la capa de datos dice que tienes (`activosTotales`), NO se dibuja (`null`).
 * El importe de cada tipo es la suma EXACTA, en centavos enteros, de los activos de ese tipo; nada pasa por `number`.
 */
const NOMBRE_DE_TIPO_DE_ACTIVO: Record<string, string> = {
  LIQUIDO: 'Dinero',
  INVERSION: 'Inversiones',
  INMUEBLE: 'Inmuebles',
  VEHICULO: 'Vehículos',
  OTRO: 'Otros bienes',
}

const conMayuscula = (t: string) => t.charAt(0).toUpperCase() + t.slice(1)

export function pastelDeActivos(activos: readonly Pick<Activo, 'tipo' | 'valor'>[], activosTotales: string): Pastel | null {
  const total = aCentavos(activosTotales)
  if (total === null || total <= 0n) return null
  const porTipo = new Map<string, bigint>()
  for (const a of activos) {
    const c = aCentavos(a.valor)
    if (c === null || c < 0n) return null
    porTipo.set(a.tipo, (porTipo.get(a.tipo) ?? 0n) + c)
  }
  const candidatas: Candidata[] = [...porTipo.entries()]
    .filter(([, c]) => c > 0n)
    .map(([tipo, centavos]) => ({ clave: tipo, nombre: NOMBRE_DE_TIPO_DE_ACTIVO[tipo] ?? conMayuscula(etiqueta(tipo)), tipo: 'CATEGORIA', centavos, importe: deCentavos(centavos) }))
  if (candidatas.reduce((s, c) => s + c.centavos, 0n) !== total) return null

  candidatas.sort(mayorPrimero)
  const visibles = candidatas.slice(0, MAX_PORCIONES)
  const resto = candidatas.slice(MAX_PORCIONES)
  const porciones: Porcion[] = visibles.map((c) => ({
    clave: c.clave,
    nombre: c.nombre,
    tipo: 'CATEGORIA',
    importe: c.importe,
    centavos: c.centavos,
    porcentaje: 0,
    porcentajeTexto: '',
    color: colorDeActivo(c.clave),
    incluye: [],
  }))
  if (resto.length > 0) {
    const centavos = resto.reduce((s, c) => s + c.centavos, 0n)
    porciones.push({ clave: 'OTRAS', nombre: 'Otras', tipo: 'OTRAS', importe: deCentavos(centavos), centavos, porcentaje: 0, porcentajeTexto: '', color: 'otras', incluye: resto.map((c) => ({ nombre: c.nombre, importe: c.importe })) })
  }
  const pct = porcentajesQueSuman100(porciones.map((p) => p.centavos))
  porciones.forEach((p, i) => {
    p.porcentaje = pct[i]
    p.porcentajeTexto = textoDePorcentaje(pct[i])
  })
  return { total: activosTotales, porciones }
}

/**
 * ¿Hay dona de activos para «Mis cuentas»? Solo si ya se leyó la lista de activos y la posición, y las porciones cuadran con lo que tienes. Con Inversiones
 * apagado en el perfil NO: queda el panorama de siempre, que oculta esa fila (no se muestra un tipo que la persona apagó).
 */
export function pastelDelPanorama(activos: readonly Pick<Activo, 'tipo' | 'valor'>[] | null, activosTotales: string | null, inversionesActivas: boolean): Pastel | null {
  if (!inversionesActivas || activos === null || activosTotales === null) return null
  return pastelDeActivos(activos, activosTotales)
}
