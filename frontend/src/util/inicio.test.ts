import { describe, expect, it } from 'vitest'
import { claseCifra, esHastaAhora, esNegativo } from './inicio'
import { mostrarImporte } from './formato'

describe('esNegativo', () => {
  it('distingue negativos reales de cero y de positivos, sobre el texto', () => {
    expect(esNegativo('-2000.00')).toBe(true)
    expect(esNegativo('-0.01')).toBe(true)
    expect(esNegativo('-0.00')).toBe(false)
    expect(esNegativo('0.00')).toBe(false)
    expect(esNegativo('5500.00')).toBe(false)
  })
})

describe('claseCifra', () => {
  it('reduce la cifra principal cuando el importe es largo', () => {
    expect(claseCifra(mostrarImporte('1234.50'))).toBe('')
    expect(claseCifra(mostrarImporte('123456789.45'))).toBe('media')
    expect(claseCifra(mostrarImporte('999999999999.99'))).toBe('larga')
    expect(claseCifra(mostrarImporte('-999999999999.99'))).toBe('larga')
  })
})

describe('esHastaAhora', () => {
  it('solo un mes abierto lleva «Hasta ahora»', () => {
    expect(esHastaAhora('ABIERTO')).toBe(true)
    expect(esHastaAhora('CERRADO')).toBe(false)
  })
})
