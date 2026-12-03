import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import type { Analisis } from '../api/tipos'
import { Contenido } from '../pages/AnalisisDetalle'
import { mostrarImporte } from '../util/formato'

const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))

const REC = (codigo: string, tipo: string, prioridad: number) => ({ codigo, tipo, prioridad, titulo: `Título ${codigo}`, explicacion: `Explicación ${codigo}`, evidencia: { clave: '1' } })

function analisis(c: Record<string, unknown> = {}): Analisis {
  return {
    id: 7,
    periodo: '2026-10',
    creadoEn: '2026-11-03T19:00:00Z',
    versionModelo: 'v1',
    huellaModelo: 'abcdef0123456789',
    hayAlertas: false,
    resultado: { salud: { puntaje: '82.50', puntajeOriginal: '82.50', nivel: 'BUENA' }, riesgo: { puntaje: '21.00', puntajeOriginal: '21.00', nivel: 'BAJO' } },
    datos: {
      periodoCerradoEn: '2026-11-02T19:00:00Z',
      saldos: { fechaSaldo: '2026-10-31', capturadoEn: '2026-11-02T19:00:00Z', procedencia: 'DECLARADO_USUARIO' },
      flujo: { ingresosNetos: '10000.00', gastosConsumo: '4050.50', pagosDeudaReales: '0.00', egresosTotales: '4050.50', excedente: '5949.50' },
      patrimonio: { activosTotales: '5000.00', reservaEmergencia: '3000.00', pasivosTotales: '1000.00', patrimonio: '4000.00', cuotasPrevistas: '600.00' },
      referenciaGasto: { metodo: 'ESTIMADO_USUARIO', mesesUtilizados: [], gastoEsencialMensual: '2000.00', cuotasPrevistas: '600.00', gastoReferenciaMensual: '2600.00' },
    },
    indicadores: { deudaActivos: { valor: '20.00', motivo: null, mensaje: null } },
    explicacion: {
      porIndicadores: [{ variableFcl: 'tasa', significado: 'Tasa de excedente', universoMinimo: '0', universoMaximo: '50', nota: 'n', valorOriginal: '59.50', valorEvaluado: '50.00', recortado: true }],
      trazaInferencia: { origen: 'FCL', descripcion: 'Traza.', reglas: [{ bloque: 'salud', numero: 3, grado: '0.8' }] },
      limitaciones: ['Una limitación.'],
    },
    recomendaciones: [REC('A', 'ALERTA', 1), REC('B', 'ACCION', 2), REC('C', 'INFORMATIVA', 3)],
    ...c,
  } as unknown as Analisis
}
const detalle = (a: Analisis = analisis(), vista: 'SENCILLA' | 'DETALLADA' | null = null) => html(createElement(Contenido, { a, vista, estilo: null }))
const pos = (h: string, t: string) => {
  const i = h.indexOf(t)
  expect(i, `falta «${t}»`).toBeGreaterThanOrEqual(0)
  return i
}

