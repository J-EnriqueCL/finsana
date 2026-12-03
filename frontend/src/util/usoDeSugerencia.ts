import type { TipoMovimiento } from '../api/tipos'

/** Lo que se suma a los contadores del teléfono (alcance D, P3 opción A): solo dos sí/no; nunca el concepto ni la categoría. */
export interface RegistroDeSugerencia {
  mostrada: boolean
  aceptada: boolean
}

/** Los números guardados en el teléfono. */
export interface ContadoresDeSugerencia {
  conConcepto: number
  mostradas: number
  aceptadas: number
}

/**
 * Qué registrar al GUARDAR un movimiento, o `null` si no cuenta: solo movimientos NUEVOS de ingreso o gasto con concepto (en los pagos de deuda nunca
 * hay sugerencia). «Aceptada» = había una sugerencia a la vista y el movimiento se guarda con esa categoría, se haya tocado «Usar» o elegido en la lista.
 */
export function registroDeSugerencia(m: {
  editando: boolean
  tipo: TipoMovimiento
  concepto: string
  categoria: string
  sugerida: string | null
}): RegistroDeSugerencia | null {
  if (m.editando || m.tipo === 'PAGO_DEUDA' || !m.concepto.trim()) return null
  const mostrada = m.sugerida !== null
  return { mostrada, aceptada: mostrada && m.categoria === m.sugerida }
}

/** Aceptadas por cada movimiento nuevo con concepto, en porcentaje entero; `null` si todavía no hay ninguno (no es 0 %). */
export function porcentajeAceptadas(c: ContadoresDeSugerencia): number | null {
  return c.conConcepto > 0 ? Math.round((c.aceptadas * 100) / c.conConcepto) : null
}
