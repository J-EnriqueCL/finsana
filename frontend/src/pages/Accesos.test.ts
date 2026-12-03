import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { FormularioMovimiento } from '../components/FormularioMovimiento'
import { AccionReserva, Cuentas, FormularioActivo, Patrimonio, PanelDeudas } from './Patrimonio'
import { AccesoAnalizar, AtajoEnfoque } from './Resumen'
import { Mas, MasVista } from './Mas'
import { ListaFunciones } from './FuncionesDesactivadas'
import { planDeReactivacion, tiposDeActivoCreables } from '../util/modulos'
import { cambiarModulo, aBorrador } from '../util/perfil'
import { BORRADOR_INICIAL } from '../util/perfil'
import type { Activo, Movimiento, Perfil } from '../api/tipos'

const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
/** Por omisión TODO activo (BORRADOR_INICIAL deja Inversiones apagado). */
const perfil = (c: Partial<Perfil> = {}): Perfil => ({ ...BORRADOR_INICIAL, moduloInversiones: true, creadoEn: 'x', actualizadoEn: 'x', ...c })
const TODO_APAGADO = perfil({ moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })
const botones = (h: string) => [...h.matchAll(/<button[^>]*>([^<]*)<\/button>/g)].map((m) => m[1])
const opciones = (h: string) => [...h.matchAll(/<option value="([^"]*)"/g)].map((m) => m[1])
const nada = () => undefined

const activo = (c: Partial<Activo> = {}): Activo => ({ id: 1, nombre: 'Caja', tipo: 'LIQUIDO', valor: '100.00', esReservaEmergencia: false, ...c }) as Activo
const CATEGORIAS = [{ codigo: 'SALARIO', tipo: 'INGRESO' as const }]
const formulario = (p: Perfil | null | undefined, inicial: Movimiento | null = null) =>
  html(createElement(FormularioMovimiento, { inicial, fechaNegocio: '2026-11-03', categorias: CATEGORIAS, alCancelar: nada, alGuardar: nada, perfil: p }))
const pago = { id: 9, tipo: 'PAGO_DEUDA', monto: '50.00', fecha: '2026-11-01', categoria: null, deudaId: 1, concepto: null } as unknown as Movimiento
const gasto = { ...pago, id: 10, tipo: 'GASTO', categoria: 'ALIMENTACION', deudaId: null } as unknown as Movimiento

describe('formulario de movimiento', () => {
  it('SIN capacidad (sin perfil) ofrece los tres tipos de siempre', () => {
    expect(opciones(formulario(undefined)).slice(0, 3)).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
    expect(opciones(formulario(null)).slice(0, 3)).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
  })

  it('con Deudas activo, los tres', () => {
    expect(opciones(formulario(perfil())).slice(0, 3)).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
  })

  it('con Deudas apagado se retira «Pago de deuda» al crear', () => {
    expect(opciones(formulario(perfil({ moduloDeudas: false }))).slice(0, 3)).toEqual(['INGRESO', 'GASTO', ''])
  })

  it('con Deudas apagado, al editar un pago existente se conserva «Pago de deuda»', () => {
    const h = formulario(perfil({ moduloDeudas: false }), pago)
    expect(h).toContain('Editar movimiento')
    expect(opciones(h).slice(0, 3)).toEqual(['INGRESO', 'GASTO', 'PAGO_DEUDA'])
  })

  it('con Deudas apagado, editar un gasto no ofrece convertirlo en pago', () => {
    expect(opciones(formulario(perfil({ moduloDeudas: false }), gasto)).slice(0, 3)).toEqual(['INGRESO', 'GASTO', ''])
  })
})

