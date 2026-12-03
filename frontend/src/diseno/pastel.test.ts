import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import type { CategoriaTotal } from '../api/tipos'
import DonaDePorciones from '../components/DonaDePorciones'
import { mostrarImporte } from '../util/formato'
import {
  MAX_PORCIONES,
  TOKENS_DE_COLOR,
  colorDeCategoria,
  colorDeMovimiento,
  pastelDeSalidas,
  porcentajesQueSuman100,
  textoAccesibleDelPastel,
  textoDePorcentaje,
} from './pastel'

const gasto = (categoria: string, total: string): CategoriaTotal => ({ categoria, tipo: 'GASTO', esencial: true, total })
const ingreso = (categoria: string, total: string): CategoriaTotal => ({ categoria, tipo: 'INGRESO', esencial: false, total })

const MES = [
  ingreso('SALARIO', '18000.00'),
  gasto('VIVIENDA', '4800.00'),
  gasto('ALIMENTACION', '2100.00'),
  gasto('TRANSPORTE', '650.00'),
  gasto('ENTRETENIMIENTO', '900.00'),
]
// gastos de consumo 8 450.00 + pagos de deuda 1 200.00 = salidas 9 650.00
const pastel = () => pastelDeSalidas(MES, '1200.00', '9650.00')!

describe('dona de salidas: qué entra y cómo se reparte', () => {
  it('solo salidas: los ingresos nunca entran, y los pagos de deuda son una porción aparte', () => {
    const p = pastel()
    expect(p.porciones.map((x) => x.nombre)).toEqual(['Vivienda', 'Alimentación', 'Pagos de deuda', 'Entretenimiento', 'Transporte'])
    expect(p.porciones.some((x) => x.nombre === 'Salario')).toBe(false)
    expect(p.total).toBe('9650.00')
  })

  it('va de mayor a menor y los importes son las cadenas originales', () => {
    const p = pastel()
    const centavos = p.porciones.map((x) => x.centavos)
    expect(centavos).toEqual([...centavos].sort((a, b) => (a > b ? -1 : a < b ? 1 : 0)))
    expect(p.porciones[0].importe).toBe('4800.00')
    expect(p.porciones.find((x) => x.tipo === 'DEUDA')?.importe).toBe('1200.00')
  })

  it('los porcentajes son enteros y suman exactamente 100', () => {
    const p = pastel()
    expect(p.porciones.every((x) => Number.isInteger(x.porcentaje))).toBe(true)
    expect(p.porciones.reduce((s, x) => s + x.porcentaje, 0)).toBe(100)
  })

  it('el método del resto mayor reparte bien casos que redondeando fallarían', () => {
    // un tercio cada uno: redondear daría 33+33+33 = 99
    const t = porcentajesQueSuman100([100n, 100n, 100n])
    expect(t.reduce((a, b) => a + b, 0)).toBe(100)
    expect([...t].sort()).toEqual([33, 33, 34])
    expect(porcentajesQueSuman100([1n, 0n, 99n])).toEqual([1, 0, 99])
    expect(porcentajesQueSuman100([0n, 0n])).toEqual([0, 0])
  })

  it('menos del uno por ciento se escribe «<1 %», no «0 %»', () => {
    expect(textoDePorcentaje(0)).toBe('<1 %')
    expect(textoDePorcentaje(37)).toBe('37 %')
    const p = pastelDeSalidas([gasto('VIVIENDA', '10000.00'), gasto('SALUD', '0.50')], '0.00', '10000.50')!
    const salud = p.porciones.find((x) => x.clave === 'SALUD')!
    expect(salud.porcentaje).toBe(0)
    expect(salud.porcentajeTexto).toBe('<1 %')
    expect(p.porciones.reduce((s, x) => s + x.porcentaje, 0)).toBe(100)
  })
})

describe('dona de salidas: máximo de porciones y «Otras»', () => {
  const MUCHAS = [
    gasto('VIVIENDA', '5000.00'),
    gasto('ALIMENTACION', '3000.00'),
    gasto('TRANSPORTE', '2000.00'),
    gasto('SERVICIOS', '1000.00'),
    gasto('SALUD', '500.00'),
    gasto('EDUCACION', '300.00'),
    gasto('ENTRETENIMIENTO', '150.00'),
    gasto('OTROS_GASTOS', '50.00'),
  ]
  const TOTAL_MUCHAS = '12000.00'

  it('con muchas categorías: como máximo cinco con nombre, más «Otras» al final', () => {
    const p = pastelDeSalidas(MUCHAS, '0.00', TOTAL_MUCHAS)!
    expect(p.porciones.length).toBe(MAX_PORCIONES + 1)
    expect(p.porciones.slice(0, MAX_PORCIONES).map((x) => x.clave)).toEqual(['VIVIENDA', 'ALIMENTACION', 'TRANSPORTE', 'SERVICIOS', 'SALUD'])
    const otras = p.porciones[MAX_PORCIONES]
    expect(otras.tipo).toBe('OTRAS')
    expect(otras.nombre).toBe('Otras')
    expect(otras.importe).toBe('500.00') // 300 + 150 + 50, en centavos exactos
    expect(otras.incluye.map((x) => x.nombre)).toEqual(['Educación', 'Entretenimiento', 'Otros gastos'])
  })

  it('los pagos de deuda cuentan dentro del máximo y nunca se esconden en «Otras»', () => {
    const p = pastelDeSalidas(MUCHAS, '100.00', '12100.00')!
    expect(p.porciones.filter((x) => x.tipo !== 'OTRAS').length).toBe(MAX_PORCIONES)
    expect(p.porciones.some((x) => x.tipo === 'DEUDA')).toBe(true)
    expect(p.porciones.find((x) => x.tipo === 'DEUDA')?.nombre).toBe('Pagos de deuda')
    expect(p.porciones[p.porciones.length - 1].tipo).toBe('OTRAS')
    expect(p.porciones.reduce((s, x) => s + x.centavos, 0n)).toBe(1210000n)
  })

  it('con cinco categorías o menos no hay «Otras»', () => {
    expect(pastel().porciones.some((x) => x.tipo === 'OTRAS')).toBe(false)
  })
})

