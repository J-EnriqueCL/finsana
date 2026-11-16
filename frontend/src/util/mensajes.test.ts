import { describe, expect, it } from 'vitest'
import { ApiError } from '../api/http'
import { explicarMotivo, fraseFallo, fueRechazada, motivosDeError } from './mensajes'

const ctx = { mes: '2026-10', mesesHistorial: 'julio, agosto y septiembre' }

describe('explicarMotivo', () => {
  it('ningún título ni detalle muestra el código técnico', () => {
    for (const c of ['PERIODO_NO_CERRADO', 'SALDOS_NO_DECLARADOS', 'SALDOS_NO_SON_DEL_CIERRE_DEL_MES', 'SALDOS_REQUIEREN_RECONFIRMACION', 'INGRESOS_NETOS_CERO', 'SIN_REFERENCIA_DE_GASTO', 'GASTO_REFERENCIA_CERO']) {
      const e = explicarMotivo(c, ctx)
      expect(e.codigo).toBe(c)
      expect(`${e.titulo} ${e.detalle}`).not.toMatch(/[A-Z]{3,}_[A-Z_]+/)
      expect(e.accion?.texto).toBeTruthy()
    }
  })

  it('el cero de la referencia se explica según su fuente y no se confunde con la ausencia', () => {
    const promedio = explicarMotivo('GASTO_REFERENCIA_CERO', { ...ctx, fuente: 'PROMEDIO_TRES_MESES_CERRADOS' })
    expect(promedio.detalle).toContain('julio, agosto y septiembre')
    expect(promedio.detalle).toContain('aunque escribas un estimado')
    expect(promedio.accion?.destino).toBe('PERIODOS')

    const estimado = explicarMotivo('GASTO_REFERENCIA_CERO', { ...ctx, fuente: 'ESTIMADO_USUARIO' })
    expect(estimado.detalle).toContain('suman cero')
    expect(estimado.accion?.destino).toBe('GASTOS')

    const ausente = explicarMotivo('SIN_REFERENCIA_DE_GASTO', ctx)
    expect(ausente.titulo).toBe('No podemos calcular cuánto dura tu reserva')
    expect(ausente.detalle).toContain('Falta una referencia válida')
  })

  it('un código desconocido no rompe y remite a los detalles técnicos', () => {
    expect(explicarMotivo('OTRO', ctx).detalle).toContain('detalles técnicos')
  })
})

describe('errores', () => {
  const datos = new ApiError(422, 'DATOS_INSUFICIENTES', 'No hay datos suficientes', [
    { campo: 'SIN_REFERENCIA_DE_GASTO', mensaje: 'x' },
    { campo: 'INGRESOS_NETOS_CERO', mensaje: 'y' },
  ])

  it('extrae los motivos solo de un DATOS_INSUFICIENTES', () => {
    expect(motivosDeError(datos)).toEqual(['SIN_REFERENCIA_DE_GASTO', 'INGRESOS_NETOS_CERO'])
    expect(motivosDeError(new ApiError(409, 'PERIODO_YA_CERRADO', 'm'))).toEqual([])
  })

  it('solo afirma que no se hizo ningún cambio cuando el servidor rechazó la operación', () => {
    expect(fueRechazada(datos)).toBe(true)
    expect(fraseFallo(datos, 'analizar')).toContain('No se hizo ningún cambio')

    const sinRespuesta = new ApiError(0, 'TIMEOUT', 'tardó')
    expect(fueRechazada(sinRespuesta)).toBe(false)
    expect(fraseFallo(sinRespuesta, 'cerrar')).toContain('No pudimos confirmar')
    expect(fraseFallo(sinRespuesta, 'cerrar')).not.toContain('ningún cambio')

    const interno = new ApiError(500, 'ERROR_INTERNO', 'fallo')
    expect(fueRechazada(interno)).toBe(false)
    expect(fraseFallo(interno, 'guardar')).not.toContain('No se hizo ningún cambio')
  })
})
