import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { EstadoDeSalud, TendenciaReciente } from '../components/BloquesDeInicio'
import { MasVista } from '../pages/Mas'
import { puntosDeTendencia } from './presentacion'
import { Etiqueta, SelectorDeTemaVista } from './componentes'
import type { Analisis, ResumenPeriodo } from '../api/tipos'
import { mostrarImporte } from '../util/formato'

const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const nada = () => undefined

const analisis = (salud: string, riesgo: string) =>
  ({ id: 7, creadoEn: '2026-11-03T10:00:00Z', resultado: { salud: { puntaje: '72.50', puntajeOriginal: '72.50', nivel: salud }, riesgo: { puntaje: '31.00', puntajeOriginal: '31.00', nivel: riesgo } } }) as unknown as Analisis
const resumen = (c: Partial<ResumenPeriodo> = {}): ResumenPeriodo =>
  ({ mes: '2026-10', estado: 'CERRADO', parcial: false, ingresosNetos: '1000.50', gastosConsumo: '0', pagosDeudaReales: '0', egresosTotales: '400.25', excedente: '600.25', cantidadMovimientos: 3, porCategoria: [], ...c }) as ResumenPeriodo

describe('estado de salud en Inicio', () => {
  it('muestra puntaje, nivel en texto y enlace al análisis completo', () => {
    const h = html(createElement(EstadoDeSalud, { mes: '2026-11', analisis: analisis('BUENA', 'BAJO') }))
    expect(h).toContain('Tu último análisis')
    expect(h).toContain(mostrarImporte('72.50'))
    expect(h).toContain('Buena')
    expect(h).toContain('Bajo')
    expect(h).toContain('href="/analisis/7"')
    expect(h).toContain('noviembre de 2026')
  })

  it('el nivel va con texto además del tono, y el tono es de alerta cuando la salud es crítica o el riesgo es alto', () => {
    const h = html(createElement(EstadoDeSalud, { mes: '2026-11', analisis: analisis('CRITICA', 'ALTO') }))
    expect(h).toContain('etiqueta-alerta')
    expect(h).toContain('Crítica')
    expect(h).toContain('Alto')
    expect(h).not.toContain('etiqueta-ok')
  })

  it('sin análisis guardado no muestra nada (y nunca ofrece generar uno)', () => {
    const h = html(createElement(EstadoDeSalud, { mes: '2026-11', analisis: null }))
    expect(h).toBe('')
  })

  it('no contiene ningún botón ni enlace que cree un análisis', () => {
    const h = html(createElement(EstadoDeSalud, { mes: '2026-11', analisis: analisis('BUENA', 'BAJO') }))
    expect(h).not.toMatch(/<button/)
    expect(h).not.toContain('/analizar')
  })
})

describe('tendencia de los últimos meses', () => {
  const meses = ['2026-09', '2026-10']
  it('con dos meses con datos, ofrece la tabla de cifras con las cadenas originales', () => {
    const p = puntosDeTendencia(meses, [resumen({ ingresosNetos: '900.00', excedente: '-10.00' }), resumen()])
    const h = html(createElement(TendenciaReciente, { puntos: p }))
    expect(h).toContain('Últimos meses')
    expect(h).toContain('data-tabla="tendencia"')
    expect(h).toContain('Ver cifras')
    expect(h).toContain(mostrarImporte('900.00'))
    expect(h).toContain(mostrarImporte('-10.00'))
    expect(h).toContain('septiembre de 2026')
  })

  it('con un solo mes con datos (o sin lecturas) no se dibuja nada', () => {
    expect(html(createElement(TendenciaReciente, { puntos: puntosDeTendencia(meses, [null, resumen()]) }))).toBe('')
    expect(html(createElement(TendenciaReciente, { puntos: null }))).toBe('')
  })
})

describe('componentes base', () => {
  it('la etiqueta «ok» y la de «alerta» llevan icono; el texto siempre está', () => {
    expect(html(createElement(Etiqueta, { tono: 'ok', children: 'Buena' }))).toMatch(/<svg[^>]*aria-hidden="true"[\s\S]*Buena/)
    expect(html(createElement(Etiqueta, { tono: 'alerta', children: 'Alto' }))).toMatch(/<svg[\s\S]*Alto/)
  })

  it('el selector de apariencia ofrece sistema, claro y oscuro, con la elegida marcada', () => {
    const h = html(createElement(SelectorDeTemaVista, { tema: 'oscuro', alElegir: nada }))
    expect(h).toContain('Igual que el teléfono')
    expect(h).toContain('Claro')
    expect(h).toContain('Oscuro')
    const input = (valor: string) => h.match(new RegExp('<input[^>]*value="' + valor + '"[^>]*>'))?.[0] ?? ''
    expect(input('oscuro')).toContain('checked')
    expect(input('claro')).not.toContain('checked')
    expect(input('sistema')).not.toContain('checked')
    expect(h).not.toContain('data-tema-sin-guardar')
  })

  it('si la elección no se pudo guardar, lo dice sin alarmar', () => {
    const h = html(createElement(SelectorDeTemaVista, { tema: 'claro', alElegir: nada, persistente: false }))
    expect(h).toContain('data-tema-sin-guardar')
    expect(h).toContain('vale mientras la app esté abierta')
  })

  it('«Más» incluye la sección de apariencia sin quitar nada de lo anterior', () => {
    const h = html(createElement(MasVista, { perfil: null, conCapacidad: false }))
    expect(h).toContain('data-selector="tema"')
    expect(h).toContain('Mi perfil')
    expect(h).toContain('Cerrar mes y saldos')
  })
})
