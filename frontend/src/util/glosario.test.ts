import { describe, expect, it } from 'vitest'
import { CLAVE_POR_VARIABLE_FCL, INDICADORES, nombreDelDato } from './glosario'

describe('explicaciones en lenguaje sencillo', () => {
  it('hay definición para cada indicador y puntaje que muestra la app', () => {
    for (const k of ['tasaExcedente', 'cargaDeuda', 'coberturaEmergencia', 'deudaActivos', 'salud', 'riesgo']) {
      const d = INDICADORES[k]
      expect(d, k).toBeTruthy()
      expect(d.quees.length).toBeGreaterThan(20)
      expect(d.comoLeerlo.length).toBeGreaterThan(20)
    }
  })

  it('las variables originales del FCL apuntan a la definición que les toca', () => {
    expect(CLAVE_POR_VARIABLE_FCL).toEqual({ tasa_ahorro: 'tasaExcedente', deuda_ingreso: 'cargaDeuda', meses_emergencia: 'coberturaEmergencia' })
    for (const clave of Object.values(CLAVE_POR_VARIABLE_FCL)) expect(INDICADORES[clave]).toBeTruthy()
  })

  it('son definiciones, no consejos: ningún texto le dice a la persona qué hacer', () => {
    for (const d of Object.values(INDICADORES)) {
      expect(`${d.quees} ${d.comoLeerlo}`).not.toMatch(/deber[ií]as|te recomend|tienes que|debes (pagar|reducir|ahorrar)|ahorra|invierte|reduce tus|paga tu/i)
    }
  })

  it('el riesgo aclara que no es probabilidad de impago ni calificación crediticia', () => {
    expect(INDICADORES.riesgo.comoLeerlo).toMatch(/no es una probabilidad de impago/i)
  })

  it('los datos de evidencia tienen nombre sencillo; los desconocidos se muestran tal cual', () => {
    expect(nombreDelDato('coberturaEmergencia')).toBe('Cobertura de emergencia (meses)')
    expect(nombreDelDato('saldoDeudas')).toBe('Saldo de tus deudas')
    expect(nombreDelDato('algoNuevo')).toBe('algoNuevo')
  })
})
