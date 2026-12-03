import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import DonaDePorciones, { TEXTOS_DE_ACTIVOS, TEXTOS_DE_DEUDAS, detalleDe } from '../components/DonaDePorciones'
import { PanoramaVista } from '../components/PanoramaDeCuentas'
import { MAX_PORCIONES, TOKENS_DE_ACTIVO, TOKENS_DE_DEUDA, colorDeTipoDeDeuda, pastelDeDeudas, pastelDelPanoramaDeDeudas, textoAccesibleDelPastel } from './pastel'
import { mostrarImporte } from '../util/formato'
import { panoramaDe } from './presentacion'

const d = (tipo: string, saldoActual: string, activa = true) => ({ tipo, saldoActual, activa }) as { tipo: never; saldoActual: string; activa: boolean }
const p = (monto: string) => ({ monto })

// tarjeta 4 200 + 800 = 5 000 · vehicular 38 000 · hipotecaria 1 200 000 · otros pasivos 3 000 = 1 246 000
const DEUDAS = [d('TARJETA_CREDITO', '4200.00'), d('TARJETA_CREDITO', '800.00'), d('VEHICULAR', '38000.00'), d('HIPOTECARIA', '1200000.00')]
const PASIVOS = [p('1000.00'), p('2000.00')]
const TOTAL = '1246000.00'

