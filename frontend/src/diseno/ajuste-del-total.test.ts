import { describe, expect, it } from 'vitest'
import fuenteDona from '../components/DonaDePorciones.tsx?raw'
import { HUECO_PORCENTAJE, escalaDeRenglones, escalaDelTotal, radioDelHueco } from './ajusteDelTotal'

/** ¿Quedan las esquinas de las cifras dentro del hueco (con 2 px de aire) tras escalar? */
const cabe = (m: { ancho: number; letra: number; desplazamiento: number; radio: number }, k: number) =>
  Math.hypot((k * m.ancho) / 2, Math.abs(m.desplazamiento) + (k * m.letra * 0.7) / 2) <= m.radio - 2 + 1e-9

describe('el total del centro de la dona cabe en el hueco', () => {
  it('el radio del hueco sale del gráfico dibujado (240 px: unos 71 px)', () => {
    expect(radioDelHueco(240, 240)).toBeCloseTo(71.3, 1)
    expect(radioDelHueco(200, 240)).toBeCloseTo(58.9, 1)
    expect(radioDelHueco(0, 0)).toBe(0)
  })

  it('con letra normal, los casos medidos en el emulador caben y no se tocan', () => {
    for (const m of [
      { ancho: 90, letra: 15.2, desplazamiento: 11, radio: 71.3 },
      { ancho: 99, letra: 10.88, desplazamiento: 10, radio: 71.3 },
    ]) expect(escalaDelTotal(m)).toBe(1)
  })

  it('con letra al 150 %, los casos que se montaban sobre el anillo se achican lo justo para caber', () => {
    for (const m of [
      { ancho: 136, letra: 22.8, desplazamiento: 33, radio: 71.3 },
      { ancho: 148, letra: 16.32, desplazamiento: 34, radio: 71.3 },
    ]) {
      expect(cabe(m, 1)).toBe(false)
      const k = escalaDelTotal(m)
      expect(k).toBeLessThan(1)
      expect(cabe(m, k)).toBe(true)
      expect(cabe(m, k + 0.002), 'no se achica más de lo necesario').toBe(false)
    }
  })

  it('el texto encima o debajo del centro se trata igual', () => {
    const m = { ancho: 148, letra: 16.32, desplazamiento: 34, radio: 71.3 }
    expect(escalaDelTotal({ ...m, desplazamiento: -34 })).toBe(escalaDelTotal(m))
  })

  it('nunca agranda, y sin medidas útiles no toca nada', () => {
    expect(escalaDelTotal({ ancho: 20, letra: 10, desplazamiento: 0, radio: 71.3 })).toBe(1)
    expect(escalaDelTotal({ ancho: 0, letra: 16, desplazamiento: 10, radio: 71.3 })).toBe(1)
    expect(escalaDelTotal({ ancho: 100, letra: Number.NaN, desplazamiento: 10, radio: 71.3 })).toBe(1)
    expect(escalaDelTotal({ ancho: 100, letra: 16, desplazamiento: 10, radio: 0 })).toBe(1)
    expect(escalaDelTotal({ ancho: 100, letra: 16, desplazamiento: 80, radio: 71.3 })).toBe(1)
  })

  it('la dona dibuja el hueco con la misma proporción que usa el ajuste y lo aplica a su total', () => {
    expect(HUECO_PORCENTAJE).toBe(62)
    expect(fuenteDona).toMatch(/innerRadius=\{`\$\{HUECO_PORCENTAJE\}%`\}/)
    expect(fuenteDona).toMatch(/useAjusteDelTotal\(grafico, total, /)
    expect(fuenteDona).toMatch(/<strong ref=\{total\}/)
  })
})

describe('el rótulo del centro cabe en el hueco con la misma regla', () => {
  const R = 71.3
  /** Esquina exterior de un renglón tras escalar la caja desde su centro. */
  const dentro = (x: { medioAncho: number; borde: number }, d: number, k: number) => Math.hypot(k * x.medioAncho, d + k * x.borde) <= R - 2 + 1e-9

  it('con letra normal cabe y no se toca', () => {
    expect(escalaDeRenglones([{ medioAncho: 52, borde: 6 }], -12, R)).toBe(1)
  })

  it('un renglón ancho (letra al 150 %) se achica lo justo', () => {
    const x = { medioAncho: 75, borde: 8 }
    const k = escalaDeRenglones([x], -22, R)
    expect(k).toBeLessThan(1)
    expect(dentro(x, 22, k)).toBe(true)
    expect(dentro(x, 22, k + 0.002)).toBe(false)
  })

  it('con dos renglones manda el que peor cabe, aunque sea más corto, por estar más lejos del centro', () => {
    const lejano = { medioAncho: 55, borde: 25 }
    const cercano = { medioAncho: 40, borde: -9 }
    const k = escalaDeRenglones([lejano, cercano], -36, R)
    expect(k).toBeLessThan(1)
    expect(k).toBe(escalaDeRenglones([lejano], -36, R))
    expect(dentro(lejano, 36, k)).toBe(true)
    expect(dentro(cercano, 36, k)).toBe(true)
  })

  it('un renglón del lado cercano al centro (borde negativo) también se achica si es demasiado ancho', () => {
    const x = { medioAncho: 90, borde: -5 }
    const k = escalaDeRenglones([x], -20, R)
    expect(k).toBeLessThan(1)
    expect(dentro(x, 20, k)).toBe(true)
  })

  it('sin renglones o sin medidas útiles no toca nada', () => {
    expect(escalaDeRenglones([], -20, R)).toBe(1)
    expect(escalaDeRenglones([{ medioAncho: 0, borde: 5 }], -20, R)).toBe(1)
    expect(escalaDeRenglones([{ medioAncho: 60, borde: Number.NaN }], -20, R)).toBe(1)
    expect(escalaDeRenglones([{ medioAncho: 60, borde: 5 }], -80, R)).toBe(1)
    expect(escalaDeRenglones([{ medioAncho: 60, borde: 5 }], -20, 0)).toBe(1)
  })
})
