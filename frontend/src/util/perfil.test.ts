import { describe, expect, it } from 'vitest'
import type { Perfil } from '../api/tipos'
import { BORRADOR_INICIAL, accesoAnalisis, aBorrador, cambiarModulo, estadoModulo } from './perfil'

const perfil = (c: Partial<Perfil> = {}): Perfil => ({
  ...BORRADOR_INICIAL,
  creadoEn: '2026-11-03T19:00:00Z',
  actualizadoEn: '2026-11-03T19:00:00Z',
  ...c,
})

describe('cambiar módulos del perfil', () => {
  it('Gastos y movimientos no se puede desactivar', () => {
    const r = cambiarModulo(BORRADOR_INICIAL, 'moduloGastos', false)
    expect(r.borrador.moduloGastos).toBe(true)
    expect(r.aviso).toMatch(/siempre está activo/)
  })

  it('activar el análisis activa Deudas y Reserva y lo avisa', () => {
    const apagado = { ...BORRADOR_INICIAL, moduloDeudas: false, moduloReserva: false, moduloAnalisis: false }
    const r = cambiarModulo(apagado, 'moduloAnalisis', true)
    expect(r.borrador).toMatchObject({ moduloAnalisis: true, moduloDeudas: true, moduloReserva: true })
    expect(r.aviso).toBe('Análisis de mi situación necesita Deudas y Reserva para emergencias: también se activarán.')
  })

  it('si solo falta uno, el aviso nombra solo ese; si ya están, no hay aviso', () => {
    const sinDeudas = { ...BORRADOR_INICIAL, moduloDeudas: false, moduloAnalisis: false }
    expect(cambiarModulo(sinDeudas, 'moduloAnalisis', true).aviso).toBe('Análisis de mi situación necesita Deudas: también se activará.')
    expect(cambiarModulo({ ...BORRADOR_INICIAL, moduloAnalisis: false }, 'moduloAnalisis', true).aviso).toBeNull()
  })

  it('apagar Deudas o Reserva apaga el análisis, que las necesita, y lo avisa', () => {
    const r = cambiarModulo(BORRADOR_INICIAL, 'moduloReserva', false)
    expect(r.borrador).toMatchObject({ moduloReserva: false, moduloAnalisis: false, moduloDeudas: true })
    expect(r.aviso).toMatch(/también se desactivará/)
  })

  it('apagar Deudas con el análisis ya apagado no avisa de nada', () => {
    const r = cambiarModulo({ ...BORRADOR_INICIAL, moduloAnalisis: false }, 'moduloDeudas', false)
    expect(r.borrador.moduloDeudas).toBe(false)
    expect(r.aviso).toBeNull()
  })

  it('Inversiones es independiente', () => {
    expect(cambiarModulo(BORRADOR_INICIAL, 'moduloInversiones', true).borrador).toEqual({ ...BORRADOR_INICIAL, moduloInversiones: true })
  })

  it('nunca produce un borrador que el servidor rechazaría', () => {
    const modulos = ['moduloGastos', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'] as const
    for (const m of modulos) {
      for (const activo of [true, false]) {
        for (const base of [BORRADOR_INICIAL, { ...BORRADOR_INICIAL, moduloAnalisis: false, moduloDeudas: false, moduloReserva: false }]) {
          const { borrador: b } = cambiarModulo(base, m, activo)
          expect(b.moduloGastos).toBe(true)
          expect(!b.moduloAnalisis || (b.moduloDeudas && b.moduloReserva)).toBe(true)
        }
      }
    }
  })
})

describe('estado de un módulo: desactivado no es lo mismo que sin datos', () => {
  it('distingue los cuatro casos', () => {
    expect(estadoModulo(true, true)).toBe('ACTIVO')
    expect(estadoModulo(true, false)).toBe('ACTIVO_SIN_DATOS')
    expect(estadoModulo(false, false)).toBe('DESACTIVADO')
    expect(estadoModulo(false, true)).toBe('DESACTIVADO_CON_DATOS')
  })
})

describe('acceso a «Análisis de mi situación»', () => {
  it('sin perfil: disponible, como siempre', () => {
    expect(accesoAnalisis(null)).toEqual({ disponible: true, explicacion: null })
  })
  it('con todo activo: disponible', () => {
    expect(accesoAnalisis(perfil()).disponible).toBe(true)
  })
  it('con Deudas o Reserva apagadas: no disponible y explica qué falta', () => {
    expect(accesoAnalisis(perfil({ moduloDeudas: false, moduloAnalisis: false }))).toEqual({
      disponible: false,
      explicacion: 'Necesita que Deudas esté activa en tu perfil.',
    })
    expect(accesoAnalisis(perfil({ moduloDeudas: false, moduloReserva: false, moduloAnalisis: false })).explicacion).toBe(
      'Necesita que Deudas y Reserva para emergencias estén activas en tu perfil.',
    )
  })
  it('con Deudas y Reserva activas pero el módulo apagado: no disponible', () => {
    expect(accesoAnalisis(perfil({ moduloAnalisis: false }))).toEqual({ disponible: false, explicacion: 'Está desactivado en tu perfil.' })
  })
})

describe('borrador', () => {
  it('aBorrador conserva los ocho campos y descarta las fechas', () => {
    const b = aBorrador(perfil({ vista: 'SENCILLA' }))
    expect(b.vista).toBe('SENCILLA')
    expect(Object.keys(b).sort()).toEqual(Object.keys(BORRADOR_INICIAL).sort())
  })
})
