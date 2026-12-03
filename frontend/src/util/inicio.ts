import type { Decimal } from '../api/tipos'

/**
 * Textos y ayudas de presentación de la pantalla de Inicio. NO calculan nada financiero: los importes y el resultado del mes
 * los calcula la capa de datos; aquí solo se decide cómo mostrarlos.
 */

/** ¿La cadena decimal es negativa? (`-0.00` no lo es.) Se decide sobre el texto, sin pasar por `number`. */
export function esNegativo(valor: Decimal): boolean {
  const v = valor.trim()
  return v.startsWith('-') && /[1-9]/.test(v)
}

export const EXPLICACION_RESULTADO = 'Ingresos menos gastos y pagos de deuda registrados'
export const AVISO_RESULTADO_NEGATIVO = 'Tus salidas superan tus ingresos registrados'

/** Tamaño de la cifra principal según su longitud, para que un importe enorme no desborde la tarjeta. */
export function claseCifra(textoMostrado: string): '' | 'media' | 'larga' {
  const n = textoMostrado.length
  if (n > 17) return 'larga'
  if (n > 12) return 'media'
  return ''
}

/** «Hasta ahora» solo mientras el mes sigue abierto: las cifras todavía pueden cambiar. */
export function esHastaAhora(estado: string): boolean {
  return estado === 'ABIERTO'
}
