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

describe('contadores visuales (rediseño, solo `prueba`)', () => {
  const visual = (conConcepto: number, mostradas: number, aceptadas: number) =>
    renderToStaticMarkup(createElement(TarjetaDeSugerencias, { contadores: { conConcepto, mostradas, aceptadas }, visual: true }))

  it('los tres números en grande, el porcentaje y su barra', () => {
    const h = visual(8, 6, 2)
    expect(h).toContain('<dt>Movimientos nuevos con concepto</dt><dd>8</dd>')
    expect(h).toContain('<dt>Sugerencias aceptadas</dt><dd>2</dd>')
    expect(h).toContain('<strong>25 %</strong>')
    expect(h).toContain('width:25%')
    expect(h).toContain('no se guarda el texto de ningún concepto')
  })

  it('sin datos dice «Aún no hay datos»: ni 0 % ni barra', () => {
    const h = visual(0, 0, 0)
    expect(h).toContain('Aún no hay datos')
    expect(h).not.toContain('%')
    expect(h).not.toContain('progreso-barra')
  })
})
