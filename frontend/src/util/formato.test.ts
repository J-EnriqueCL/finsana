import { describe, expect, it } from 'vitest'
import { bytesUtf8, conPunto, mesDe, normalizarImporte, normalizarTasa, ultimoDiaDelMes, listaDeMeses, mesAnterior } from './formato'

// NO EJECUTADAS todavía: en la máquina de desarrollo no hay Node (ver docs/ESTADO.md, sección 5d).

describe('formato', () => {
  it('normaliza importes con coma o punto y rechaza lo que el backend rechazaría', () => {
    expect(normalizarImporte(' 150,5 ')).toBe('150.5')
    expect(normalizarImporte('0.99')).toBe('0.99')
    expect(normalizarImporte('1234567890123')).toBeNull() // 13 enteros
    expect(normalizarImporte('1.234')).toBeNull() // 3 decimales
    expect(normalizarImporte('-5')).toBeNull()
    expect(normalizarImporte('')).toBeNull()
    expect(normalizarImporte('abc')).toBeNull()
  })
  it('normaliza tasas de hasta 4 enteros y 2 decimales', () => {
    expect(normalizarTasa('12,5')).toBe('12.5')
    expect(normalizarTasa('12345')).toBeNull()
  })
  it('calcula el último día de cada mes, incluido febrero bisiesto', () => {
    expect(ultimoDiaDelMes('2026-10')).toBe('2026-10-31')
    expect(ultimoDiaDelMes('2026-02')).toBe('2026-02-28')
    expect(ultimoDiaDelMes('2028-02')).toBe('2028-02-29')
  })
  it('extrae el mes de una fecha', () => {
    expect(mesDe('2026-11-03')).toBe('2026-11')
  })
  it('cuenta bytes UTF-8, no caracteres (límite de 72 de bcrypt)', () => {
    expect(bytesUtf8('ñ'.repeat(36))).toBe(72)
    expect(bytesUtf8('ñ'.repeat(37))).toBe(74)
  })

  it('mesAnterior cruza el año y las listas de meses se leen en español', () => {
    expect(mesAnterior('2026-11')).toBe('2026-10')
    expect(mesAnterior('2026-01')).toBe('2025-12')
    expect(listaDeMeses(['2026-07', '2026-08', '2026-09'])).toBe('julio, agosto y septiembre')
    expect(listaDeMeses(['2026-07'])).toBe('julio')
  })
})

describe("conPunto", () => {
  it("añade el punto final solo si falta: la hora «a.m.» ya lo trae", () => {
    expect(conPunto("20 nov 2026, 1:46 a.m.")).toBe("20 nov 2026, 1:46 a.m.")
    expect(conPunto("20 nov 2026, 13:46")).toBe("20 nov 2026, 13:46.")
    expect(conPunto("Listo")).toBe("Listo.")
  })
})
