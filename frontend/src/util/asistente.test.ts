import { describe, expect, it } from 'vitest'
import type { RequisitosAnalisis } from '../api/tipos'
import {
  borradorDeValores, borradorInicial, borradorVacio, cambiosFrente, estadoEstimado, hayQueGuardar, solicitudDe, sugerenciaDeSeleccion, totalBienes, valoresDe,
  type Borrador,
} from './asistente'

function requisitos(parcial: Partial<RequisitosAnalisis> = {}, fuente: RequisitosAnalisis['referencia']['fuente'] = 'FALTA_ESTIMADO'): RequisitosAnalisis {
  return {
    mes: '2026-10', mesTerminado: true, estado: 'ABIERTO', cerradoEn: null, fechaSaldoEsperada: '2026-10-31',
    movimientos: { cantidad: 3, ingresosNetos: '10000.00', gastosConsumo: '4000.00', pagosDeudaReales: '0.00', egresosTotales: '4000.00', excedente: '6000.00' },
    saldos: null, suficiencia: { suficiente: false, motivos: [] },
    historial: { meses: [], todosCerrados: fuente === 'PROMEDIO_TRES_MESES_CERRADOS', promedioEsencial: null },
    gastosBasicosDelMes: { total: '4000.00', porCategoria: [] },
    referencia: { fuente, disponible: false, metodo: null, mesesUtilizados: [], gastoEsencialMensual: null, cuotasPrevistas: null, gastoReferenciaMensual: null, motivo: null, mensaje: null },
    puedeAnalizar: false, motivos: [], listoParaCerrar: false, ...parcial,
  }
}

function completo(extra: Partial<Borrador> = {}): Borrador {
  return {
    ...borradorVacio(), liquido: '5000', reserva: { valor: '3000', no: false }, inversiones: { valor: '2000', no: false }, otros: { valor: '1000', no: false },
    deudas: { valor: '1000', no: false }, pasivos: { valor: '', no: true }, cuotas: { valor: '600', no: false }, ...extra,
  }
}

describe('valores del borrador', () => {
  it('la reserva está dentro del dinero disponible y no se suma otra vez', () => {
    const { valores, problemas } = valoresDe(completo())
    expect(problemas).toEqual([])
    expect(totalBienes(valores!)).toBe('8000.00') // 5000 + 2000 + 1000, no 11000
  })

  it('una reserva mayor que el dinero disponible se rechaza', () => {
    const r = valoresDe(completo({ reserva: { valor: '6000', no: false } }))
    expect(r.valores).toBeNull()
    expect(r.problemas.join(' ')).toContain('parte del dinero disponible')
  })

  it('un campo opcional vacío no se interpreta como cero: hay que escribir o marcar «No tengo»', () => {
    const r = valoresDe(completo({ inversiones: { valor: '', no: false } }))
    expect(r.valores).toBeNull()
    expect(r.problemas.join(' ')).toContain('Inversiones')
    const conNo = valoresDe(completo({ inversiones: { valor: '', no: true } }))
    expect(conNo.valores?.inversiones).toBe('0.00')
  })

  it('el dinero disponible es obligatorio y los importes inválidos no pasan', () => {
    expect(valoresDe(completo({ liquido: '' })).valores).toBeNull()
    expect(valoresDe(completo({ liquido: '12.345' })).valores).toBeNull()
    // Cero disponible es válido (con reserva en cero); con una reserva de 3000 sería inválido porque la reserva está dentro del dinero.
    expect(valoresDe(completo({ liquido: '0', reserva: { valor: '', no: true } })).valores?.liquidos).toBe('0')
    expect(valoresDe(completo({ liquido: '0' })).valores).toBeNull()
  })
})

