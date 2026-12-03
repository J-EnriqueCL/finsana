import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { AnalisisDetalle, Contenido, Recomendaciones, Seccion } from './AnalisisDetalle'
import { TablaPorCategoria } from './Resumen'
import type { Analisis, CategoriaTotal, NivelExplicacion, Recomendacion } from '../api/tipos'

const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const rec = (prioridad: number, tipo: Recomendacion['tipo'], evidencia: Record<string, string> = {}): Recomendacion => ({
  codigo: `R${prioridad}`,
  prioridad,
  tipo,
  categoria: 'X',
  titulo: `Título ${prioridad}`,
  explicacion: `Explicación ${prioridad}`,
  evidencia,
})
const CASOS: Record<string, Recomendacion[]> = {
  'alertas y acciones': [rec(1, 'ALERTA', { a: '1' }), rec(2, 'ALERTA'), rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'alertas, sin acciones': [rec(1, 'ALERTA'), rec(2, 'INFORMATIVA')],
  'sin alertas, con acciones': [rec(3, 'ACCION'), rec(4, 'ACCION'), rec(5, 'INFORMATIVA')],
  'solo informativas': [rec(5, 'INFORMATIVA'), rec(6, 'INFORMATIVA')],
  'sin ninguna recomendación (lista vacía simulada)': [],
}
const lista = (recs: Recomendacion[], estilo: NivelExplicacion | null) => html(createElement(Recomendaciones, { recomendaciones: recs, estilo }))
const titulos = (h: string) => [...h.matchAll(/<strong>(\d+)\. Título \d+<\/strong>/g)].map((m) => Number(m[1]))
/** El trozo de HTML de una zona: desde su etiqueta hasta la siguiente zona (las zonas son hermanas, no se anidan). */
const zona = (h: string, nombre: string) => h.split(/(?=<(?:div|details) data-zona=)/).find((t) => t.startsWith('<div data-zona="' + nombre + '"') || t.startsWith('<details data-zona="' + nombre + '"')) ?? null

describe('recomendaciones SIN capacidad (sin estilo): la lista de siempre', () => {
  it('es una lista ordenada por prioridad, sin zonas ni «Empieza por aquí»', () => {
    const h = lista(CASOS['alertas y acciones'], null)
    expect(h).toMatch(/^<ul class="lista">/)
    expect(titulos(h)).toEqual([1, 2, 3, 4, 5])
    expect(h).not.toContain('data-zona')
    expect(h).not.toContain('Empieza por aquí')
    expect(h).not.toContain('Otras recomendaciones')
  })

  it('con recomendaciones, «Varias opciones» es idéntica a no tener estilo, byte a byte, en cada caso', () => {
    for (const [caso, recs] of Object.entries(CASOS)) {
      if (recs.length > 0) expect(lista(recs, 'VARIAS_OPCIONES'), caso).toBe(lista(recs, null))
    }
  })

  it('SIN estilo (sin capacidad o sin perfil) una lista vacía queda EXACTAMENTE como hoy: sin aviso nuevo', () => {
    expect(lista([], null)).toBe('<ul class="lista"></ul>')
  })

  it('SIN estilo el HTML de cada caso es el de siempre: lista ordenada por prioridad, sin ningún elemento nuevo', () => {
    for (const [caso, recs] of Object.entries(CASOS)) {
      const h = lista(recs, null)
      expect(h, caso).toMatch(/^<ul class="lista">/)
      expect(h, caso).not.toMatch(/data-zona|data-recomendaciones|Empieza por aquí|Otras recomendaciones|no generó/)
      expect(titulos(h), caso).toEqual(recs.map((r) => r.prioridad).sort((a, b) => a - b))
    }
  })

  it('cada recomendación conserva su evidencia plegada', () => {
    expect(lista(CASOS['alertas y acciones'], null)).toContain('<summary>¿Por qué me dicen esto?</summary>')
  })
})

describe('«Destacar una acción»', () => {
  const h = (c: string) => lista(CASOS[c], 'UNA_ACCION')

  it('alertas y acciones: las tres zonas; las alertas abiertas y completas; «Empieza por aquí» con la primera acción; el resto plegado', () => {
    const x = h('alertas y acciones')
    expect(zona(x, 'alertas')).toContain('1. Título 1')
    expect(zona(x, 'alertas')).toContain('2. Título 2')
    expect(zona(x, 'alertas')).toContain('¿Por qué me dicen esto?') // evidencia plegada, como hoy
    expect(zona(x, 'alertas')).not.toMatch(/^<details/) // abiertas: no van dentro de un pliegue
    expect(zona(x, 'destacada')).toContain('Empieza por aquí')
    expect(zona(x, 'destacada')).toContain('3. Título 3')
    expect(zona(x, 'resto')).toMatch(/^<details data-zona="resto"><summary>Otras recomendaciones \(2\)<\/summary>/)
    expect(zona(x, 'resto')).toContain('4. Título 4')
    expect(zona(x, 'resto')).toContain('5. Título 5')
    expect(titulos(x)).toEqual([1, 2, 3, 4, 5]) // todas, con su prioridad original
  })

  it('alertas, sin acciones: alertas y el resto solo porque hay informativas; sin acción destacada ni encabezados vacíos', () => {
    const x = h('alertas, sin acciones')
    expect(zona(x, 'alertas')).toContain('1. Título 1')
    expect(x).not.toContain('data-zona="destacada"')
    expect(x).not.toContain('Empieza por aquí')
    expect(zona(x, 'resto')).toContain('Otras recomendaciones (1)')
    expect(lista([rec(1, 'ALERTA')], 'UNA_ACCION')).not.toContain('data-zona="resto"')
  })

  it('sin alertas, con acciones: sin zona de alertas; acción destacada y resto', () => {
    const x = h('sin alertas, con acciones')
    expect(x).not.toContain('data-zona="alertas"')
    expect(zona(x, 'destacada')).toContain('3. Título 3')
    expect(zona(x, 'resto')).toContain('Otras recomendaciones (2)')
  })

  it('solo informativas: abiertas (sin pliegue), porque serían todo el contenido', () => {
    const x = h('solo informativas')
    expect(zona(x, 'resto')).toMatch(/^<div data-zona="resto">/)
    expect(x).not.toContain('<details data-zona')
    expect(titulos(x)).toEqual([5, 6])
  })

  it('sin ninguna recomendación: estado vacío con la nota de que no garantiza seguridad financiera', () => {
    const x = h('sin ninguna recomendación (lista vacía simulada)')
    expect(x).toContain('data-recomendaciones="vacio"')
    expect(x).toContain('Este análisis no generó recomendaciones.')
    expect(x).toContain('no garantiza que tu situación financiera sea segura')
  })
})

describe('«Destacar solo lo importante»', () => {
  const h = (c: string) => lista(CASOS[c], 'SOLO_ALERTAS')

  it('alertas abiertas, sin acción destacada y todo lo demás en el resto plegado', () => {
    const x = h('alertas y acciones')
    expect(zona(x, 'alertas')).toContain('2. Título 2')
    expect(x).not.toContain('Empieza por aquí')
    expect(zona(x, 'resto')).toContain('Otras recomendaciones (3)')
    expect(titulos(x)).toEqual([1, 2, 3, 4, 5])
  })

  it('sin alertas, con acciones: sin zona de alertas y las acciones VISIBLES (abiertas), no todo plegado', () => {
    const x = h('sin alertas, con acciones')
    expect(x).not.toContain('data-zona="alertas"')
    expect(x).not.toContain('Empieza por aquí')
    expect(x).not.toContain('<details data-zona')
    expect(x).not.toContain('Otras recomendaciones')
    expect(zona(x, 'resto')).toMatch(/^<div data-zona="resto">/)
    expect(titulos(x)).toEqual([3, 4, 5])
  })

  it('con alertas y acciones: alertas abiertas, sin acción destacada y el resto plegado', () => {
    const x = h('alertas y acciones')
    expect(zona(x, 'alertas')).not.toMatch(/^<details/)
    expect(zona(x, 'resto')).toMatch(/^<details data-zona="resto"><summary>Otras recomendaciones \(3\)/)
  })

  it('solo informativas abiertas; sin recomendaciones, estado vacío', () => {
    expect(zona(h('solo informativas'), 'resto')).toMatch(/^<div data-zona="resto">/)
    expect(h('sin ninguna recomendación (lista vacía simulada)')).toContain('Este análisis no generó recomendaciones.')
  })
})

describe('las alertas, completas y abiertas en LOS TRES estilos', () => {
  for (const estilo of ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS'] as const) {
    it(`${estilo}: cada alerta aparece con su título, su explicación y su evidencia, fuera de cualquier pliegue`, () => {
      const x = lista(CASOS['alertas y acciones'], estilo)
      for (const n of [1, 2]) {
        expect(x).toContain(`${n}. Título ${n}`)
        expect(x).toContain(`Explicación ${n}`)
      }
      // ninguna alerta queda dentro de un <details data-zona="resto">
      const dentroDelResto = x.match(/<details data-zona="resto">[\s\S]*?<\/details>/)?.[0] ?? ''
      expect(dentroDelResto).not.toContain('class="fila recomendacion alerta"')
    })
  }
})

// ------------------------------------------------------------------------------------------------ vista Sencilla / Detallada
const ANALISIS = {
  id: 7,
  periodo: '2026-10',
  creadoEn: '2026-11-03T19:00:00Z',
  versionModelo: 'v1',
  huellaModelo: 'abcdef0123456789',
  hayAlertas: true,
  resultado: { salud: { puntaje: '60.00', nivel: 'MEDIA' }, riesgo: { puntaje: '40.00', nivel: 'MEDIO' } },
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
  recomendaciones: CASOS['alertas y acciones'],
} as unknown as Analisis

const SECCIONES = ['Indicadores que entraron al motor', 'Datos usados', 'Reglas activadas del motor']
const detalle = (vista: 'SENCILLA' | 'DETALLADA' | null, estilo: NivelExplicacion | null = null) => html(createElement(Contenido, { a: ANALISIS, vista, estilo }))

describe('detalle del análisis: vista', () => {
  it('SIN capacidad (sin vista): los encabezados y el contenido de siempre, sin pliegues nuevos', () => {
    const h = detalle(null)
    for (const s of SECCIONES) expect(h).toContain(`<h2>${s}</h2>`)
    expect(h).not.toContain('seccion-analisis')
    expect(h).toContain('<h2>Recomendaciones</h2>')
  })

  it('«Sencilla»: «Datos usados», «Indicadores» y «Reglas activadas» plegadas', () => {
    const h = detalle('SENCILLA')
    for (const s of SECCIONES) expect(h).toContain(`<details class="seccion-analisis" data-seccion="${s}"><summary><strong>${s}</strong></summary>`)
    expect(h).not.toMatch(/<details class="seccion-analisis"[^>]* open/)
  })

  it('«Detallada»: las tres abiertas', () => {
    const h = detalle('DETALLADA')
    for (const s of SECCIONES) expect(h).toMatch(new RegExp(`<details class="seccion-analisis" open="" data-seccion="${s}">`))
  })

  it('no se quita ningún dato: lo que hay con «Sencilla» es lo mismo que con «Detallada» y que sin vista', () => {
    const sin = (h: string) => h.replace(/ open=""/g, '')
    expect(sin(detalle('SENCILLA'))).toBe(sin(detalle('DETALLADA')))
    for (const dato of ['Ingresos netos', 'Excedente', 'Reserva de emergencia', 'Tasa de excedente', 'Traza.', '0.8', 'Una limitación.']) {
      expect(detalle(null)).toContain(dato)
      expect(detalle('SENCILLA')).toContain(dato)
    }
  })

  it('«Limitaciones» y el aviso de alertas permanecen como siempre, con cualquier vista', () => {
    for (const v of [null, 'SENCILLA', 'DETALLADA'] as const) {
      const h = detalle(v)
      expect(h).toContain('<h2>Limitaciones</h2>')
      expect(h).toContain('Este análisis incluye alertas')
    }
  })

  it('la vista y el estilo son independientes: el estilo no toca las secciones y la vista no toca las recomendaciones', () => {
    expect(detalle('SENCILLA', 'UNA_ACCION')).toContain('Empieza por aquí')
    expect(detalle('DETALLADA', 'UNA_ACCION')).toContain('Empieza por aquí')
    expect(detalle(null, 'UNA_ACCION')).toContain('Empieza por aquí')
    expect(detalle('SENCILLA', null)).not.toContain('Empieza por aquí')
  })

  it('Seccion sin vista queda plegada con su resumen (Alcance E); con vista, como en B4b', () => {
    expect(html(createElement(Seccion, { titulo: 'T', vista: null, children: createElement('p', null, 'x') }))).toBe('<details class="seccion-tecnica" data-seccion-tecnica="T"><summary><h2>T</h2></summary><p>x</p></details>')
    expect(html(createElement(Seccion, { titulo: 'T', vista: null, resumen: ['Uno.', 'Dos.'], children: createElement('p', null, 'x') }))).toContain('<small>Uno.</small><small>Dos.</small>')
    expect(html(createElement(Seccion, { titulo: 'T', vista: 'SENCILLA', children: createElement('p', null, 'x') }))).toContain('<details')
  })
})

describe('Inicio: la tabla por categoría', () => {
  const CATS = [
    { categoria: 'VIVIENDA', tipo: 'GASTO', esencial: true, total: '1200.00' },
    { categoria: 'SALARIO', tipo: 'INGRESO', esencial: false, total: '10000.00' },
  ] as unknown as CategoriaTotal[]
  const tabla = (v: 'SENCILLA' | 'DETALLADA' | null) => html(createElement(TablaPorCategoria, { categorias: CATS, vista: v }))

  it('SIN capacidad (sin vista): la tabla de siempre, sin «Ver tabla»', () => {
    const h = tabla(null)
    expect(h).toMatch(/^<table class="tabla">/)
    expect(h).not.toContain('Ver tabla')
  })

  it('«Sencilla»: la tabla queda tras «Ver tabla», cerrada', () => {
    const h = tabla('SENCILLA')
    expect(h).toContain('<summary>Ver tabla</summary>')
    expect(h).not.toMatch(/<details[^>]* open/)
  })

  it('«Detallada»: la tabla, abierta', () => {
    expect(tabla('DETALLADA')).toMatch(/<details[^>]* open=""/)
  })

  it('son las mismas cifras en las tres: no se quita ninguna', () => {
    const quitar = (h: string) => h.replace(/ open=""/g, '').replace(/<details[^>]*><summary>Ver tabla<\/summary>/, '').replace('</details>', '')
    expect(quitar(tabla('SENCILLA'))).toBe(tabla(null))
    expect(quitar(tabla('DETALLADA'))).toBe(tabla(null))
    expect(tabla('SENCILLA')).toContain('1,200.00')
  })
})

describe('el componente completo', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('SIN capacidad no espera al perfil: muestra «Cargando» solo por el análisis, como siempre', () => {
    vi.stubGlobal('window', {})
    const h = html(createElement(AnalisisDetalle))
    expect(h).toContain('Identificador de análisis no válido') // sin :id en la ruta de prueba; no se consulta nada
  })
})

