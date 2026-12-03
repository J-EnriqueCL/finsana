import { afterEach, describe, expect, it, vi } from 'vitest'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { FormularioMovimiento } from './FormularioMovimiento'
import type { Movimiento } from '../api/tipos'

/** Alcance D: la sugerencia solo existe con la capacidad `sugerencia`, y verla no cambia la categoría elegida. */
const CATEGORIAS = [
  { codigo: 'TRANSPORTE', tipo: 'GASTO' as const },
  { codigo: 'ALIMENTACION', tipo: 'GASTO' as const },
]

const formulario = (concepto: string, categoria: string) =>
  renderToStaticMarkup(
    createElement(FormularioMovimiento, {
      inicial: { id: 1, tipo: 'GASTO', monto: '10.00', fecha: '2026-12-03', categoria, deudaId: null, concepto } as unknown as Movimiento,
      fechaNegocio: '2026-12-03',
      categorias: CATEGORIAS,
      alCancelar: () => {},
      alGuardar: () => {},
    }),
  )

const conCapacidades = (c: unknown) => vi.stubGlobal('window', { finsanaCapacidades: c })

afterEach(() => vi.unstubAllGlobals())

describe('sugerencia de categoría en el formulario', () => {
  it('sin la capacidad no hay sugerencia', () => {
    for (const c of [undefined, { personalizacion: true }, { personalizacion: true, sugerencia: 'true' }, { sugerencia: true }]) {
      conCapacidades(c)
      expect(formulario('Gasolina', 'ALIMENTACION'), JSON.stringify(c)).not.toContain('Sugerido')
    }
  })

  it('con la capacidad la muestra, y la categoría elegida sigue siendo la de antes', () => {
    conCapacidades({ personalizacion: true, sugerencia: true })
    const h = formulario('Gasolina', 'ALIMENTACION')
    expect(h).toContain('Sugerido: Transporte')
    expect(h).toContain('<option value="ALIMENTACION" selected="">')
    expect(h).not.toContain('<option value="TRANSPORTE" selected="">')
    expect(h).not.toMatch(/<button[^>]*disabled=""[^>]*>Usar</)
  })

  it('si ya está elegida, el botón queda desactivado', () => {
    conCapacidades({ personalizacion: true, sugerencia: true })
    expect(formulario('Gasolina', 'TRANSPORTE')).toMatch(/<button[^>]*disabled=""[^>]*>Usar</)
  })

  it('un concepto sin palabras conocidas no muestra nada', () => {
    conCapacidades({ personalizacion: true, sugerencia: true })
    expect(formulario('Regalo', 'ALIMENTACION')).not.toContain('Sugerido')
  })
})
