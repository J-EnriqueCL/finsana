import { describe, expect, it } from 'vitest'
import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import css from '../styles.css?raw'
import { AccesoRapido, Chip, ControlSegmentado, SaberMas, TarjetaDeEleccion } from './componentes'

/** Rediseño, fase 1: componentes base y objetivos táctiles. */
const h = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const hoja = css.replace(/\r\n/g, '\n')

describe('componentes base', () => {
  it('el acceso rápido navega con `a` y es un botón sin él', () => {
    expect(h(createElement(AccesoRapido, { icono: 'i', texto: 'Mis cuentas', a: '/patrimonio' }))).toContain('href="/patrimonio"')
    const b = h(createElement(AccesoRapido, { icono: 'i', texto: 'Registrar', alTocar: () => {}, tono: 'asistente' }))
    expect(b).toContain('<button type="button" class="acceso-rapido asistente-tono"')
  })

  it('la elección se anuncia como pulsada y lleva marca además del color', () => {
    const si = h(createElement(TarjetaDeEleccion, { titulo: 'Deudas', elegida: true, alElegir: () => {} }))
    const no = h(createElement(TarjetaDeEleccion, { titulo: 'Deudas', elegida: false, alElegir: () => {} }))
    expect(si).toContain('aria-pressed="true"')
    expect(si).toContain('marca-eleccion')
    expect(no).toContain('aria-pressed="false"')
    expect(no).not.toContain('marca-eleccion')
  })

  it('el control segmentado marca solo la opción elegida; chip y «saber más»', () => {
    const s = h(createElement(ControlSegmentado<'a' | 'b'>, { etiqueta: 'Vista', opciones: [['a', 'Sencilla'], ['b', 'Detallada']], valor: 'b', alElegir: () => {} }))
    expect(s.match(/aria-pressed="true"/g)).toHaveLength(1)
    expect(h(createElement(Chip, { alTocar: () => {}, children: 'x' }))).not.toContain('aria-pressed')
    expect(h(createElement(SaberMas, { children: 'texto largo' }))).toContain('<summary>Saber más</summary>')
  })

  it('botones y campos miden al menos 48 px', () => {
    expect(hoja).toMatch(/\nbutton \{\n  min-height: 48px;/)
    expect(hoja).toMatch(/input:not\(\[type='checkbox'\]\),\nselect \{\n  width: 100%;\n  min-height: 48px;/)
  })
})
