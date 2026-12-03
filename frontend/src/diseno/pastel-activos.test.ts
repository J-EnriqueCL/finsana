import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import css from '../styles.css?raw'
import DonaDePorciones, { TEXTOS_DE_ACTIVOS, TEXTOS_DE_SALIDAS, detalleDe, tamanoDelTotal } from '../components/DonaDePorciones'
import { PanoramaVista } from '../components/PanoramaDeCuentas'
import { mostrarImporte } from '../util/formato'
import { MAX_PORCIONES, TOKENS_DE_ACTIVO, colorDeActivo, pastelDeActivos, pastelDelPanorama, textoAccesibleDelPastel } from './pastel'
import { panoramaDe } from './presentacion'

const a = (tipo: string, valor: string) => ({ tipo, valor }) as { tipo: never; valor: string }

// Dinero 6 500 + Inversiones 12 000 + Vehículo 90 000 = 108 500
const ACTIVOS = [a('LIQUIDO', '2500.00'), a('LIQUIDO', '4000.00'), a('INVERSION', '12000.00'), a('VEHICULO', '90000.00')]
const TOTAL = '108500.00'

describe('dona de activos por tipo (P4)', () => {
  it('agrupa por TIPO con la suma exacta en centavos y va de mayor a menor', () => {
    const p = pastelDeActivos(ACTIVOS, TOTAL)!
    expect(p.porciones.map((x) => x.nombre)).toEqual(['Vehículos', 'Inversiones', 'Dinero'])
    expect(p.porciones.map((x) => x.importe)).toEqual(['90000.00', '12000.00', '6500.00'])
    expect(p.total).toBe(TOTAL)
  })

  it('los porcentajes son enteros y suman 100', () => {
    const p = pastelDeActivos(ACTIVOS, TOTAL)!
    expect(p.porciones.map((x) => x.porcentaje)).toEqual([83, 11, 6])
    expect(p.porciones.reduce((s, x) => s + x.porcentaje, 0)).toBe(100)
  })

  it('usa la lista de activos, no los saldos: ningún dato declarado interviene (solo tipo y valor)', () => {
    const p = pastelDeActivos([a('INMUEBLE', '1000000.00'), a('OTRO', '50.00')], '1000050.00')!
    expect(p.porciones.map((x) => x.clave)).toEqual(['INMUEBLE', 'OTRO'])
    expect(p.porciones[1].porcentajeTexto).toBe('<1 %')
  })

  it('un tipo sin activos no aparece, y varios activos de un tipo suman en uno solo', () => {
    const p = pastelDeActivos([a('LIQUIDO', '0.10'), a('LIQUIDO', '0.20')], '0.30')!
    expect(p.porciones.length).toBe(1)
    expect(p.porciones[0].importe).toBe('0.30') // 0.10 + 0.20 sin error de coma flotante
  })

  it('máximo cinco porciones con nombre más «Otras» (con los cinco tipos de hoy nunca hace falta, pero la regla vale)', () => {
    const todos = ['LIQUIDO', 'INVERSION', 'INMUEBLE', 'VEHICULO', 'OTRO'].map((t, i) => a(t, `${(5 - i) * 100}.00`))
    expect(pastelDeActivos(todos, '1500.00')!.porciones.length).toBe(MAX_PORCIONES)
    const siete = [...todos, a('CRIPTO', '60.00'), a('ARTE', '40.00')]
    const p = pastelDeActivos(siete, '1600.00')!
    expect(p.porciones.length).toBe(MAX_PORCIONES + 1)
    const otras = p.porciones[MAX_PORCIONES]
    expect(otras.tipo).toBe('OTRAS')
    expect(otras.importe).toBe('100.00')
    expect(otras.incluye.map((x) => x.nombre)).toEqual(['Cripto', 'Arte'])
    expect(p.porciones.reduce((s, x) => s + x.porcentaje, 0)).toBe(100)
  })

  it('si no cuadra con lo que tienes, o los datos no son importes, no hay dona', () => {
    expect(pastelDeActivos(ACTIVOS, '108500.01')).toBeNull()
    expect(pastelDeActivos(ACTIVOS, '0.00')).toBeNull()
    expect(pastelDeActivos([], '0.00')).toBeNull()
    expect(pastelDeActivos([a('LIQUIDO', 'abc')], '10.00')).toBeNull()
    expect(pastelDeActivos([a('LIQUIDO', '-5.00'), a('OTRO', '15.00')], '10.00')).toBeNull()
    // un valor negativo que "cuadra" por casualidad tampoco se acepta
    expect(pastelDeActivos([a('LIQUIDO', '15.00'), a('OTRO', '-5.00')], '15.00')).toBeNull()
  })

  it('con Inversiones apagado en el perfil o sin datos leídos, no hay dona (queda el panorama de siempre)', () => {
    expect(pastelDelPanorama(ACTIVOS, TOTAL, false)).toBeNull()
    expect(pastelDelPanorama(null, TOTAL, true)).toBeNull()
    expect(pastelDelPanorama(ACTIVOS, null, true)).toBeNull()
    expect(pastelDelPanorama(ACTIVOS, TOTAL, true)?.porciones.length).toBe(3)
  })
})