describe('Mis cuentas', () => {
  afterEach(() => vi.unstubAllGlobals())
  const cuentas = (p: Perfil | null, hayDeudas: boolean, conCapacidad = true) => html(createElement(Cuentas, { perfil: p, hayDeudas, conCapacidad }))
  const tabs = (h: string) => [...h.matchAll(/role="tab" aria-selected="(true|false)"[^>]*>([^<]*)</g)].map((m) => [m[2], m[1] === 'true'] as const)

  it('SIN capacidad: las tres pestañas y «Deudas» seleccionada, como siempre', () => {
    const h = cuentas(null, false, false)
    expect(tabs(h)).toEqual([['Deudas', true], ['Activos y reserva', false], ['Otros pasivos', false]])
    expect(botones(h)).toContain('Nueva deuda')
  })

  it('SIN capacidad el componente de siempre no espera nada ni consulta el perfil', () => {
    vi.stubGlobal('window', {})
    const h = html(createElement(Patrimonio))
    expect(h).not.toContain('Iniciando')
    expect(tabs(h)[0]).toEqual(['Deudas', true])
  })

  it('CON capacidad, el componente espera al perfil antes de elegir la pestaña inicial', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    const h = html(createElement(Patrimonio))
    expect(h).toContain('Cargando')
    expect(h).not.toContain('role="tab"')
  })

  it('con Deudas apagado y sin deudas: «Deudas» se pliega y la inicial es «Activos y reserva» (nunca una oculta)', () => {
    const t = tabs(cuentas(TODO_APAGADO, false))
    expect(t.map(([n]) => n)).toEqual(['Activos y reserva', 'Otros pasivos'])
    expect(t[0]).toEqual(['Activos y reserva', true])
  })

  it('con Deudas apagado pero con deudas: la pestaña sigue, es la inicial y no ofrece «Nueva deuda»', () => {
    const h = cuentas(TODO_APAGADO, true)
    expect(tabs(h)[0]).toEqual(['Deudas', true])
    expect(botones(h)).not.toContain('Nueva deuda')
    expect(h).toContain('data-sin-alta="deudas"')
    expect(h).toContain('Mostrar deudas inactivas')
    expect(h).toContain('href="/funciones-desactivadas"')
  })

  it('con Reserva o Inversiones apagados las tres pestañas siguen y «Nueva deuda» también', () => {
    for (const p of [perfil({ moduloReserva: false, moduloAnalisis: false }), perfil({ moduloInversiones: false })]) {
      expect(tabs(cuentas(p, false)).map(([n]) => n)).toEqual(['Deudas', 'Activos y reserva', 'Otros pasivos'])
      expect(botones(cuentas(p, false))).toContain('Nueva deuda')
    }
  })

  it('el panel de deudas sin perfil ofrece «Nueva deuda»; apagado, no, pero conserva el resto', () => {
    expect(botones(html(createElement(PanelDeudas, { perfil: null })))).toContain('Nueva deuda')
    const h = html(createElement(PanelDeudas, { perfil: perfil({ moduloDeudas: false }) }))
    expect(botones(h)).not.toContain('Nueva deuda')
    expect(h).toContain('Mostrar deudas inactivas')
  })
})

describe('activos', () => {
  const accion = (p: Perfil | null, a: Activo) => html(createElement(AccionReserva, { activo: a, perfil: p, alAlternar: nada }))

  it('SIN perfil: «Marcar como reserva» en un líquido y «Quitar de la reserva» en uno marcado, como siempre', () => {
    expect(accion(null, activo())).toContain('Marcar como reserva')
    expect(accion(null, activo({ esReservaEmergencia: true }))).toContain('Quitar de la reserva')
    expect(accion(null, activo({ tipo: 'INMUEBLE' }))).toBe('')
  })

  it('con Reserva apagada se retira solo «Marcar»; «Quitar de la reserva» permanece en el ya marcado', () => {
    const p = perfil({ moduloReserva: false, moduloAnalisis: false })
    expect(accion(p, activo())).toBe('')
    expect(accion(p, activo({ esReservaEmergencia: true }))).toContain('Quitar de la reserva')
  })

  const TIPOS = ['LIQUIDO', 'INVERSION', 'INMUEBLE', 'VEHICULO', 'OTRO'] as const
  const form = (a: Activo | null, tipos: (typeof TIPOS)[number][]) => html(createElement(FormularioActivo, { activo: a, tipos, alCerrar: nada }))

  it('al crear con Inversiones apagado se retira «Inversión»; con Inversiones activo o sin perfil, está', () => {
    expect(opciones(form(null, tiposDeActivoCreables(perfil({ moduloInversiones: false }), [...TIPOS])))).toEqual(['LIQUIDO', 'INMUEBLE', 'VEHICULO', 'OTRO'])
    expect(opciones(form(null, tiposDeActivoCreables(perfil(), [...TIPOS])))).toContain('INVERSION')
    expect(opciones(form(null, tiposDeActivoCreables(null, [...TIPOS])))).toContain('INVERSION')
  })

  it('un activo de inversión existente conserva su tipo y su edición con Inversiones apagado', () => {
    const h = form(activo({ tipo: 'INVERSION', nombre: 'Fondo' }), [...TIPOS])
    expect(h).toContain('Editar activo')
    expect(h).toMatch(/<option value="INVERSION" selected/)
    expect(h).toContain('value="Fondo"')
  })
})

