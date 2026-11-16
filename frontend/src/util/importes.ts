import type { Decimal } from '../api/tipos'

/**
 * Aritmética EXACTA con importes de hasta 2 decimales, en centavos enteros (`bigint`): nunca pasa por `number`, así que no hay
 * errores de redondeo. Solo sirve para armar y comprobar lo que la persona escribe en pantalla (por ejemplo, sumar lo que marcó);
 * las fórmulas financieras siguen en el núcleo.
 */

const FORMATO = /^-?\d{1,12}(\.\d{1,2})?$/

export function aCentavos(valor: Decimal): bigint | null {
  const v = valor.trim().replace(',', '.')
  if (!FORMATO.test(v)) return null
  const negativo = v.startsWith('-')
  const [enteros, decimales = ''] = v.replace('-', '').split('.')
  const c = BigInt(enteros) * 100n + BigInt(decimales.padEnd(2, '0'))
  return negativo ? -c : c
}

export function deCentavos(c: bigint): Decimal {
  const negativo = c < 0n
  const abs = negativo ? -c : c
  const enteros = abs / 100n
  const decimales = String(abs % 100n).padStart(2, '0')
  return `${negativo ? '-' : ''}${enteros}.${decimales}`
}

/** Suma de importes; `null` si alguno no es un importe válido. */
export function sumar(...valores: Decimal[]): Decimal | null {
  let total = 0n
  for (const v of valores) {
    const c = aCentavos(v)
    if (c === null) return null
    total += c
  }
  return deCentavos(total)
}

export function restar(a: Decimal, b: Decimal): Decimal | null {
  const x = aCentavos(a)
  const y = aCentavos(b)
  return x === null || y === null ? null : deCentavos(x - y)
}

export function esCero(valor: Decimal): boolean {
  return aCentavos(valor) === 0n
}

export function esPositivo(valor: Decimal): boolean {
  const c = aCentavos(valor)
  return c !== null && c > 0n
}

export function esMayor(a: Decimal, b: Decimal): boolean {
  const x = aCentavos(a)
  const y = aCentavos(b)
  return x !== null && y !== null && x > y
}

/** Dos importes iguales aunque estén escritos distinto («150» y «150.00»). */
export function sonIguales(a: Decimal, b: Decimal): boolean {
  const x = aCentavos(a)
  const y = aCentavos(b)
  return x !== null && y !== null && x === y
}

/**
 * Activos totales = dinero líquido + inversiones + otros bienes. La reserva de emergencia NO se suma: es una parte del dinero
 * líquido (lo que se debe, tampoco: son pasivos).
 */
export function activosTotales(liquido: Decimal, inversiones: Decimal, otrosBienes: Decimal): Decimal | null {
  return sumar(liquido, inversiones, otrosBienes)
}

/** «Otros bienes» implícitos en una posición ya guardada: totales − líquidos − inversiones (`null` si no cuadra). */
export function otrosBienesDe(totales: Decimal, liquidos: Decimal, inversiones: Decimal): Decimal | null {
  const t = aCentavos(totales)
  const l = aCentavos(liquidos)
  const i = aCentavos(inversiones)
  if (t === null || l === null || i === null) return null
  const otros = t - l - i
  return otros < 0n ? null : deCentavos(otros)
}