describe('solicitud para guardar', () => {
  it('con promedio no se pide ni se envía un estimado nuevo, y uno ya guardado se conserva', () => {
    const req = requisitos({}, 'PROMEDIO_TRES_MESES_CERRADOS')
    expect(solicitudDe(completo(), req)?.gastoEsencialEstimado).toBeUndefined()
    const conGuardado = requisitos(
      { saldos: { fechaSaldo: '2026-10-31', capturadoEn: 'x', procedencia: 'DECLARADO_USUARIO', requiereReconfirmacion: false, gastoEsencialEstimado: '777.00',
        posicion: { activosTotales: '8000.00', activosLiquidos: '5000.00', inversiones: '2000.00', reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', pasivosTotales: '1000.00', patrimonio: '7000.00', cuotasPrevistas: '600.00' } } },
      'PROMEDIO_TRES_MESES_CERRADOS',
    )
    expect(solicitudDe(completo(), conGuardado)?.gastoEsencialEstimado).toBe('777.00')
  })

  it('sin promedio exige una cifra decidida y la envía como estimado', () => {
    const req = requisitos()
    expect(solicitudDe(completo(), req)).toBeNull() // falta decidir el gasto básico
    const s = solicitudDe(completo({ estimado: '1500', estimadoDecidido: true }), req)!
    expect(s.gastoEsencialEstimado).toBe('1500')
    expect(s.fechaSaldo).toBe('2026-10-31')
    expect(s.activosTotales).toBe('8000.00')
    expect(s.procedencia).toBe('DECLARADO_USUARIO')
  })

  it('un cero confirmado se envía como cero real, no como ausencia', () => {
    const s = solicitudDe(completo({ estimado: '0', estimadoDecidido: true, ceroConfirmado: true }), requisitos())!
    expect(s.gastoEsencialEstimado).toBe('0')
  })

  it('la procedencia es CONFIRMADO solo si se guardan exactamente los valores ofrecidos', () => {
    const base = valoresDe(completo()).valores!
    const b = borradorDeValores(base, 'HOY', '2026-11-03', null)
    const req = requisitos()
    const sinTocar = solicitudDe({ ...b, estimado: '900', estimadoDecidido: true }, req)!
    expect(sinTocar.procedencia).toBe('CONFIRMADO_USUARIO')
    const tocado = solicitudDe({ ...b, liquido: '5001', estimado: '900', estimadoDecidido: true }, req)!
    expect(tocado.procedencia).toBe('DECLARADO_USUARIO')
  })
})

describe('estimado y cero', () => {
  it('sin cifra decidida no se puede continuar', () => {
    expect(estadoEstimado(completo(), '600').puedeContinuar).toBe(false)
  })
  it('una cifra positiva continúa sin avisos', () => {
    const e = estadoEstimado(completo({ estimado: '1500', estimadoDecidido: true }), '600')
    expect(e).toEqual({ puedeContinuar: true, falta: null, avisos: [] })
  })
  it('un cero exige confirmación explícita', () => {
    const e = estadoEstimado(completo({ estimado: '0', estimadoDecidido: true }), '600')
    expect(e.puedeContinuar).toBe(false)
    expect(e.falta).toContain('de verdad no tienes gastos básicos')
  })
  it('cero confirmado con cuotas positivas: advierte que la referencia será solo deuda y pide aceptarlo', () => {
    const pendiente = estadoEstimado(completo({ estimado: '0', estimadoDecidido: true, ceroConfirmado: true }), '600')
    expect(pendiente.puedeContinuar).toBe(false)
    expect(pendiente.falta).toContain('solo por tus pagos mensuales de deuda')
    const aceptado = estadoEstimado(completo({ estimado: '0', estimadoDecidido: true, ceroConfirmado: true, soloDeudaAceptado: true }), '600')
    expect(aceptado.puedeContinuar).toBe(true)
    expect(aceptado.avisos[0]).toContain('solo por tus pagos mensuales de deuda')
  })
  it('cero confirmado sin cuotas: se puede guardar pero se avisa que el análisis seguirá bloqueado', () => {
    const e = estadoEstimado(completo({ estimado: '0.00', estimadoDecidido: true, ceroConfirmado: true }), '0')
    expect(e.puedeContinuar).toBe(true)
    expect(e.avisos[0]).toContain('seguirá bloqueado')
  })
})

describe('diferencias con lo guardado', () => {
  const guardado = requisitos({
    saldos: { fechaSaldo: '2026-10-31', capturadoEn: 'x', procedencia: 'DECLARADO_USUARIO', requiereReconfirmacion: false, gastoEsencialEstimado: '1000.00',
      posicion: { activosTotales: '8000.00', activosLiquidos: '5000.00', inversiones: '2000.00', reservaEmergencia: '3000.00', saldoDeudas: '1000.00', pasivosRegistrados: '0.00', pasivosTotales: '1000.00', patrimonio: '7000.00', cuotasPrevistas: '600.00' } },
  })

  it('el borrador inicial de un mes con saldos guardados no cambia nada', () => {
    const b = borradorInicial(guardado)
    expect(b.origen).toBe('GUARDADO')
    expect(cambiosFrente(b, guardado)).toEqual([])
    expect(hayQueGuardar(b, guardado)).toBe(false)
  })

  it('cambiar un valor lo lista con el antes y el después; no se sobrescribe en silencio', () => {
    const b = { ...borradorInicial(guardado), liquido: '5500' }
    const c = cambiosFrente(b, guardado)
    expect(c).toEqual([{ campo: 'Dinero disponible', antes: '5000.00', despues: '5500' }])
    expect(hayQueGuardar(b, guardado)).toBe(true)
  })

  it('un mes sin saldos siempre tiene algo que guardar', () => {
    expect(hayQueGuardar(completo({ estimado: '1', estimadoDecidido: true }), requisitos())).toBe(true)
  })
})

describe('sugerencia de gasto básico', () => {
  const movs = [{ id: 1, monto: '1200.50' }, { id: 2, monto: '800.25' }, { id: 3, monto: '0.10' }]
  it('suma lo no excluido con exactitud', () => {
    expect(sugerenciaDeSeleccion(movs, [])).toBe('2000.85')
    expect(sugerenciaDeSeleccion(movs, [2])).toBe('1200.60')
    expect(sugerenciaDeSeleccion(movs, [1, 2, 3])).toBe('0.00')
  })
})