describe('dona de deudas por tipo (P5)', () => {
  it('agrupa por TIPO con la suma exacta en centavos y va de mayor a menor', () => {
    const x = pastelDeDeudas(DEUDAS, PASIVOS, TOTAL)!
    expect(x.porciones.map((y) => y.nombre)).toEqual(['Hipotecaria', 'Vehicular', 'Tarjeta de crédito', 'Otros pasivos'])
    expect(x.porciones.map((y) => y.importe)).toEqual(['1200000.00', '38000.00', '5000.00', '3000.00'])
    expect(x.total).toBe(TOTAL)
  })

  it('«Otros pasivos» es una porción aparte con nombre propio y su color', () => {
    const x = pastelDeDeudas(DEUDAS, PASIVOS, TOTAL)!
    const otros = x.porciones.find((y) => y.clave === 'OTROS_PASIVOS')!
    expect(otros.nombre).toBe('Otros pasivos')
    expect(otros.color).toBe('deuda-pasivos')
    expect(otros.importe).toBe('3000.00') // 1 000 + 2 000, suma exacta
    expect(otros.tipo).toBe('CATEGORIA')
  })

  it('los porcentajes son enteros, suman 100 y lo muy chico se escribe «<1 %»', () => {
    const x = pastelDeDeudas(DEUDAS, PASIVOS, TOTAL)!
    expect(x.porciones.map((y) => y.porcentaje)).toEqual([96, 3, 1, 0])
    expect(x.porciones.reduce((s, y) => s + y.porcentaje, 0)).toBe(100)
    expect(x.porciones[3].porcentajeTexto).toBe('<1 %')
  })

  it('solo cuentan las deudas ACTIVAS (como la posición): una inactiva no entra', () => {
    const conInactiva = [...DEUDAS, d('EDUCATIVA', '9999.99', false)]
    const x = pastelDeDeudas(conInactiva, PASIVOS, TOTAL)!
    expect(x.porciones.some((y) => y.clave === 'EDUCATIVA')).toBe(false)
    expect(x.porciones.reduce((s, y) => s + y.centavos, 0n)).toBe(124600000n)
    // si la lista trajera una inactiva que el total no incluye, el cuadre no se rompe; si el total la incluyera, no cuadraría
    expect(pastelDeDeudas(conInactiva, PASIVOS, '1255999.99')).toBeNull()
  })

  it('máximo cinco con nombre más «Otras»: «Otros pasivos» cuenta dentro del máximo y nunca se esconde en «Otras»', () => {
    const seis = [d('HIPOTECARIA', '600.00'), d('VEHICULAR', '500.00'), d('PRESTAMO_PERSONAL', '400.00'), d('TARJETA_CREDITO', '300.00'), d('EDUCATIVA', '200.00'), d('OTRA', '100.00')]
    const x = pastelDeDeudas(seis, [p('10.00')], '2110.00')! // el pasivo es el MÁS chico y aun así lleva nombre
    expect(x.porciones.length).toBe(MAX_PORCIONES + 1)
    expect(x.porciones.slice(0, MAX_PORCIONES).map((y) => y.clave)).toEqual(['HIPOTECARIA', 'VEHICULAR', 'PRESTAMO_PERSONAL', 'TARJETA_CREDITO', 'OTROS_PASIVOS'])
    expect(x.porciones.slice(0, MAX_PORCIONES).some((y) => y.clave === 'OTROS_PASIVOS')).toBe(true)
    const otras = x.porciones[MAX_PORCIONES]
    expect(otras.tipo).toBe('OTRAS')
    expect(otras.importe).toBe('300.00') // 200 + 100
    expect(otras.incluye.map((y) => y.nombre)).toEqual(['Educativa', 'Otras deudas'])
    expect(x.porciones.some((y) => y.clave === 'OTROS_PASIVOS' && y.tipo === 'OTRAS')).toBe(false)
    expect(x.porciones.reduce((s, y) => s + y.porcentaje, 0)).toBe(100)
  })

  it('elige los tipos más grandes aunque la lista venga en cualquier orden', () => {
    const alReves = [d('OTRA', '100.00'), d('EDUCATIVA', '200.00'), d('TARJETA_CREDITO', '300.00'), d('PRESTAMO_PERSONAL', '400.00'), d('VEHICULAR', '500.00'), d('HIPOTECARIA', '600.00')]
    const x = pastelDeDeudas(alReves, [p('10.00')], '2110.00')!
    expect(x.porciones.slice(0, MAX_PORCIONES).map((y) => y.clave)).toEqual(['HIPOTECARIA', 'VEHICULAR', 'PRESTAMO_PERSONAL', 'TARJETA_CREDITO', 'OTROS_PASIVOS'])
    expect(x.porciones[MAX_PORCIONES].incluye.map((y) => y.nombre)).toEqual(['Educativa', 'Otras deudas'])
  })

  it('sin otros pasivos caben cinco tipos con nombre', () => {
    const cinco = [d('HIPOTECARIA', '500.00'), d('VEHICULAR', '400.00'), d('PRESTAMO_PERSONAL', '300.00'), d('TARJETA_CREDITO', '200.00'), d('EDUCATIVA', '100.00')]
    const x = pastelDeDeudas(cinco, [], '1500.00')!
    expect(x.porciones.length).toBe(MAX_PORCIONES)
    expect(x.porciones.some((y) => y.tipo === 'OTRAS')).toBe(false)
    const seis = pastelDeDeudas([...cinco, d('OTRA', '50.00')], [], '1550.00')!
    expect(seis.porciones.length).toBe(MAX_PORCIONES + 1)
    expect(seis.porciones[MAX_PORCIONES].incluye.map((y) => y.nombre)).toEqual(['Otras deudas'])
  })

  it('con una sola porción se dibuja igual (100 %)', () => {
    const solo = pastelDeDeudas([d('TARJETA_CREDITO', '4200.00')], [], '4200.00')!
    expect(solo.porciones.length).toBe(1)
    expect(solo.porciones[0].porcentaje).toBe(100)
    expect(solo.porciones[0].porcentajeTexto).toBe('100 %')
    const soloPasivos = pastelDeDeudas([], [p('700.00')], '700.00')!
    expect(soloPasivos.porciones.map((y) => y.clave)).toEqual(['OTROS_PASIVOS'])
    expect(soloPasivos.porciones[0].porcentaje).toBe(100)
  })

  it('si no cuadra con lo que debes, o los datos no son importes, no hay dona', () => {
    expect(pastelDeDeudas(DEUDAS, PASIVOS, '1246000.01')).toBeNull()
    expect(pastelDeDeudas(DEUDAS, PASIVOS, '0.00')).toBeNull()
    expect(pastelDeDeudas([], [], '0.00')).toBeNull()
    expect(pastelDeDeudas([d('OTRA', 'abc')], [], '10.00')).toBeNull()
    expect(pastelDeDeudas([], [p('xx')], '10.00')).toBeNull()
    expect(pastelDeDeudas([d('OTRA', '-5.00'), d('VEHICULAR', '15.00')], [], '10.00')).toBeNull()
    // un valor negativo que «cuadra» por casualidad tampoco se acepta
    expect(pastelDeDeudas([d('OTRA', '15.00')], [p('20.00'), p('-5.00')], '30.00')).toBeNull()
  })

  it('con Deudas apagado en el perfil o sin listas leídas, no hay dona (queda el panorama de siempre)', () => {
    expect(pastelDelPanoramaDeDeudas(DEUDAS, PASIVOS, TOTAL, false)).toBeNull()
    expect(pastelDelPanoramaDeDeudas(null, PASIVOS, TOTAL, true)).toBeNull()
    expect(pastelDelPanoramaDeDeudas(DEUDAS, null, TOTAL, true)).toBeNull()
    expect(pastelDelPanoramaDeDeudas(DEUDAS, PASIVOS, null, true)).toBeNull()
    expect(pastelDelPanoramaDeDeudas(DEUDAS, PASIVOS, TOTAL, true)?.porciones.length).toBe(4)
  })

  it('no muestra nombres de deudas: solo el tipo (un tipo desconocido se escribe con mayúscula inicial)', () => {
    const x = pastelDeDeudas([d('CRIPTO_PRESTADA', '10.00')], [], '10.00')!
    expect(x.porciones[0].nombre[0]).toBe(x.porciones[0].nombre[0].toUpperCase())
    expect(Object.keys(x.porciones[0])).not.toContain('nombreDeLaDeuda')
  })
})

