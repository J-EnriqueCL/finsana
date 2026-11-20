import { etiqueta, mostrarFecha } from './formato'

/** Lo mínimo de un movimiento que necesitan sus filas (Inicio y Movimientos). Solo presentación. */
interface DeFila {
  tipo: string
  categoria: string | null
  fecha: string
  concepto: string | null
}

export function tituloDeMovimiento(m: Pick<DeFila, 'tipo' | 'categoria'>): string {
  return etiqueta(m.categoria ?? m.tipo)
}

/**
 * Las partes del renglón de abajo de una fila: la fecha, el tipo (SOLO si el título no lo dice ya: un pago de deuda no tiene categoría y su título es
 * «Pago de deuda», así que repetirlo sobraba) y el concepto si lo hay.
 */
export function detalleDeMovimiento(m: DeFila): string[] {
  const partes: string[] = []
  partes.push(mostrarFecha(m.fecha))
  if (tituloDeMovimiento(m) !== etiqueta(m.tipo)) partes.push(etiqueta(m.tipo))
  if (m.concepto) partes.push(m.concepto)
  return partes
}
