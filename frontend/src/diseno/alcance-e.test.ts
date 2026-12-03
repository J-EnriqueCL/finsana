import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import css from '../styles.css?raw'
import { PorQueMeLoDicen, QueSignifica } from '../components/Explicacion'
import { IconoDeMovimiento } from '../components/IconoDeMovimiento'
import { Contenido, Seccion } from '../pages/AnalisisDetalle'
import { aplicarAltoDeBarra } from './barraInferior'
import { INDICADORES } from '../util/glosario'
import type { Analisis } from '../api/tipos'

const hoja = css.replace(/\r\n/g, '\n')
const html = (e: Parameters<typeof renderToStaticMarkup>[0]) => renderToStaticMarkup(e)

/** El cuerpo de una regla CSS (hasta su llave de cierre). */
function regla(selector: string): string {
  const i = hoja.indexOf(`\n${selector} {`)
  if (i < 0) throw new Error('no está la regla ' + selector)
  return hoja.slice(hoja.indexOf('{', i) + 1, hoja.indexOf('}', i))
}

describe('Alcance E: botón flotante compacto y con margen', () => {
  it('ya no es un botón ancho de 22rem centrado: es compacto y va a la derecha', () => {
    const boton = regla('.boton-fijo .registrar')
    expect(boton).not.toMatch(/width:\s*min\(100%,\s*22rem\)/)
    expect(boton).toMatch(/width:\s*auto/)
    expect(boton).toMatch(/min-height:\s*48px/)
    expect(regla('.boton-fijo')).toMatch(/justify-content:\s*flex-end/)
  })

  it('el alto de la barra es 72px por omisión y la interfaz lo reemplaza con el alto REAL medido (rem y em no siguen la letra grande en el WebView)', () => {
    expect(hoja).toContain('--alto-barra: 72px;')
    expect(hoja).not.toMatch(/--alto-barra:[^;]*(rem|em)/)
    const puestas: Record<string, string> = {}
    const raiz = {
      setProperty: (k: string, v: string) => void (puestas[k] = v),
      removeProperty: (k: string) => {
        const anterior = puestas[k] ?? ''
        delete puestas[k]
        return anterior
      },
    }
    aplicarAltoDeBarra(raiz, 135.15, true) // letra al 150 %, celular
    expect(puestas['--alto-barra']).toBe('136px')
    aplicarAltoDeBarra(raiz, 72, true)
    expect(puestas['--alto-barra']).toBe('72px')
    aplicarAltoDeBarra(raiz, 80, false) // PC: la barra no es fija, vale la hoja de estilos
    expect(puestas['--alto-barra']).toBeUndefined()
    aplicarAltoDeBarra(raiz, 0, true) // sin medida válida tampoco se inventa nada
    expect(puestas['--alto-barra']).toBeUndefined()
  })

  it('el botón se levanta sobre la barra con ese alto y el contenido deja margen debajo', () => {
    // `--seguro-abajo` es el margen seguro del dispositivo (cero dentro de la app, donde lo aplica la pantalla nativa)
    expect(regla('.boton-fijo')).toContain('bottom: calc(var(--alto-barra) + var(--seguro-abajo) + 0.6rem)')
    expect(regla('.inicio')).toMatch(/padding-bottom:\s*5\.5rem/)
  })
})

