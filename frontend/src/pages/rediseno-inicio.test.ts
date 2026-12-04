import { afterEach, describe, expect, it, vi } from 'vitest'
import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { enlacesDeNavegacion } from '../components/Layout'
import { SelectorMes } from '../components/ui'
import { mesSiguiente, mesesElegibles } from '../diseno/meses'
import { rotulosCaben } from '../diseno/navegacionQueCabe'
import { AccesosDeInicio } from './Resumen'

/** Rediseño, fase 2: accesos rápidos, mes en español y pestaña de chat. */
const h = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
afterEach(() => vi.unstubAllGlobals())

describe('accesos rápidos de Inicio', () => {
  const accesos = (conChat: boolean, conAnalizar: boolean) => h(createElement(AccesosDeInicio, { mes: '2026-12', conChat, conAnalizar, alRegistrar: () => {} }))

  it('con todo: registrar, asistente, mis cuentas y analizar el mes', () => {
    const s = accesos(true, true)
    for (const t of ['Registrar movimiento', 'Asistente', 'Mis cuentas', 'Analizar diciembre de 2026', 'href="/chat"', 'href="/analizar?mes=2026-12"']) expect(s, t).toContain(t)
  })

  it('sin chat o sin nada que analizar no se ofrecen', () => {
    const s = accesos(false, false)
    expect(s).not.toContain('/chat')
    expect(s).not.toContain('Analizar')
  })
})

describe('selector de mes', () => {
  it('con el diseño nuevo está en español, con flechas; sin él, el de siempre', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, disenoNuevo: true } })
    const s = h(createElement(SelectorMes, { valor: '2026-12', alCambiar: () => {} }))
    expect(s).toContain('Diciembre de 2026')
    expect(s).toContain('aria-label="Mes anterior"')
    expect(s).not.toContain('type="month"')
    vi.stubGlobal('window', {})
    expect(h(createElement(SelectorMes, { valor: '2026-12', alCambiar: () => {} }))).toContain('type="month"')
  })

  it('cruza de año y ofrece tres años, ampliados si el elegido queda fuera', () => {
    expect(mesSiguiente('2026-12')).toBe('2027-01')
    const m = mesesElegibles('2026-12', '2026-12')
    expect([m[0], m[m.length - 1], m.length]).toEqual(['2026-12', '2023-12', 37])
    const largo = mesesElegibles('2020-05', '2026-12')
    expect(largo[largo.length - 1]).toBe('2020-05')
  })
})

describe('pestaña central del chat', () => {
  it('va en el centro de cinco; sin chat quedan las cuatro de siempre', () => {
    expect(enlacesDeNavegacion(true).map((e) => e.texto)).toEqual(['Inicio', 'Movimientos', 'Chat', 'Mis cuentas', 'Más'])
    expect(enlacesDeNavegacion(false).map((e) => e.texto)).toEqual(['Inicio', 'Movimientos', 'Mis cuentas', 'Más'])
  })

  it('se retira si alguna palabra quedaría partida o un rótulo se sale', () => {
    const bien = { texto: 'Mis cuentas', renglones: 2, desborda: false }
    expect(rotulosCaben([bien, { texto: 'Chat', renglones: 1, desborda: false }])).toBe(true)
    expect(rotulosCaben([bien, { texto: 'Movimientos', renglones: 2, desborda: false }])).toBe(false)
    expect(rotulosCaben([{ texto: 'Movimientos', renglones: 1, desborda: true }])).toBe(false)
  })
})