describe('resultado del análisis (C3): jerarquía', () => {
  it('primero la conclusión, luego los indicadores, luego recomendaciones y el detalle', () => {
    const h = detalle()
    const orden = ['Salud buena y riesgo bajo', 'Salud financiera', 'Riesgo financiero', '<h2>Recomendaciones</h2>', '<h2>Indicadores que entraron al motor</h2>', '<h2>Datos usados</h2>', '<h2>Reglas activadas del motor</h2>', '<h2>Limitaciones</h2>', 'Ficha técnica']
    const posiciones = orden.map((t) => pos(h, t))
    expect(posiciones).toEqual([...posiciones].sort((x, y) => x - y))
  })

  it('la conclusión está en lenguaje llano y repite los niveles del motor', () => {
    const h = detalle()
    expect(h).toContain('data-conclusion="ok"')
    expect(h).toContain('Según el modelo, en octubre de 2026 tu situación financiera está en un buen nivel y el riesgo es bajo.')
  })

  it('con alertas la conclusión es de alerta, aunque los niveles sean buenos, y se conserva el aviso de siempre', () => {
    const h = detalle(analisis({ hayAlertas: true }))
    expect(h).toContain('data-conclusion="alerta"')
    expect(h).toContain('Hay alertas que conviene revisar.')
    expect(h).toContain('Este análisis incluye alertas; revisa las recomendaciones de abajo aunque el puntaje parezca bueno.')
  })

  it('con salud crítica y riesgo alto, la conclusión es de alerta con icono y texto', () => {
    const h = detalle(analisis({ resultado: { salud: { puntaje: '10.00', puntajeOriginal: '10.00', nivel: 'CRITICA' }, riesgo: { puntaje: '90.00', puntajeOriginal: '90.00', nivel: 'ALTO' } } }))
    expect(h).toContain('Salud crítica y riesgo alto')
    expect(h).toMatch(/conclusion-icono[\s\S]*<svg/)
    expect(h).toContain('etiqueta-alerta')
  })
})

describe('resultado del análisis (C3): lo que no cambia', () => {
  it('el aviso de que el riesgo no es una calificación crediticia está completo y visible', () => {
    const h = detalle()
    expect(h).toContain('El riesgo <strong>no</strong> es una probabilidad de impago ni una calificación crediticia. Los niveles usan cortes fijos del proyecto, no una escala validada.')
    for (const v of [null, 'SENCILLA', 'DETALLADA'] as const) expect(detalle(analisis(), v)).toContain('ni una calificación crediticia')
  })

  it('las cifras de los medidores son las del motor, sin tocar', () => {
    const h = detalle()
    expect(h).toContain(mostrarImporte('82.50'))
    expect(h).toContain(mostrarImporte('21.00'))
    expect(h).toContain('Salud financiera: ' + mostrarImporte('82.50') + ' de 100, nivel Buena')
    expect(h).toContain('Riesgo financiero: ' + mostrarImporte('21.00') + ' de 100, nivel Bajo')
  })

  it('cada nivel va con texto y con su tono, no solo con color', () => {
    const h = detalle()
    expect(h).toMatch(/Nivel: <span class="etiqueta etiqueta-ok">[\s\S]*?Buena<\/span>/)
    expect(h).toMatch(/Nivel: <span class="etiqueta etiqueta-ok">[\s\S]*?Bajo<\/span>/)
  })

  it('las recomendaciones conservan título, explicación, prioridad y evidencia, con su tipo en texto', () => {
    const h = detalle()
    for (const c of ['A', 'B', 'C']) {
      expect(h).toContain(`Título ${c}`)
      expect(h).toContain(`Explicación ${c}`)
    }
    expect(h).toContain('1. Título A')
    expect(h).toContain('¿Por qué me dicen esto?')
    expect(h).toMatch(/etiqueta-alerta[\s\S]*?Alerta/)
    expect(h).toContain('class="fila recomendacion alerta"')
  })

  it('el detalle sigue completo: las cifras, la traza, las limitaciones y la ficha técnica', () => {
    const h = detalle()
    for (const dato of ['Ingresos netos', 'Excedente', 'Traza.', '0.8', 'Una limitación.', 'v1', 'abcdef012345']) expect(h).toContain(dato)
    expect(h).toContain('<details class="ficha-tecnica"><summary>Ficha técnica</summary>')
  })

  it('sin recomendaciones y sin estilo, la lista queda vacía como siempre', () => {
    expect(detalle(analisis({ recomendaciones: [], hayAlertas: false }))).toContain('<ul class="lista"></ul>')
  })

  it('no recalcula nada: la conclusión no contiene ninguna cifra del análisis', () => {
    const h = detalle()
    const conclusion = h.match(/<section class="conclusion[\s\S]*?<\/section>/)?.[0] ?? ''
    expect(conclusion.replace(/<[^>]+>/g, '').replace('2026', '')).not.toMatch(/\d/)
  })
})