describe('Inicio: «Analizar» y atajo del enfoque', () => {
  const analizar = (p: Perfil | null) => html(createElement(AccesoAnalizar, { mes: '2026-10', perfil: p }))

  it('SIN perfil (sin capacidad) el botón «Analizar» es el de siempre', () => {
    const h = analizar(null)
    expect(h).toContain('href="/analizar?mes=2026-10"')
    expect(h).toContain('Analizar octubre de 2026')
    expect(h).not.toContain('No disponible')
  })

  it('con el análisis disponible, el botón de siempre', () => {
    expect(analizar(perfil())).toContain('href="/analizar?mes=2026-10"')
  })

  it.each([
    ['Análisis apagado', perfil({ moduloAnalisis: false })],
    ['Deudas apagado', perfil({ moduloDeudas: false, moduloAnalisis: false })],
    ['Reserva apagada', perfil({ moduloReserva: false, moduloAnalisis: false })],
  ])('con %s no hay botón «Analizar»: se explica, se ofrece activar y siguen a un toque los análisis guardados', (_n, p) => {
    const h = analizar(p)
    expect(h).not.toContain('href="/analizar?mes=2026-10"')
    expect(h).toContain('No disponible')
    expect(h).toContain('href="/mi-perfil?activar=analisis"')
    expect(h).toContain('href="/analisis"')
  })

  const atajo = (p: Perfil | null) => html(createElement(AtajoEnfoque, { perfil: p }))

  it('sin perfil o con «Ver todo» no hay atajo', () => {
    expect(atajo(null)).toBe('')
    expect(atajo(perfil({ enfoque: 'COMPLETO' }))).toBe('')
  })

  it('cada enfoque pinta su tarjeta con su destino', () => {
    expect(atajo(perfil({ enfoque: 'CONTROL_GASTOS' }))).toContain('href="/movimientos"')
    expect(atajo(perfil({ enfoque: 'DEUDAS' }))).toContain('href="/patrimonio?pestana=deudas"')
    expect(atajo(perfil({ enfoque: 'RESERVA' }))).toContain('href="/patrimonio?pestana=activos"')
    expect(atajo(perfil({ enfoque: 'AHORRO' }))).toContain('href="/patrimonio?pestana=activos"')
    expect(atajo(perfil({ enfoque: 'DEUDAS' }))).toContain('data-atajo="DEUDAS"')
  })

  it('un enfoque cuyo módulo está apagado lleva a reactivarlo', () => {
    const h = atajo(perfil({ enfoque: 'DEUDAS', moduloDeudas: false, moduloAnalisis: false }))
    expect(h).toContain('href="/funciones-desactivadas"')
    expect(h).toContain('Deudas está desactivado')
  })
})

describe('Más', () => {
  afterEach(() => vi.unstubAllGlobals())
  const mas = (p: Perfil | null, conCapacidad: boolean) => html(createElement(MasVista, { perfil: p, conCapacidad }))

  it('SIN capacidad y sin perfil es el «Más» de siempre', () => {
    const h = mas(null, false)
    expect(h).not.toContain('Personalizar mi app')
    expect(h).not.toContain('Funciones desactivadas')
    expect(h).toContain('href="/analisis"')
  })

  it('SIN capacidad, aunque el perfil apague módulos, no aparece nada nuevo (solo el «No disponible» que ya existía)', () => {
    const h = mas(TODO_APAGADO, false)
    expect(h).not.toContain('Funciones desactivadas')
    expect(h).not.toContain('Personalizar mi app')
    expect(h).toContain('No disponible')
    expect(h).not.toContain('data-acceso="analisis-guardados"')
  })

  it('CON capacidad y todo activo: «Personalizar mi app» y ninguna función desactivada', () => {
    const h = mas(perfil(), true)
    expect(h).toContain('Personalizar mi app')
    expect(h).not.toContain('Funciones desactivadas')
  })

  it.each([
    ['Deudas', perfil({ moduloDeudas: false, moduloAnalisis: false }), 2],
    ['Reserva', perfil({ moduloReserva: false, moduloAnalisis: false }), 2],
    ['Inversiones', perfil({ moduloInversiones: false }), 1],
    ['Análisis', perfil({ moduloAnalisis: false }), 1],
    ['todo', TODO_APAGADO, 4],
  ])('CON capacidad y %s apagado: «Funciones desactivadas (n)»', (_n, p, n) => {
    expect(mas(p, true)).toContain(`Funciones desactivadas (${n})`)
  })

  it('CON capacidad y el análisis «No disponible», se ofrecen los análisis guardados', () => {
    expect(mas(perfil({ moduloAnalisis: false }), true)).toContain('data-acceso="analisis-guardados"')
    expect(mas(perfil(), true)).not.toContain('data-acceso="analisis-guardados"')
  })

  it('el componente de siempre: sin capacidad no ofrece «Personalizar mi app»; con ella sí', () => {
    vi.stubGlobal('window', {})
    expect(html(createElement(Mas))).not.toContain('Personalizar mi app')
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    expect(html(createElement(Mas))).toContain('Personalizar mi app')
  })
})

