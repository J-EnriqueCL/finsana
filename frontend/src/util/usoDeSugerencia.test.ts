import { describe, expect, it } from 'vitest'
import { porcentajeAceptadas, registroDeSugerencia } from './usoDeSugerencia'

const base = { editando: false, tipo: 'GASTO' as const, concepto: 'Gasolina', categoria: 'TRANSPORTE', sugerida: 'TRANSPORTE' as string | null }

describe('contadores de la sugerencia (alcance D)', () => {
  it('cuenta mostrada y aceptada según lo que se guarda', () => {
    expect(registroDeSugerencia(base)).toEqual({ mostrada: true, aceptada: true })
    expect(registroDeSugerencia({ ...base, categoria: 'ALIMENTACION' })).toEqual({ mostrada: true, aceptada: false })
    expect(registroDeSugerencia({ ...base, concepto: 'Regalo', sugerida: null })).toEqual({ mostrada: false, aceptada: false })
  })

  it('no cuenta ediciones, pagos de deuda ni movimientos sin concepto', () => {
    expect(registroDeSugerencia({ ...base, editando: true })).toBe(null)
    expect(registroDeSugerencia({ ...base, tipo: 'PAGO_DEUDA', sugerida: null })).toBe(null)
    expect(registroDeSugerencia({ ...base, concepto: '   ', sugerida: null })).toBe(null)
  })

  it('el registro no lleva ningún texto', () => {
    expect(Object.keys(registroDeSugerencia(base) ?? {}).sort()).toEqual(['aceptada', 'mostrada'])
  })

  it('el porcentaje es sobre los movimientos con concepto, y sin ninguno no hay cifra', () => {
    expect(porcentajeAceptadas({ conConcepto: 0, mostradas: 0, aceptadas: 0 })).toBe(null)
    expect(porcentajeAceptadas({ conConcepto: 3, mostradas: 2, aceptadas: 1 })).toBe(33)
    expect(porcentajeAceptadas({ conConcepto: 4, mostradas: 4, aceptadas: 4 })).toBe(100)
  })
})
