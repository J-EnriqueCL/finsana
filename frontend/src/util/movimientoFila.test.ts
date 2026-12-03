import { describe, expect, it } from 'vitest'
import { detalleDeMovimiento, tituloDeMovimiento } from './movimientoFila'

const m = (o: Partial<{ tipo: string; categoria: string | null; fecha: string; concepto: string | null }>) => ({ tipo: 'GASTO', categoria: 'VIVIENDA', fecha: '2026-11-19', concepto: null, ...o })

describe('fila de movimiento', () => {
  it('un gasto con categoría: el título es la categoría y el detalle lleva la fecha y el tipo', () => {
    expect(tituloDeMovimiento(m({}))).toBe('Vivienda')
    expect(detalleDeMovimiento(m({}))).toEqual(['19/11/2026', 'Gasto'])
  })
  it('un pago de deuda no repite «Pago de deuda» en el detalle', () => {
    const p = m({ tipo: 'PAGO_DEUDA', categoria: null })
    expect(tituloDeMovimiento(p)).toBe('Pago de deuda')
    expect(detalleDeMovimiento(p)).toEqual(['19/11/2026'])
    expect(detalleDeMovimiento(p).join(' · ')).not.toMatch(/Pago de deuda/)
  })
  it('el concepto, si lo hay, va al final', () => {
    expect(detalleDeMovimiento(m({ concepto: 'Renta' }))).toEqual(['19/11/2026', 'Gasto', 'Renta'])
    expect(detalleDeMovimiento(m({ tipo: 'PAGO_DEUDA', categoria: null, concepto: 'Tarjeta' }))).toEqual(['19/11/2026', 'Tarjeta'])
  })
})
