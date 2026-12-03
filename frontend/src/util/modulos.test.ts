import { describe, expect, it } from 'vitest'
import type { Perfil } from '../api/tipos'
import { BORRADOR_INICIAL, aBorrador, cambiarModulo } from './perfil'
import {
  RUTA_FUNCIONES,
  accionesDeActivo,
  atajoDeEnfoque,
  funcionesDesactivadas,
  enLista,
  moduloActivo,
  necesitaExistenciaDeDeudas,
  pestanaInicial,
  planDeReactivacion,
  pestanasVisibles,
  puedeCrearDeuda,
  textoDeLoActivado,
  textoDelConjunto,
  tiposDeActivoCreables,
  tiposDeMovimiento,
} from './modulos'

/** Por omisión TODO activo (BORRADOR_INICIAL deja Inversiones apagado). */
const perfil = (c: Partial<Perfil> = {}): Perfil => ({ ...BORRADOR_INICIAL, moduloInversiones: true, creadoEn: 'x', actualizadoEn: 'x', ...c })
const TODO_APAGADO = perfil({ moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })

describe('módulos activos', () => {
  it('sin perfil todo está activo (como siempre); Gastos siempre', () => {
    for (const m of ['moduloGastos', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'] as const) expect(moduloActivo(null, m)).toBe(true)
    expect(moduloActivo(TODO_APAGADO, 'moduloGastos')).toBe(true)
  })

  it('con perfil, cada módulo es el que dice el perfil', () => {
    expect(moduloActivo(perfil({ moduloDeudas: false }), 'moduloDeudas')).toBe(false)
    expect(moduloActivo(perfil({ moduloDeudas: false }), 'moduloReserva')).toBe(true)
    expect(moduloActivo(perfil({ moduloInversiones: true }), 'moduloInversiones')).toBe(true)
  })

  it('las funciones desactivadas salen en el orden de la pantalla de módulos; sin perfil, ninguna', () => {
    expect(funcionesDesactivadas(null)).toEqual([])
    expect(funcionesDesactivadas(perfil({ moduloInversiones: true }))).toEqual([])
    expect(funcionesDesactivadas(TODO_APAGADO).map((f) => f.modulo)).toEqual(['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'])
    expect(funcionesDesactivadas(perfil({ moduloReserva: false })).map((f) => f.nombre)).toEqual(['Reserva para emergencias'])
  })
})

describe('Mis cuentas: pestañas', () => {
  it('sin perfil o con Deudas activo, las tres pestañas y la inicial es Deudas (como siempre)', () => {
    for (const p of [null, perfil()]) {
      for (const hay of [false, true]) {
        expect(pestanasVisibles(p, hay)).toEqual(['deudas', 'activos', 'pasivos'])
        expect(pestanaInicial(p, hay)).toBe('deudas')
      }
    }
  })

  it('con Deudas apagado y deudas existentes, la pestaña sigue visible y es la inicial (sus datos no se esconden)', () => {
    expect(pestanasVisibles(TODO_APAGADO, true)).toEqual(['deudas', 'activos', 'pasivos'])
    expect(pestanaInicial(TODO_APAGADO, true)).toBe('deudas')
  })

  it('con Deudas apagado y sin deudas, la pestaña se pliega y la inicial es la primera habilitada (nunca una oculta)', () => {
    expect(pestanasVisibles(TODO_APAGADO, false)).toEqual(['activos', 'pasivos'])
    expect(pestanaInicial(TODO_APAGADO, false)).toBe('activos')
    expect(pestanasVisibles(TODO_APAGADO, false)).toContain(pestanaInicial(TODO_APAGADO, false))
  })

  it('Activos y Otros pasivos nunca los controla un módulo', () => {
    for (const p of [null, perfil(), TODO_APAGADO, perfil({ moduloReserva: false }), perfil({ moduloInversiones: false })]) {
      for (const hay of [false, true]) {
        expect(pestanasVisibles(p, hay)).toEqual(expect.arrayContaining(['activos', 'pasivos']))
        expect(pestanasVisibles(p, hay)).toContain(pestanaInicial(p, hay))
      }
    }
  })

  it('«Nueva deuda» solo con Deudas activo', () => {
    expect(puedeCrearDeuda(null)).toBe(true)
    expect(puedeCrearDeuda(perfil())).toBe(true)
    expect(puedeCrearDeuda(perfil({ moduloDeudas: false }))).toBe(false)
  })
})

describe('activos: creación retirada, registros existentes intactos', () => {
  const TIPOS = ['LIQUIDO', 'INVERSION', 'INMUEBLE', 'VEHICULO', 'OTRO'] as const

  it('al crear, sin Inversiones se retira «Inversión» y solo eso', () => {
    expect(tiposDeActivoCreables(null, [...TIPOS])).toEqual([...TIPOS])
    expect(tiposDeActivoCreables(perfil(), [...TIPOS])).toEqual([...TIPOS])
    expect(tiposDeActivoCreables(perfil({ moduloInversiones: false }), [...TIPOS])).toEqual(['LIQUIDO', 'INMUEBLE', 'VEHICULO', 'OTRO'])
  })

  it('«Marcar como reserva» solo con Reserva activa, en un líquido sin marcar', () => {
    expect(accionesDeActivo(null, { tipo: 'LIQUIDO', esReservaEmergencia: false })).toEqual({ marcarReserva: true, quitarReserva: false })
    expect(accionesDeActivo(perfil(), { tipo: 'LIQUIDO', esReservaEmergencia: false }).marcarReserva).toBe(true)
    expect(accionesDeActivo(perfil({ moduloReserva: false }), { tipo: 'LIQUIDO', esReservaEmergencia: false })).toEqual({ marcarReserva: false, quitarReserva: false })
  })

  it('un activo ya marcado conserva «Quitar de la reserva» aunque el módulo esté apagado', () => {
    expect(accionesDeActivo(perfil({ moduloReserva: false }), { tipo: 'LIQUIDO', esReservaEmergencia: true })).toEqual({ marcarReserva: false, quitarReserva: true })
    expect(accionesDeActivo(null, { tipo: 'LIQUIDO', esReservaEmergencia: true })).toEqual({ marcarReserva: false, quitarReserva: true })
  })

  it('un activo que no es líquido nunca tiene acciones de reserva', () => {
    for (const p of [null, perfil(), TODO_APAGADO]) for (const t of ['INVERSION', 'INMUEBLE', 'VEHICULO', 'OTRO'] as const) {
      expect(accionesDeActivo(p, { tipo: t, esReservaEmergencia: false })).toEqual({ marcarReserva: false, quitarReserva: false })
    }
  })
})

describe('movimientos: «Pago de deuda»', () => {
  it('sin perfil o con Deudas activo, los tres tipos de siempre, al crear y al editar', () => {
    for (const p of [null, perfil()]) {
      expect(tiposDeMovimiento(p, null)).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
      expect(tiposDeMovimiento(p, { tipo: 'GASTO' })).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
    }
  })

  it('con Deudas apagado se retira «Pago de deuda» al crear', () => {
    expect(tiposDeMovimiento(perfil({ moduloDeudas: false }), null)).toEqual(['INGRESO', 'GASTO'])
  })

  it('al editar un pago existente se conserva; al editar otro tipo, no se ofrece convertirlo en pago', () => {
    expect(tiposDeMovimiento(perfil({ moduloDeudas: false }), { tipo: 'PAGO_DEUDA' })).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
    expect(tiposDeMovimiento(perfil({ moduloDeudas: false }), { tipo: 'GASTO' })).toEqual(['INGRESO', 'GASTO'])
  })
})

describe('atajo del enfoque en Inicio', () => {
  it('sin perfil, ninguno; «Ver todo», ninguno', () => {
    expect(atajoDeEnfoque(null)).toBeNull()
    expect(atajoDeEnfoque(perfil({ enfoque: 'COMPLETO' }))).toBeNull()
  })

  it('cada enfoque lleva a lo elegido', () => {
    expect(atajoDeEnfoque(perfil({ enfoque: 'CONTROL_GASTOS' }))).toMatchObject({ ruta: '/movimientos', reactivar: null })
    expect(atajoDeEnfoque(perfil({ enfoque: 'DEUDAS' }))).toMatchObject({ ruta: '/patrimonio?pestana=deudas', reactivar: null })
    expect(atajoDeEnfoque(perfil({ enfoque: 'RESERVA' }))).toMatchObject({ ruta: '/patrimonio?pestana=activos', reactivar: null })
    expect(atajoDeEnfoque(perfil({ enfoque: 'AHORRO' }))).toMatchObject({ ruta: '/patrimonio?pestana=activos', reactivar: null })
  })

  it('si el módulo al que apunta está apagado, el atajo lleva a reactivarlo y no a una función retirada', () => {
    expect(atajoDeEnfoque(perfil({ enfoque: 'DEUDAS', moduloDeudas: false, moduloAnalisis: false }))).toMatchObject({ ruta: RUTA_FUNCIONES, reactivar: 'moduloDeudas' })
    expect(atajoDeEnfoque(perfil({ enfoque: 'RESERVA', moduloReserva: false, moduloAnalisis: false }))).toMatchObject({ ruta: RUTA_FUNCIONES, reactivar: 'moduloReserva' })
  })
})

describe('la consulta de deudas de Mis cuentas', () => {
  it('solo hace falta con la capacidad Y con el perfil que tiene Deudas apagado', () => {
    expect(necesitaExistenciaDeDeudas(TODO_APAGADO, true)).toBe(true)
    expect(necesitaExistenciaDeDeudas(perfil({ moduloDeudas: false, moduloAnalisis: false }), true)).toBe(true)
  })

  it('no hace falta sin capacidad, sin perfil o con Deudas activo', () => {
    expect(necesitaExistenciaDeDeudas(TODO_APAGADO, false)).toBe(false)
    expect(necesitaExistenciaDeDeudas(null, true)).toBe(false)
    expect(necesitaExistenciaDeDeudas(null, false)).toBe(false)
    expect(necesitaExistenciaDeDeudas(perfil(), true)).toBe(false)
    expect(necesitaExistenciaDeDeudas(perfil({ moduloReserva: false, moduloAnalisis: false }), true)).toBe(false)
    expect(necesitaExistenciaDeDeudas(perfil({ moduloInversiones: false }), true)).toBe(false)
  })

  it('las pestañas no cambian por no consultar: con Deudas activo son siempre las tres', () => {
    expect(pestanasVisibles(perfil(), false)).toEqual(['deudas', 'activos', 'pasivos'])
  })
})

describe('reactivar una función: el plan se calcula con las reglas reales del perfil', () => {
  it('enLista escribe uno, dos o tres nombres en prosa', () => {
    expect(enLista([])).toBe('')
    expect(enLista(['A'])).toBe('A')
    expect(enLista(['A', 'B'])).toBe('A y B')
    expect(enLista(['A', 'B', 'C'])).toBe('A, B y C')
  })

  it('Análisis con Deudas y Reserva apagadas arrastra a las dos: el conjunto completo, primero lo pedido', () => {
    const plan = planDeReactivacion(TODO_APAGADO, 'moduloAnalisis')
    expect(plan.activados.map((f) => f.modulo)).toEqual(['moduloAnalisis', 'moduloDeudas', 'moduloReserva'])
    expect(textoDelConjunto(plan)).toBe('Se activarán: Análisis de mi situación, Deudas y Reserva para emergencias.')
    expect(textoDeLoActivado(plan)).toBe('Listo: se activaron Análisis de mi situación, Deudas y Reserva para emergencias.')
  })

  it('el plan usa exactamente el borrador y el aviso de cambiarModulo (no una copia a mano)', () => {
    for (const m of ['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'] as const) {
      const real = cambiarModulo(aBorrador(TODO_APAGADO), m, true)
      const plan = planDeReactivacion(TODO_APAGADO, m)
      expect(plan.borrador).toEqual(real.borrador)
      expect(plan.aviso).toBe(real.aviso)
      // lo anunciado es EXACTAMENTE lo que cambia: cada módulo que pasa de apagado a activo está en la lista, y nada más
      const cambian = (['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'] as const).filter((k) => !TODO_APAGADO[k] && real.borrador[k])
      expect([...plan.activados.map((f) => f.modulo)].sort()).toEqual([...cambian].sort())
    }
  })

  it('con solo Reserva faltando, Análisis arrastra solo a Reserva; con solo Deudas, solo a Deudas', () => {
    const sinReserva = perfil({ moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })
    expect(textoDelConjunto(planDeReactivacion(sinReserva, 'moduloAnalisis'))).toBe('Se activarán: Análisis de mi situación y Reserva para emergencias.')
    const sinDeudas = perfil({ moduloDeudas: false, moduloInversiones: false, moduloAnalisis: false })
    expect(textoDelConjunto(planDeReactivacion(sinDeudas, 'moduloAnalisis'))).toBe('Se activarán: Análisis de mi situación y Deudas.')
  })

  it('Deudas, Reserva e Inversiones no arrastran nada: una sola función, en singular', () => {
    for (const [m, nombre] of [['moduloDeudas', 'Deudas'], ['moduloReserva', 'Reserva para emergencias'], ['moduloInversiones', 'Inversiones']] as const) {
      const plan = planDeReactivacion(TODO_APAGADO, m)
      expect(plan.activados).toHaveLength(1)
      expect(plan.aviso).toBeNull()
      expect(textoDelConjunto(plan)).toBe(`Se activará: ${nombre}.`)
      expect(textoDeLoActivado(plan)).toBe(`Listo: se activó ${nombre}.`)
    }
  })

  it('el plan no modifica el perfil que recibe', () => {
    const antes = JSON.stringify(TODO_APAGADO)
    planDeReactivacion(TODO_APAGADO, 'moduloAnalisis')
    expect(JSON.stringify(TODO_APAGADO)).toBe(antes)
  })
})