describe('Alcance E: objetivos táctiles de 44px', () => {
  it('los enlaces de texto de las filas y los de filtros miden al menos 44px', () => {
    expect(regla('button.enlace')).toMatch(/min-height:\s*44px/)
    expect(regla('.filtros-activos .enlace')).toMatch(/min-height:\s*44px/)
  })
  it('los resúmenes de los pliegues, el «Ver todos», «Volver» y las casillas llegan a 44px', () => {
    expect(hoja).toMatch(/\.bloque-cabecera a,[\s\S]*?a\.volver\s*{[\s\S]*?min-height:\s*44px/)
    expect(hoja).toMatch(/details > summary\s*{\s*padding-block:\s*0\.75rem/)
    expect(hoja).toMatch(/label:has\(> input\[type='checkbox'\]\),[\s\S]*?min-height:\s*44px/)
  })
  it('los pliegues conservan su triángulo: el resumen no se vuelve flex', () => {
    expect(hoja).not.toMatch(/details > summary\s*{[^}]*display:\s*flex/)
  })
})

describe('Alcance E: secciones técnicas plegadas con resumen de dos líneas', () => {
  const ANALISIS = {
    id: 1,
    periodo: '2026-10',
    creadoEn: '2026-11-20T01:46:00Z',
    versionModelo: 'v1',
    huellaModelo: 'abcdef0123456789',
    resultado: { salud: { puntaje: '50.00', puntajeOriginal: '50.00', nivel: 'MEDIA' }, riesgo: { puntaje: '40.00', puntajeOriginal: '40.00', nivel: 'MEDIO' } },
    hayAlertas: false,
    datos: {
      periodoCerradoEn: '2026-11-01T10:00:00Z',
      saldos: { fechaSaldo: '2026-10-31', capturadoEn: '2026-11-01T10:00:00Z', procedencia: 'DECLARADO_USUARIO' },
      flujo: { ingresosNetos: '10000.00', gastosConsumo: '4000.00', pagosDeudaReales: '0.00', egresosTotales: '4000.00', excedente: '6000.00' },
      patrimonio: { activosTotales: '5000.00', activosLiquidos: '5000.00', inversiones: '0.00', reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', pasivosTotales: '1000.00', patrimonio: '4000.00', cuotasPrevistas: '600.00' },
      referenciaGasto: { metodo: 'ESTIMADO_USUARIO', mesesUtilizados: [], gastoEsencialMensual: '2000.00', cuotasPrevistas: '600.00', gastoReferenciaMensual: '2600.00' },
    },
    indicadores: {
      tasaExcedente: { variableFcl: 'tasa_ahorro', valorOriginal: '60', valorEvaluado: '50', recortado: true },
      cargaDeuda: { variableFcl: 'deuda_ingreso', valorOriginal: '6', valorEvaluado: '6', recortado: false },
      coberturaEmergencia: { variableFcl: 'meses_emergencia', valorOriginal: '1.15', valorEvaluado: '1.15', recortado: false },
      deudaActivos: { valor: '20', motivo: null, mensaje: null },
    },
    explicacion: {
      porIndicadores: [
        { variableFcl: 'tasa_ahorro', valorOriginal: '60', valorEvaluado: '50', recortado: true, significado: 'Tasa de excedente', universoMinimo: '0', universoMaximo: '50', nota: 'n' },
        { variableFcl: 'deuda_ingreso', valorOriginal: '6', valorEvaluado: '6', recortado: false, significado: 'Carga de deuda', universoMinimo: '0', universoMaximo: '100', nota: 'n' },
        { variableFcl: 'meses_emergencia', valorOriginal: '1.15', valorEvaluado: '1.15', recortado: false, significado: 'Cobertura', universoMinimo: '0', universoMaximo: '12', nota: 'n' },
      ],
      trazaInferencia: {
        origen: 'x',
        descripcion: 'Traza.',
        reglas: [
          { bloque: 'A', numero: 1, grado: '0.8' },
          { bloque: 'A', numero: 2, grado: '0.2' },
        ],
      },
      limitaciones: ['Una limitación.'],
    },
    recomendaciones: [
      { codigo: 'R1', prioridad: 1, tipo: 'ALERTA', categoria: 'x', titulo: 'Título A', explicacion: 'Explicación A', evidencia: { coberturaEmergencia: '1.15', saldoDeudas: '1000.00' } },
    ],
  } as unknown as Analisis
  const detalle = () => html(createElement(Contenido, { a: ANALISIS, vista: null, estilo: null }))

  it('sin vista, las tres secciones técnicas salen plegadas (sin «open») y con su encabezado h2', () => {
    const h = detalle()
    for (const s of ['Indicadores que entraron al motor', 'Datos usados', 'Reglas activadas del motor']) {
      expect(h).toMatch(new RegExp(`<details class="seccion-tecnica" data-seccion-tecnica="${s}"><summary><h2>${s}</h2>`))
    }
    expect(h).not.toMatch(/<details class="seccion-tecnica"[^>]* open/)
  })

  it('cada resumen son DOS líneas con datos del propio análisis', () => {
    const h = detalle()
    const resumenes = [...h.matchAll(/<summary><h2>([^<]+)<\/h2>((?:<small>[^<]*<\/small>)+)<\/summary>/g)]
    expect(resumenes.length).toBe(3)
    for (const [, , smalls] of resumenes) expect(smalls.match(/<small>/g)?.length).toBe(2)
    expect(h).toContain('Los 3 valores con los que el motor calculó tu salud y tu riesgo.')
    expect(h).toContain('1 se salió del rango del modelo y se ajustó a su límite.')
    expect(h).toContain('Excedente 6,000.00')
    expect(h).toContain('2 reglas se activaron en el cálculo.')
  })

  it('el contenido completo sigue ahí, plegado o no: no se quita ningún dato', () => {
    const h = detalle()
    for (const dato of ['Ingresos netos', 'Reserva de emergencia', 'Traza.', '0.8', 'Una limitación.', 'Universo del modelo']) expect(h).toContain(dato)
  })

  it('sin traza, el resumen lo dice en una línea y no inventa reglas', () => {
    const sinTraza = { ...ANALISIS, explicacion: { ...ANALISIS.explicacion, trazaInferencia: null } } as Analisis
    const h = html(createElement(Contenido, { a: sinTraza, vista: null, estilo: null }))
    expect(h).toContain('<small>La traza del motor no está disponible para este análisis.</small>')
  })

  it('«¿Por qué me dicen esto?»: nombres sencillos de los datos y ninguna clave técnica a la vista', () => {
    const h = detalle()
    expect(h).toContain('<summary>¿Por qué me dicen esto?</summary>')
    expect(h).toContain('Cobertura de emergencia (meses): 1.15')
    expect(h).toContain('Saldo de tus deudas: 1000.00')
    expect(h).not.toContain('<code>coberturaEmergencia</code>')
  })

  it('«¿Qué significa?» en cada indicador y en salud y riesgo', () => {
    const h = detalle()
    for (const k of ['salud', 'riesgo', 'tasaExcedente', 'cargaDeuda', 'coberturaEmergencia']) expect(h).toContain(`data-explicacion="${k}"`)
  })
})

describe('Alcance E: explicaciones y filas', () => {
  it('QueSignifica muestra la definición y el cómo leerla; sin definición no muestra nada', () => {
    const h = html(createElement(QueSignifica, { clave: 'tasaExcedente' }))
    expect(h).toContain('<summary>¿Qué significa?</summary>')
    expect(h).toContain(INDICADORES.tasaExcedente.quees)
    expect(html(createElement(QueSignifica, { clave: 'noExiste' }))).toBe('')
  })
  it('PorQueMeLoDicen es un pliegue cerrado', () => {
    const h = html(createElement(PorQueMeLoDicen, null, createElement('p', null, 'x')))
    expect(h).toContain('<summary>¿Por qué me dicen esto?</summary>')
    expect(h).not.toContain(' open')
  })
  it('el icono de un movimiento: ingreso en verde, gasto con el color de su categoría, deuda con el suyo', () => {
    expect(html(createElement(IconoDeMovimiento, { m: { tipo: 'INGRESO', categoria: 'SALARIO' }, clase: 'fila-icono' }))).toContain('fila-icono ingreso')
    expect(html(createElement(IconoDeMovimiento, { m: { tipo: 'GASTO', categoria: 'VIVIENDA' }, clase: 'fila-icono' }))).toContain('--cat:var(--c-vivienda)')
    expect(html(createElement(IconoDeMovimiento, { m: { tipo: 'PAGO_DEUDA', categoria: null }, clase: 'reciente-icono' }))).toContain('--cat:var(--c-deuda)')
  })
  it('Seccion con vista elegida se comporta como en B4b (abierta en «Detallada»)', () => {
    const h = html(createElement(Seccion, { titulo: 'T', vista: 'DETALLADA', children: createElement('p', null, 'x') }))
    expect(h).toContain('<details class="seccion-analisis" open=""')
  })
})