describe('colores de «Lo que debes»', () => {
  it('cada tipo de deuda y «Otros pasivos» tienen color propio, distinto entre sí y de los de activos', () => {
    expect(TOKENS_DE_DEUDA.length).toBe(7)
    expect(new Set(TOKENS_DE_DEUDA).size).toBe(7)
    for (const t of TOKENS_DE_DEUDA) expect(TOKENS_DE_ACTIVO).not.toContain(t)
    expect(colorDeTipoDeDeuda('HIPOTECARIA')).toBe('deuda-hipoteca')
    expect(colorDeTipoDeDeuda('TARJETA_CREDITO')).toBe('deuda-tarjeta')
    expect(colorDeTipoDeDeuda('CRIPTO_PRESTADA')).toBe('otras')
    expect(colorDeTipoDeDeuda(null)).toBe('otras')
  })
})

describe('la dona «Lo que debes» en la pantalla', () => {
  const pastel = () => pastelDeDeudas(DEUDAS, PASIVOS, TOTAL)!

  it('lleva su total al centro, su alternativa en texto con cifras, la leyenda en botones y los colores de los tokens', () => {
    const h = renderToStaticMarkup(createElement(DonaDePorciones, { pastel: pastel(), textos: TEXTOS_DE_DEUDAS }))
    expect(h).toContain('data-dona="deudas"')
    expect(h).toContain('Todo lo que debes</small><strong class="tam-1">1,246,000.00</strong>')
    expect(h).toContain('aria-label="Todo lo que debes 1,246,000.00, repartidas así: Hipotecaria 1,200,000.00 (96 %); Vehicular 38,000.00 (3 %); Tarjeta de crédito 5,000.00 (1 %); Otros pasivos 3,000.00 (&lt;1 %)."')
    expect(h.match(/<button type="button"/g)?.length).toBe(4)
    expect(h.match(/aria-pressed="false"/g)?.length).toBe(4)
    for (const t of ['hipoteca', 'vehicular', 'tarjeta', 'pasivos']) expect(h).toContain(`var(--c-deuda-${t})`)
    expect(h).not.toMatch(/#[0-9a-f]{6}/i)
    expect(textoAccesibleDelPastel(pastel(), mostrarImporte, TEXTOS_DE_DEUDAS.encabezado)).toContain('Todo lo que debes')
  })

  it('el detalle dice «de lo que debes»; en la de activos, «de lo que tienes»; y «Otras» dice qué incluye', () => {
    const primera = pastel().porciones[0]
    expect(detalleDe(primera, TEXTOS_DE_DEUDAS.deQue)).toBe('Hipotecaria: 1,200,000.00, 96 % de lo que debes.')
    expect(detalleDe(primera, TEXTOS_DE_ACTIVOS.deQue)).toContain('de lo que tienes')
    const seis = [d('HIPOTECARIA', '600.00'), d('VEHICULAR', '500.00'), d('PRESTAMO_PERSONAL', '400.00'), d('TARJETA_CREDITO', '300.00'), d('EDUCATIVA', '200.00'), d('OTRA', '100.00')]
    const x = pastelDeDeudas(seis, [p('10.00')], '2110.00')!
    const otras = x.porciones[x.porciones.length - 1]
    expect(detalleDe(otras, TEXTOS_DE_DEUDAS.deQue)).toBe('Otras: 300.00, 14 % de lo que debes. Incluye Educativa 200.00, Otras deudas 100.00.')
  })

  it('sin dona, el panorama conserva las barras de «Lo que debes» con su cifra, y la dona de activos no se ve afectada', () => {
    const posicion = { activosTotales: '108500.00', activosLiquidos: '6500.00', inversiones: '12000.00', reservaEmergencia: '3000.00', saldoDeudas: '1243000.00', pasivosRegistrados: '3000.00', pasivosTotales: TOTAL, patrimonio: '-1137500.00' }
    const h = renderToStaticMarkup(createElement(PanoramaVista, { panorama: panoramaDe(posicion) }))
    expect(h).toContain('data-fila="pasivosTotales"')
    expect(h).toContain('data-fila="saldoDeudas"')
    expect(h).toContain('data-fila="pasivosRegistrados"')
    expect(h).not.toContain('data-dona="deudas"')
  })
})