describe('lista vacía: el aviso defensivo en los tres estilos', () => {
  for (const estilo of ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS'] as const) {
    it(`${estilo}: «Este análisis no generó recomendaciones.» con la nota de que su ausencia no garantiza seguridad financiera`, () => {
      const x = lista([], estilo)
      expect(x).toContain('data-recomendaciones="vacio"')
      expect(x).toContain('Este análisis no generó recomendaciones.')
      expect(x).toContain('no garantiza que tu situación financiera sea segura')
      expect(x).not.toContain('<ul class="lista">')
    })
  }

  it('en el detalle completo con la lista vacía y un estilo, el aviso aparece; sin estilo, queda como siempre', () => {
    const conVacia = { ...(ANALISIS as unknown as Record<string, unknown>), recomendaciones: [], hayAlertas: false } as unknown as Analisis
    const det = (estilo: NivelExplicacion | null) => html(createElement(Contenido, { a: conVacia, vista: null, estilo }))
    for (const estilo of ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS'] as const) expect(det(estilo)).toContain('Este análisis no generó recomendaciones.')
    expect(det(null)).not.toContain('no generó')
    expect(det(null)).toContain('<ul class="lista"></ul>')
  })
})

describe('ninguna recomendación se pierde y la prioridad original se conserva (componente, cualquier estilo y caso)', () => {
  for (const estilo of ['UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS', null] as const) {
    for (const [caso, recs] of Object.entries(CASOS)) {
      it(`${estilo ?? 'sin estilo'} · ${caso}`, () => {
        const x = lista(recs, estilo)
        // cada recomendación aparece exactamente una vez, con su número de prioridad y su título originales
        for (const r of recs) {
          expect(x.split(`<strong>${r.prioridad}. Título ${r.prioridad}</strong>`).length - 1, `prioridad ${r.prioridad}`).toBe(1)
          expect(x).toContain(`Explicación ${r.prioridad}`)
        }
        expect(titulos(x).length).toBe(recs.length)
        // ninguna alerta dentro de un pliegue
        const plegado = x.match(/<details data-zona="resto">[\s\S]*?<\/details>/)?.[0] ?? ''
        expect(plegado).not.toContain('class="fila recomendacion alerta"')
      })
    }
  }
})