describe('colores de la dona de activos: coherentes con la de salidas', () => {
  const hoja = css.replace(/\r\n/g, '\n')
  const token = (nombre: string, bloque: 'claro' | 'oscuro') => {
    const i = bloque === 'claro' ? hoja.indexOf('\n:root {') : hoja.indexOf(":root[data-tema='oscuro'] {")
    const cuerpo = hoja.slice(hoja.indexOf('{', i) + 1, hoja.indexOf('\n}', i))
    return cuerpo.match(new RegExp(`--c-${nombre}:\\s*([^;]+);`))?.[1].trim()
  }
  // cada tipo de activo usa un tono de la MISMA paleta que las categorías de gasto
  const PAR: Array<[string, string]> = [
    ['activo-liquido', 'educacion'],
    ['activo-inversion', 'vivienda'],
    ['activo-inmueble', 'servicios'],
    ['activo-vehiculo', 'alimentacion'],
    ['activo-otro', 'otros-gastos'],
  ]
  for (const bloque of ['claro', 'oscuro'] as const) {
    it(`tema ${bloque}: cada tipo de activo comparte tono con una categoría de la dona de salidas`, () => {
      for (const [activo, categoria] of PAR) {
        expect(token(activo, bloque), activo).toBeTruthy()
        expect(token(activo, bloque)).toBe(token(categoria, bloque))
      }
    })
  }
  it('los cinco tipos tienen color propio y distinto, y uno desconocido usa el de «Otras»', () => {
    expect(new Set(TOKENS_DE_ACTIVO).size).toBe(5)
    expect(colorDeActivo('INMUEBLE')).toBe('activo-inmueble')
    expect(colorDeActivo('CRIPTO')).toBe('otras')
  })
})