describe('dona de salidas: nunca se dibuja algo que no cuadra', () => {
  it('si las porciones no suman las salidas totales, no hay dona', () => {
    expect(pastelDeSalidas(MES, '1200.00', '9650.01')).toBeNull()
    expect(pastelDeSalidas(MES, '0.00', '9650.00')).toBeNull()
  })
  it('sin salidas, o con importes que no son importes, tampoco', () => {
    expect(pastelDeSalidas([ingreso('SALARIO', '100.00')], '0.00', '0.00')).toBeNull()
    expect(pastelDeSalidas([gasto('VIVIENDA', 'abc')], '0.00', '10.00')).toBeNull()
    expect(pastelDeSalidas([gasto('VIVIENDA', '10.00')], 'xx', '10.00')).toBeNull()
  })
  it('solo deuda, o solo gastos, también cuadran', () => {
    const d = pastelDeSalidas([ingreso('SALARIO', '500.00')], '300.00', '300.00')!
    expect(d.porciones.map((x) => x.tipo)).toEqual(['DEUDA'])
    expect(d.porciones[0].porcentaje).toBe(100)
    const g = pastelDeSalidas([gasto('SALUD', '40.00')], '0.00', '40.00')!
    expect(g.porciones.map((x) => x.tipo)).toEqual(['CATEGORIA'])
  })
})

describe('color de categoría', () => {
  it('cada categoría tiene siempre el mismo color, no uno según su lugar', () => {
    const a = pastelDeSalidas([gasto('VIVIENDA', '100.00'), gasto('SALUD', '50.00')], '0.00', '150.00')!
    const b = pastelDeSalidas([gasto('SALUD', '900.00'), gasto('VIVIENDA', '5.00')], '0.00', '905.00')!
    expect(a.porciones.find((x) => x.clave === 'SALUD')?.color).toBe('salud')
    expect(b.porciones.find((x) => x.clave === 'SALUD')?.color).toBe('salud')
    expect(a.porciones.find((x) => x.clave === 'VIVIENDA')?.color).toBe(b.porciones.find((x) => x.clave === 'VIVIENDA')?.color)
  })
  it('deuda con el suyo, una categoría desconocida con el de «Otras», y las filas usan los mismos', () => {
    expect(colorDeCategoria('NUEVA_CATEGORIA')).toBe('otras')
    expect(colorDeCategoria(null)).toBe('otras')
    expect(colorDeMovimiento('PAGO_DEUDA', null)).toBe('deuda')
    expect(colorDeMovimiento('GASTO', 'VIVIENDA')).toBe(colorDeCategoria('VIVIENDA'))
    expect(colorDeMovimiento('INGRESO', 'SALARIO')).toBe('ingreso')
    expect(new Set(TOKENS_DE_COLOR).size).toBe(TOKENS_DE_COLOR.length)
  })
})

describe('dona de salidas: la alternativa en texto y la leyenda', () => {
  it('la alternativa en texto lleva todas las cifras, con su porcentaje', () => {
    const t = textoAccesibleDelPastel(pastel(), mostrarImporte)
    expect(t).toContain('Salidas del mes 9,650.00')
    for (const x of pastel().porciones) {
      expect(t).toContain(x.nombre)
      expect(t).toContain(mostrarImporte(x.importe))
      expect(t).toContain(x.porcentajeTexto)
    }
  })

  it('el componente: la imagen tiene su texto, la leyenda lleva nombre, importe y porcentaje de cada porción, y nada está elegido al inicio', () => {
    const h = renderToStaticMarkup(createElement(DonaDePorciones, { pastel: pastel() }))
    expect(h).toContain('role="img"')
    expect(h).toContain('aria-label="Salidas del mes 9,650.00, repartidas así: ')
    for (const x of pastel().porciones) {
      expect(h).toContain(`data-porcion="${x.clave}"`)
      expect(h).toContain(mostrarImporte(x.importe))
      expect(h).toContain(x.porcentajeTexto)
    }
    expect(h.match(/aria-pressed="false"/g)?.length).toBe(pastel().porciones.length)
    expect(h).not.toContain('aria-pressed="true"')
    expect(h).toContain('Toca una porción para ver su detalle.')
    expect(h).toContain('aria-live="polite"')
  })

  it('cada fila de la leyenda es un botón (se toca) y los colores salen de los tokens del tema', () => {
    const h = renderToStaticMarkup(createElement(DonaDePorciones, { pastel: pastel() }))
    expect(h.match(/<button type="button"/g)?.length).toBe(pastel().porciones.length)
    expect(h).toContain('var(--c-vivienda)')
    expect(h).toContain('var(--c-deuda)')
    expect(h).not.toMatch(/#[0-9a-f]{6}/i) // ningún color escrito a mano
  })
})
