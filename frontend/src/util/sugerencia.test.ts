import { describe, expect, it } from 'vitest'
import { PALABRAS_POR_CATEGORIA, normalizar, sugerirCategoria } from './sugerencia'
import { EJEMPLOS } from './sugerencia-ejemplos'

const GASTOS = ['VIVIENDA', 'ALIMENTACION', 'TRANSPORTE', 'SERVICIOS', 'SALUD', 'EDUCACION', 'ENTRETENIMIENTO', 'OTROS_GASTOS']
const INGRESOS = ['SALARIO', 'NEGOCIO', 'OTROS_INGRESOS']
const TODAS = [...GASTOS, ...INGRESOS]
const g = (concepto: string) => sugerirCategoria(concepto, 'GASTO', TODAS)
const i = (concepto: string) => sugerirCategoria(concepto, 'INGRESO', TODAS)

describe('línea base por palabras clave (alcance D)', () => {
  it('compara sin mayúsculas ni acentos', () => {
    expect(normalizar('  SÚPER,  Café! ')).toBe(' super cafe ')
    expect(g('GASOLINA')).toBe('TRANSPORTE')
    expect(g('camion')).toBe('TRANSPORTE')
    expect(g('Útiles')).toBe('EDUCACION')
    expect(i('NÓMINA')).toBe('SALARIO')
  })

  it('solo palabras completas: una palabra dentro de otra no cuenta', () => {
    expect(g('gasto hormiga')).toBe(null) // «gas» no está dentro de «gasto»
    expect(g('superior')).toBe(null)
    expect(g('aguacate')).toBe(null)
    expect(g('gas')).toBe('SERVICIOS')
  })

  it('una expresión de dos palabras exige las dos, seguidas', () => {
    expect(g('seguro médico anual')).toBe('SALUD')
    expect(g('seguro del auto')).toBe(null)
    expect(g('médico')).toBe(null)
  })

  it('si coinciden dos categorías no sugiere; dos palabras de la misma sí', () => {
    expect(g('café en el cine')).toBe(null)
    expect(g('super y despensa')).toBe('ALIMENTACION')
  })

  it('solo categorías del tipo elegido, y nada en pagos de deuda', () => {
    expect(i('gasolina')).toBe(null)
    expect(g('quincena')).toBe(null)
    expect(sugerirCategoria('renta', 'PAGO_DEUDA', TODAS)).toBe(null)
  })

  it('nunca «Otros» y nunca una categoría que el formulario no ofrece', () => {
    expect(Object.keys(PALABRAS_POR_CATEGORIA).filter((c) => c.startsWith('OTROS'))).toEqual([])
    expect(sugerirCategoria('gasolina', 'GASTO', ['ALIMENTACION'])).toBe(null)
  })

  it('un concepto vacío o sin palabras conocidas no sugiere', () => {
    expect(g('')).toBe(null)
    expect(g('   ')).toBe(null)
    expect(g('regalo')).toBe(null)
  })

  it('cada palabra de la lista lleva a su categoría y a ninguna otra', () => {
    for (const [codigo, c] of Object.entries(PALABRAS_POR_CATEGORIA)) {
      for (const palabra of c.palabras) expect(sugerirCategoria(palabra, c.tipo, TODAS), palabra).toBe(codigo)
    }
  })
})

describe('medición de la línea base con ejemplos ficticios (P3, opción B)', () => {
  const resultados = EJEMPLOS.map((e) => ({ ...e, sugerida: sugerirCategoria(e.concepto, e.tipo, TODAS) }))
  const sugeridas = resultados.filter((r) => r.sugerida !== null)
  const acertadas = sugeridas.filter((r) => r.sugerida === r.categoria)

  it('los ejemplos usan categorías válidas de su tipo', () => {
    for (const e of EJEMPLOS) expect(e.tipo === 'GASTO' ? GASTOS : INGRESOS, e.concepto).toContain(e.categoria)
  })

  it('cifras de referencia: cambian solo si cambia la lista, las reglas o los ejemplos', () => {
    const cifras = { ejemplos: EJEMPLOS.length, sugeridas: sugeridas.length, acertadas: acertadas.length }
    const falladas = sugeridas.filter((r) => r.sugerida !== r.categoria).map((r) => `${r.concepto} -> ${r.sugerida}`)
    console.log('línea base: ' + JSON.stringify(cifras) + ' ; sugerencias equivocadas: ' + JSON.stringify(falladas))
    expect(cifras).toEqual(CIFRAS_DE_REFERENCIA)
  })
})

/** Medidas al escribir la línea base; no son un umbral de aceptación (la propuesta no fija ninguno para la línea base). */
const CIFRAS_DE_REFERENCIA = { ejemplos: 68, sugeridas: 47, acertadas: 47 }