describe('funciones desactivadas', () => {
  const lista = (p: Perfil | null, extra: Partial<Parameters<typeof ListaFunciones>[0]> = {}) =>
    html(createElement(ListaFunciones, { perfil: p, pendiente: null, plan: null, enCurso: false, error: null, hecho: null, alElegir: nada, alConfirmar: nada, alCancelar: nada, ...extra }))

  it('lista lo apagado, con «Reactivar» en cada una y la aclaración de que no se borra nada', () => {
    const h = lista(TODO_APAGADO)
    expect(botones(h).filter((t) => t === 'Reactivar')).toHaveLength(4)
    expect(h).toContain('no se borra')
    for (const m of ['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis']) expect(h).toContain(`data-modulo="${m}"`)
  })

  it('sin funciones desactivadas, o sin perfil, lo dice', () => {
    expect(lista(perfil())).toContain('No hay funciones desactivadas')
    expect(lista(null)).toContain('No hay funciones desactivadas')
  })

  /** La confirmación con el plan REAL que calcula el código (no un texto escrito a mano). */
  const confirmacion = (p: Perfil, m: Parameters<typeof planDeReactivacion>[1]) => lista(p, { pendiente: m, plan: planDeReactivacion(p, m) })

  it('reactivar Análisis con Deudas y Reserva apagadas: la confirmación nombra el conjunto completo, con «Confirmar» y «Cancelar»', () => {
    const h = confirmacion(TODO_APAGADO, 'moduloAnalisis')
    expect(h).toContain('data-confirmar="moduloAnalisis"')
    expect(h).toContain('Se activarán: Análisis de mi situación, Deudas y Reserva para emergencias.')
    // el aviso que explica por qué sale tal cual lo calcula cambiarModulo
    const aviso = cambiarModulo(aBorrador(TODO_APAGADO), 'moduloAnalisis', true).aviso
    expect(aviso).toContain('también se activarán')
    expect(h).toContain(aviso as string)
    expect(botones(h)).toEqual(expect.arrayContaining(['Confirmar', 'Cancelar']))
    expect(botones(h).filter((t) => t === 'Reactivar')).toHaveLength(3)
    expect(h).toContain('Cambia la configuración de tu perfil, no tus datos')
  })

  it('con solo Reserva faltando, el conjunto es Análisis y Reserva (sin Deudas, que ya está activa)', () => {
    const p = perfil({ moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })
    const h = confirmacion(p, 'moduloAnalisis')
    expect(h).toContain('Se activarán: Análisis de mi situación y Reserva para emergencias.')
    expect(h).not.toContain('Deudas y Reserva para emergencias.')
    expect(h).not.toMatch(/Se activarán:[^<]*Deudas/)
  })

  it('reactivar una función que no arrastra otras nombra solo esa, en singular', () => {
    expect(confirmacion(TODO_APAGADO, 'moduloDeudas')).toContain('Se activará: Deudas.')
    expect(confirmacion(TODO_APAGADO, 'moduloInversiones')).toContain('Se activará: Inversiones.')
  })

  it('mientras se guarda, todo se bloquea', () => {
    const h = lista(TODO_APAGADO, { pendiente: 'moduloDeudas', plan: planDeReactivacion(TODO_APAGADO, 'moduloDeudas'), enCurso: true })
    expect(h).toMatch(/<button[^>]*disabled[^>]*>Guardando…<\/button>/)
  })
})