describe('«Lo que tienes» en Mis cuentas', () => {
  const POSICION = { activosTotales: TOTAL, activosLiquidos: '6500.00', inversiones: '12000.00', reservaEmergencia: '3000.00', saldoDeudas: '42200.00', pasivosRegistrados: '0.00', pasivosTotales: '42200.00', patrimonio: '66300.00' }
  const panorama = () => panoramaDe(POSICION)

  it('la dona de activos lleva su total al centro, su alternativa en texto, la leyenda en botones y las porciones con su nombre, importe y porcentaje', () => {
    const p = pastelDeActivos(ACTIVOS, TOTAL)!
    const h = renderToStaticMarkup(createElement(DonaDePorciones, { pastel: p, textos: TEXTOS_DE_ACTIVOS }))
    expect(h).toContain('data-dona="activos"')
    expect(h).toContain('Todo lo que tienes</small><strong class="tam-0">108,500.00</strong>')
    expect(h).toContain('aria-label="Todo lo que tienes 108,500.00, repartidas así: Vehículos 90,000.00 (83 %); Inversiones 12,000.00 (11 %); Dinero 6,500.00 (6 %)."')
    expect(h.match(/<button type="button"/g)?.length).toBe(3)
    expect(h.match(/aria-pressed="false"/g)?.length).toBe(3)
    expect(h).toContain('var(--c-activo-vehiculo)')
    expect(h).not.toMatch(/#[0-9a-f]{6}/i)
    expect(textoAccesibleDelPastel(p, mostrarImporte, TEXTOS_DE_ACTIVOS.encabezado)).toContain('Todo lo que tienes 108,500.00')
  })

  it('sin dona, el panorama conserva las barras de siempre (cada una con su cifra)', () => {
    const h = renderToStaticMarkup(createElement(PanoramaVista, { panorama: panorama() }))
    expect(h).toContain('data-fila="activosTotales"')
    expect(h).toContain('data-fila="activosLiquidos"')
    expect(h).toContain('data-fila="inversiones"')
    expect(h).not.toContain('class="dona"')
  })

  it('«Lo que debes» sigue con sus barras en cualquier caso', () => {
    const h = renderToStaticMarkup(createElement(PanoramaVista, { panorama: panorama() }))
    expect(h).toContain('Lo que debes')
    expect(h).toContain('data-fila="pasivosTotales"')
    expect(h).toContain('data-fila="saldoDeudas"')
  })
})

describe('el detalle de una porción', () => {
  it('cada dona dice de qué es el porcentaje: lo que tienes, o tus salidas del mes', () => {
    const p = pastelDeActivos(ACTIVOS, TOTAL)!.porciones[0]
    expect(detalleDe(p, TEXTOS_DE_ACTIVOS.deQue)).toBe('Vehículos: 90,000.00, 83 % de lo que tienes.')
    expect(detalleDe(p, TEXTOS_DE_SALIDAS.deQue)).toBe('Vehículos: 90,000.00, 83 % de tus salidas del mes.')
    expect(TEXTOS_DE_ACTIVOS.clave).toBe('activos')
  })
  it('«Otras» dice qué incluye', () => {
    const siete = ['LIQUIDO', 'INVERSION', 'INMUEBLE', 'VEHICULO', 'OTRO'].map((t, i) => a(t, `${(5 - i) * 100}.00`)).concat([a('CRIPTO', '60.00'), a('ARTE', '40.00')])
    const porciones = pastelDeActivos(siete, '1600.00')!.porciones
    const otras = porciones[porciones.length - 1]
    expect(detalleDe(otras, 'lo que tienes')).toBe('Otras: 100.00, 6 % de lo que tienes. Incluye Cripto 60.00, Arte 40.00.')
  })
})

describe('el total del centro de la dona', () => {
  it('se achica según su largo y nunca se parte en dos renglones', () => {
    expect(tamanoDelTotal('9,650.00')).toBe(0)
    expect(tamanoDelTotal('10,723.45')).toBe(0)
    expect(tamanoDelTotal('1,611,000.00')).toBe(1)
    expect(tamanoDelTotal('99,999,999.99')).toBe(1)
    expect(tamanoDelTotal('1,000,000,000.00')).toBe(2)
    expect(tamanoDelTotal('999,999,999,999.99')).toBe(3)
    const hoja = css.replace(/\r\n/g, '\n')
    expect(hoja).toMatch(/\.dona-centro strong\s*{[^}]*white-space:\s*nowrap/)
    expect(hoja).not.toMatch(/\.dona-centro strong\s*{[^}]*overflow-wrap:\s*anywhere/)
  })
  it('la dona pone la clase de tamaño según el total', () => {
    const grande = pastelDeActivos([a('INMUEBLE', '1500000.00'), a('OTRO', '111000.00')], '1611000.00')!
    expect(renderToStaticMarkup(createElement(DonaDePorciones, { pastel: grande, textos: TEXTOS_DE_ACTIVOS }))).toContain('<strong class="tam-1">1,611,000.00</strong>')
    const chico = pastelDeActivos([a('LIQUIDO', '100.00')], '100.00')!
    expect(renderToStaticMarkup(createElement(DonaDePorciones, { pastel: chico, textos: TEXTOS_DE_ACTIVOS }))).toContain('<strong class="tam-0">100.00</strong>')
  })
})
