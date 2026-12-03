import { describe, expect, it } from 'vitest'
import { siguientePaso, type EntradaDelPaso } from './siguientePaso'

const SUFICIENTE = { suficiencia: { suficiente: true, motivos: [] } }
const FALTA = { suficiencia: { suficiente: false, motivos: [{ codigo: 'SIN_SALDOS', mensaje: 'Faltan los saldos al cierre del mes.' }] } }
const base = (o: Partial<EntradaDelPaso> = {}): EntradaDelPaso => ({
  mes: '2026-10',
  fechaNegocio: '2026-11-19',
  movimientos: 5,
  estado: 'CERRADO',
  periodo: SUFICIENTE,
  analisisGuardadoId: null,
  analisisDisponible: true,
  ...o,
})

describe('siguiente paso de Inicio: según el estado real del mes', () => {
  it('sin movimientos, o sin saber aún el estado del periodo, no hay paso', () => {
    expect(siguientePaso(base({ movimientos: 0 }))).toBeNull()
    expect(siguientePaso(base({ periodo: null }))).toBeNull()
  })

  it('mes en curso y abierto: seguir registrando (sin ir a otra pantalla)', () => {
    const p = siguientePaso(base({ mes: '2026-11', estado: 'ABIERTO' }))!
    expect(p.id).toBe('SEGUIR_REGISTRANDO')
    expect(p.accion).toBeNull()
    expect(p.titulo).toContain('noviembre de 2026')
  })

  it('mes pasado todavía abierto: cerrarlo; con el análisis disponible, paso a paso', () => {
    const p = siguientePaso(base({ estado: 'ABIERTO' }))!
    expect(p.id).toBe('CERRAR_MES')
    expect(p.accion).toEqual({ texto: 'Hacerlo paso a paso', ruta: '/analizar?mes=2026-10' })
  })

  it('mes pasado abierto con el análisis apagado: cerrar mes y saldos, sin hablar de analizar', () => {
    const p = siguientePaso(base({ estado: 'ABIERTO', analisisDisponible: false }))!
    expect(p.accion).toEqual({ texto: 'Cerrar mes y saldos', ruta: '/periodos' })
  })

  it('mes futuro abierto: nada', () => {
    expect(siguientePaso(base({ mes: '2026-12', estado: 'ABIERTO' }))).toBeNull()
  })

  it('mes cerrado al que le falta algo: lo que falta, con el mensaje de la capa de datos', () => {
    const p = siguientePaso(base({ periodo: FALTA }))!
    expect(p.id).toBe('COMPLETAR_DATOS')
    expect(p.texto).toBe('Faltan los saldos al cierre del mes.')
    expect(p.accion?.ruta).toBe('/periodos')
  })

  it('mes cerrado y completo: analizarlo', () => {
    const p = siguientePaso(base())!
    expect(p.id).toBe('ANALIZAR')
    expect(p.accion?.ruta).toBe('/analizar?mes=2026-10')
  })

  it('con el análisis apagado nunca se sugiere analizar', () => {
    expect(siguientePaso(base({ analisisDisponible: false }))).toBeNull()
  })

  it('si ya hay un análisis guardado, verlo (aunque falte algo o esté abierto)', () => {
    const p = siguientePaso(base({ analisisGuardadoId: 7 }))!
    expect(p.id).toBe('VER_ANALISIS')
    expect(p.accion?.ruta).toBe('/analisis/7')
    expect(siguientePaso(base({ analisisGuardadoId: 7, periodo: FALTA }))!.id).toBe('VER_ANALISIS')
  })

  it('verlo sigue disponible aunque el análisis nuevo esté apagado (lo guardado es de lectura libre)', () => {
    expect(siguientePaso(base({ analisisGuardadoId: 7, analisisDisponible: false }))!.id).toBe('VER_ANALISIS')
  })

  it('no inventa recomendaciones: ningún texto aconseja gastar, ahorrar, invertir ni pagar', () => {
    const casos = [base({ mes: '2026-11', estado: 'ABIERTO' }), base({ estado: 'ABIERTO' }), base({ periodo: FALTA }), base(), base({ analisisGuardadoId: 3 })]
    for (const c of casos) {
      const p = siguientePaso(c)!
      expect(`${p.titulo} ${p.texto}`).not.toMatch(/ahorr|invert|deber[ií]as|te recomend|reduce|gasta menos|paga tu/i)
    }
  })
})
