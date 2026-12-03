import { describe, expect, it } from 'vitest'
import type { ResumenPeriodo } from '../api/tipos'
import { hayTendencia, mesesDeLaTendencia, puntosDeTendencia, tonoDeRiesgo, tonoDeSalud } from './presentacion'

const resumen = (c: Partial<ResumenPeriodo> = {}): ResumenPeriodo =>
  ({ mes: '2026-10', estado: 'CERRADO', parcial: false, ingresosNetos: '1000.50', gastosConsumo: '0', pagosDeudaReales: '0', egresosTotales: '400.25', excedente: '600.25', cantidadMovimientos: 3, porCategoria: [], ...c }) as ResumenPeriodo

describe('tonos', () => {
  it('salud: buena y excelente en verde; media neutra; baja y crítica en alerta', () => {
    expect(['EXCELENTE', 'BUENA', 'MEDIA', 'BAJA', 'CRITICA'].map((n) => tonoDeSalud(n as never))).toEqual(['ok', 'ok', 'info', 'alerta', 'alerta'])
  })
  it('riesgo: el bajo es bueno, el alto es alerta', () => {
    expect(['BAJO', 'MEDIO', 'ALTO'].map((n) => tonoDeRiesgo(n as never))).toEqual(['ok', 'info', 'alerta'])
  })
})

describe('meses de la tendencia', () => {
  it('seis meses terminando en el elegido, del más antiguo al más reciente', () => {
    expect(mesesDeLaTendencia('2026-11')).toEqual(['2026-06', '2026-07', '2026-08', '2026-09', '2026-10', '2026-11'])
  })
  it('cruza el año', () => {
    expect(mesesDeLaTendencia('2026-02')).toEqual(['2025-09', '2025-10', '2025-11', '2025-12', '2026-01', '2026-02'])
  })
  it('acepta otra cantidad', () => {
    expect(mesesDeLaTendencia('2026-03', 3)).toEqual(['2026-01', '2026-02', '2026-03'])
  })
})

describe('puntos de la tendencia: las cifras mostradas son las que entregó la capa de datos', () => {
  it('conserva las cadenas tal cual y no calcula nada', () => {
    const [p] = puntosDeTendencia(['2026-10'], [resumen()])
    expect(p.ingresos).toBe('1000.50')
    expect(p.salidas).toBe('400.25')
    expect(p.resultado).toBe('600.25')
    expect(p.hayDatos).toBe(true)
  })
  it('un resultado negativo llega tal cual', () => {
    const [p] = puntosDeTendencia(['2026-10'], [resumen({ excedente: '-50.00' })])
    expect(p.resultado).toBe('-50.00')
    expect(p.graficoResultado).toBe(-50)
  })
  it('un mes sin lectura o sin movimientos no cuenta como dato', () => {
    const p = puntosDeTendencia(['2026-09', '2026-10'], [null, resumen({ cantidadMovimientos: 0 })])
    expect(p.map((x) => x.hayDatos)).toEqual([false, false])
    expect(p[0].resultado).toBe('0.00')
  })
  it('la tendencia exige al menos dos meses con movimientos', () => {
    const uno = puntosDeTendencia(['2026-09', '2026-10'], [null, resumen()])
    const dos = puntosDeTendencia(['2026-09', '2026-10'], [resumen(), resumen()])
    expect(hayTendencia(uno)).toBe(false)
    expect(hayTendencia(dos)).toBe(true)
  })
})
