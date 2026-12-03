import { describe, expect, it } from 'vitest'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { TarjetaDeSugerencias } from './UsoDeSugerencias'

const tarjeta = (conConcepto: number, mostradas: number, aceptadas: number) =>
  renderToStaticMarkup(createElement(TarjetaDeSugerencias, { contadores: { conConcepto, mostradas, aceptadas } }))

describe('tarjeta de sugerencias en «Mi perfil»', () => {
  it('muestra los tres números y las aceptadas por movimiento con concepto', () => {
    const h = tarjeta(8, 6, 2)
    expect(h).toContain('Movimientos nuevos con concepto: 8')
    expect(h).toContain('Sugerencias mostradas: 6')
    expect(h).toContain('Sugerencias aceptadas: 2')
    expect(h).toContain('Aceptadas por cada movimiento con concepto: 25 %')
  })

  it('sin movimientos no inventa un porcentaje', () => {
    const h = tarjeta(0, 0, 0)
    expect(h).toContain('todavía no hay datos')
    expect(h).not.toContain('%')
  })
})
