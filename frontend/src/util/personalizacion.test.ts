import { describe, expect, it } from 'vitest'
import type { BorradorPerfil, EnfoqueFinanciero, NivelExplicacion, Perfil, VistaPreferida } from '../api/tipos'
import { BORRADOR_INICIAL } from './perfil'
import {
  NEUTRO,
  ORDEN_CAMPOS,
  aplicarSugerencia,
  cancelar,
  confirmar,
  conflictos,
  crearBorrador,
  elegirCampo,
  mostrarCampo,
  prepararRevision,
  resolverConflicto,
  responderConocimiento,
  responderSituaciones,
  revisar,
  sugerenciasPendientes,
  sugerir,
  type Borrador,
  type CampoPerfil,
  type Conocimiento,
  type Situacion,
} from './personalizacion'

const perfilVigente = (c: Partial<Perfil> = {}): Perfil => ({
  ...BORRADOR_INICIAL,
  creadoEn: '2026-11-03T19:00:00Z',
  actualizadoEn: '2026-11-03T19:00:00Z',
  ...c,
})

/** Muestra los campos indicados, en orden, como lo haría el recorrido de preguntas. */
const mostrar = (b: Borrador, ...campos: CampoPerfil[]): Borrador => campos.reduce((acc, c) => mostrarCampo(acc, c), b)
const verTodo = (b: Borrador): Borrador => mostrar(b, ...ORDEN_CAMPOS)
const codigos = (b: Borrador) => conflictos(b).map((c) => c.codigo)
const config = (b: Borrador) => revisar(b).configuracion
const copia = <T,>(x: T): T => JSON.parse(JSON.stringify(x)) as T

describe('primer uso: valores neutros', () => {
  it('empieza sin respuestas, sin vigente y con todos los campos sin decidir', () => {
    const b = crearBorrador()
    expect(b.modo).toBe('PRIMER_USO')
    expect(b.vigente).toBeNull()
    expect(b.conocimiento).toBeNull()
    expect(b.situaciones).toBeNull()
    for (const c of ORDEN_CAMPOS) expect(b.campos[c]).toEqual({ valor: null, origen: null, motivo: null, visto: false })
  })

  it('sin ninguna respuesta se propone la configuración neutra y solo Gastos queda activo', () => {
    const r = revisar(crearBorrador())
    expect(r.configuracion).toEqual(NEUTRO)
    expect(r.configuracion).toMatchObject({ moduloGastos: true, moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false })
    expect(r.lineas.map((l) => l.origen)).toEqual(ORDEN_CAMPOS.map(() => 'NEUTRO'))
    expect(r.conflictos).toEqual([])
    expect(r.sugerenciasPendientes).toEqual([])
    expect(r.puedeConfirmar).toBe(true)
  })

  it('en el primer uso nunca es «sin cambios»: aunque sea la neutra, hay que escribir un perfil', () => {
    const r = revisar(crearBorrador())
    expect(r.sinCambios).toBe(false)
    expect(confirmar(prepararRevision(crearBorrador()))).toEqual({ tipo: 'ESCRIBIR', perfil: NEUTRO })
  })

  it('el orden de los campos decididos por las preguntas es el del cuestionario', () => {
    expect(ORDEN_CAMPOS).toEqual(['enfoque', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis', 'vista', 'explicacion'])
  })
})

describe('sugerencias: una prueba por regla', () => {
  const con = (c: Conocimiento | null) => responderConocimiento(crearBorrador(), c)
  const sit = (...s: Situacion[]) => responderSituaciones(crearBorrador(), s)

  it('vista: principiante sugiere SENCILLA', () => {
    expect(sugerir(con('PRINCIPIANTE'), 'vista')).toMatchObject({ campo: 'vista', valor: 'SENCILLA' })
  })
  it('vista: avanzado sugiere DETALLADA', () => {
    expect(sugerir(con('AVANZADO'), 'vista')).toMatchObject({ valor: 'DETALLADA' })
  })
  it('vista: intermedio no sugiere nada', () => {
    expect(sugerir(con('INTERMEDIO'), 'vista')).toBeNull()
  })
  it('vista: «Prefiero no decir» no sugiere nada', () => {
    expect(sugerir(con('PREFIERO_NO_DECIR'), 'vista')).toBeNull()
  })
  it('vista: sin responder no sugiere nada', () => {
    expect(sugerir(con(null), 'vista')).toBeNull()
  })
  it('estilo: principiante sugiere «Destacar una acción» (UNA_ACCION)', () => {
    expect(sugerir(con('PRINCIPIANTE'), 'explicacion')).toMatchObject({ valor: 'UNA_ACCION' })
  })
  it('estilo: ningún otro nivel de conocimiento sugiere nada', () => {
    for (const c of ['INTERMEDIO', 'AVANZADO', 'PREFIERO_NO_DECIR'] as const) expect(sugerir(con(c), 'explicacion')).toBeNull()
  })
  it('Deudas: «Tengo deudas» sugiere activar el módulo', () => {
    expect(sugerir(sit('DEUDAS'), 'moduloDeudas')).toMatchObject({ valor: true })
  })
  it('Deudas: el enfoque elegido «Salir de deudas» también lo sugiere', () => {
    expect(sugerir(elegirCampo(crearBorrador(), 'enfoque', 'DEUDAS'), 'moduloDeudas')).toMatchObject({ valor: true })
  })
  it('Reserva: «Tengo dinero apartado» sugiere activar el módulo', () => {
    expect(sugerir(sit('RESERVA'), 'moduloReserva')).toMatchObject({ valor: true })
  })
  it('Reserva: el enfoque elegido «Formar mi reserva» también lo sugiere', () => {
    expect(sugerir(elegirCampo(crearBorrador(), 'enfoque', 'RESERVA'), 'moduloReserva')).toMatchObject({ valor: true })
  })
  it('Inversiones: «Tengo inversiones» sugiere activar el módulo', () => {
    expect(sugerir(sit('INVERSIONES'), 'moduloInversiones')).toMatchObject({ valor: true })
  })
  it('«Ninguna» y «No sé» no sugieren ningún módulo (y no se interpreta «Ninguna» como desactivar)', () => {
    for (const s of [sit('NINGUNA'), sit('NO_SE')]) {
      for (const m of ['moduloDeudas', 'moduloReserva', 'moduloInversiones'] as const) expect(sugerir(s, m)).toBeNull()
    }
  })
  it('el enfoque y el análisis nunca se sugieren, con cualquier combinación de respuestas', () => {
    const todo = responderSituaciones(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), ['DEUDAS', 'RESERVA', 'INVERSIONES'])
    expect(sugerir(todo, 'enfoque')).toBeNull()
    expect(sugerir(todo, 'moduloAnalisis')).toBeNull()
  })
  it('cada sugerencia explica de dónde viene', () => {
    expect(sugerir(con('PRINCIPIANTE'), 'vista')?.motivo).toMatch(/conocimiento/)
    expect(sugerir(sit('DEUDAS'), 'moduloDeudas')?.motivo).toMatch(/deudas/)
  })
})

describe('origen de los campos y preselección', () => {
  it('al mostrar un campo con sugerencia queda preseleccionado con origen SUGERIDO y su motivo', () => {
    const b = mostrar(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'vista')
    expect(b.campos.vista).toMatchObject({ valor: 'SENCILLA', origen: 'SUGERIDO', visto: true })
    expect(b.campos.vista.motivo).toMatch(/^Sugerido por .*conocimiento.*Puedes cambiarlo\.$/)
  })

  it('al mostrar un campo sin sugerencia queda neutro (sin valor ni origen) pero ya visto', () => {
    const b = mostrar(crearBorrador(), 'vista')
    expect(b.campos.vista).toEqual({ valor: null, origen: null, motivo: null, visto: true })
    const linea = revisar(b).lineas.find((l) => l.campo === 'vista')
    expect(linea).toMatchObject({ valor: 'SENCILLA', origen: 'NEUTRO' })
    expect(linea?.motivo).toBe('Valor neutro: no indicaste tu nivel.')
  })

  it('elegir un valor lo marca ELEGIDO, lo da por visto y se refleja en la revisión', () => {
    const b = elegirCampo(crearBorrador(), 'vista', 'DETALLADA')
    expect(b.campos.vista).toMatchObject({ valor: 'DETALLADA', origen: 'ELEGIDO', visto: true })
    expect(revisar(b).lineas.find((l) => l.campo === 'vista')).toMatchObject({ valor: 'DETALLADA', origen: 'ELEGIDO', motivo: 'Elegido por ti.' })
  })

  it('una repetición parte del perfil vigente con origen ACTUAL en todos los campos, ya vistos', () => {
    const b = crearBorrador(perfilVigente({ vista: 'DETALLADA', enfoque: 'AHORRO' }))
    expect(b.modo).toBe('REPETICION')
    for (const c of ORDEN_CAMPOS) expect(b.campos[c]).toMatchObject({ origen: 'ACTUAL', visto: true })
    expect(revisar(b).lineas.every((l) => l.origen === 'ACTUAL' && l.motivo === 'Configuración actual.')).toBe(true)
  })

  it('«No sé» y «Prefiero no decir»: no activan ni desactivan nada y la propuesta es la neutra', () => {
    const b = verTodo(responderSituaciones(responderConocimiento(crearBorrador(), 'PREFIERO_NO_DECIR'), ['NO_SE']))
    const r = revisar(b)
    expect(r.configuracion).toEqual(NEUTRO)
    expect(r.sugerenciasPendientes).toEqual([])
    expect(r.conflictos).toEqual([])
    expect(r.lineas.every((l) => l.origen === 'NEUTRO')).toBe(true)
  })

  it('las respuestas sobre uno mismo no forman parte de la configuración que se escribe', () => {
    const r = confirmar(verTodo(responderSituaciones(responderConocimiento(crearBorrador(), 'AVANZADO'), ['INVERSIONES'])))
    expect(r.tipo).toBe('ESCRIBIR')
    if (r.tipo === 'ESCRIBIR') expect(Object.keys(r.perfil).sort()).toEqual(Object.keys(BORRADOR_INICIAL).sort())
  })
})

describe('congelación: una sugerencia nueva no sobrescribe en silencio', () => {
  it('un campo ya mostrado y sugerido no cambia al cambiar la respuesta anterior; la sugerencia nueva queda pendiente', () => {
    let b = mostrar(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'vista')
    b = responderConocimiento(b, 'AVANZADO')
    expect(b.campos.vista).toMatchObject({ valor: 'SENCILLA', origen: 'SUGERIDO' })
    expect(config(b).vista).toBe('SENCILLA')
    expect(sugerenciasPendientes(b)).toEqual([expect.objectContaining({ campo: 'vista', valorSugerido: 'DETALLADA', valorActual: 'SENCILLA' })])
  })

  it('aplicar la sugerencia es explícito: solo entonces cambia el campo', () => {
    let b = mostrar(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'vista')
    b = responderConocimiento(b, 'AVANZADO')
    expect(config(b).vista).toBe('SENCILLA')
    b = aplicarSugerencia(b, 'vista')
    expect(b.campos.vista).toMatchObject({ valor: 'DETALLADA', origen: 'SUGERIDO', visto: true })
    expect(config(b).vista).toBe('DETALLADA')
    expect(sugerenciasPendientes(b)).toEqual([])
  })

  it('una elección manual nunca se sobrescribe: la sugerencia nueva solo se ofrece', () => {
    let b = elegirCampo(crearBorrador(), 'vista', 'DETALLADA')
    b = responderConocimiento(b, 'PRINCIPIANTE')
    expect(b.campos.vista).toMatchObject({ valor: 'DETALLADA', origen: 'ELEGIDO' })
    expect(sugerenciasPendientes(b)).toEqual([expect.objectContaining({ campo: 'vista', valorSugerido: 'SENCILLA', valorActual: 'DETALLADA' })])
    expect(confirmar(prepararRevision(b))).toMatchObject({ tipo: 'ESCRIBIR', perfil: { vista: 'DETALLADA' } })
  })

  it('un campo aún no mostrado sí toma la sugerencia vigente al mostrarse (nadie lo había visto)', () => {
    let b = responderConocimiento(crearBorrador(), 'PRINCIPIANTE')
    b = responderConocimiento(b, 'AVANZADO')
    expect(sugerenciasPendientes(b)).toEqual([])
    b = mostrar(b, 'vista')
    expect(b.campos.vista).toMatchObject({ valor: 'DETALLADA', origen: 'SUGERIDO' })
  })

  it('un campo mostrado en neutro tampoco cambia después: la sugerencia posterior queda pendiente', () => {
    let b = mostrar(crearBorrador(), 'vista')
    b = responderConocimiento(b, 'AVANZADO')
    expect(b.campos.vista.valor).toBeNull()
    expect(config(b).vista).toBe('SENCILLA')
    expect(sugerenciasPendientes(b)).toEqual([expect.objectContaining({ campo: 'vista', valorSugerido: 'DETALLADA', valorActual: 'SENCILLA' })])
  })

  it('un módulo ya sugerido y mostrado se conserva aunque la respuesta que lo sugirió cambie', () => {
    let b = mostrar(responderSituaciones(crearBorrador(), ['DEUDAS']), 'moduloDeudas')
    expect(b.campos.moduloDeudas).toMatchObject({ valor: true, origen: 'SUGERIDO' })
    b = responderSituaciones(b, ['NINGUNA'])
    expect(b.campos.moduloDeudas).toMatchObject({ valor: true, origen: 'SUGERIDO' })
    expect(config(b).moduloDeudas).toBe(true)
  })

  it('aplicar una sugerencia que no está pendiente es un error de uso', () => {
    expect(() => aplicarSugerencia(crearBorrador(), 'vista')).toThrow(/sugerencia pendiente/)
    expect(() => aplicarSugerencia(mostrar(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'vista'), 'vista')).toThrow()
  })

  it('cambiar de nuevo la respuesta a una que ya coincide con el valor vigente retira la nota', () => {
    let b = mostrar(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'vista')
    b = responderConocimiento(b, 'AVANZADO')
    expect(sugerenciasPendientes(b)).toHaveLength(1)
    b = responderConocimiento(b, 'PRINCIPIANTE')
    expect(sugerenciasPendientes(b)).toEqual([])
  })
})

describe('conflictos C1 a C6: se detectan y se resuelven de forma explícita', () => {
  const analisisSinDeudas = () => elegirCampo(elegirCampo(elegirCampo(crearBorrador(), 'moduloAnalisis', true), 'moduloReserva', true), 'moduloDeudas', false)
  const analisisSinReserva = () => elegirCampo(elegirCampo(elegirCampo(crearBorrador(), 'moduloAnalisis', true), 'moduloDeudas', true), 'moduloReserva', false)

  it('C1: pide Análisis sin activar Deudas; el motor no lo exige y no se crean deudas', () => {
    const b = analisisSinDeudas()
    expect(codigos(b)).toEqual(['C1'])
    const c = conflictos(b)[0]
    expect(c.opciones).toEqual(['ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS', 'QUITAR_ANALISIS'])
    expect(c.mensaje).toMatch(/no una exigencia del motor/)
    expect(c.mensaje).toMatch(/no se crea ninguna/)
  })
  it('C1 no se resuelve en silencio: mientras esté pendiente nada cambia y no se puede confirmar', () => {
    const b = analisisSinDeudas()
    expect(config(b)).toMatchObject({ moduloAnalisis: true, moduloDeudas: false })
    expect(revisar(b).puedeConfirmar).toBe(false)
    expect(confirmar(prepararRevision(b))).toMatchObject({ tipo: 'BLOQUEADO', conflictos: [expect.objectContaining({ codigo: 'C1' })] })
  })
  it('C1, opción «activar Deudas y mantener Análisis»', () => {
    const b = resolverConflicto(analisisSinDeudas(), 'C1', { opcion: 'ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS' })
    expect(config(b)).toMatchObject({ moduloDeudas: true, moduloAnalisis: true })
    expect(b.campos.moduloDeudas.origen).toBe('ELEGIDO')
    expect(codigos(b)).toEqual([])
  })
  it('C1, opción «quitar Análisis»', () => {
    const b = resolverConflicto(analisisSinDeudas(), 'C1', { opcion: 'QUITAR_ANALISIS' })
    expect(config(b)).toMatchObject({ moduloDeudas: false, moduloAnalisis: false })
    expect(codigos(b)).toEqual([])
  })

  it('C2: pide Análisis sin activar Reserva; se explica que el análisis tomará 0 de reserva', () => {
    const b = analisisSinReserva()
    expect(codigos(b)).toEqual(['C2'])
    expect(conflictos(b)[0].mensaje).toMatch(/0 de reserva/)
    expect(conflictos(b)[0].opciones).toEqual(['ACTIVAR_RESERVA_Y_MANTENER_ANALISIS', 'QUITAR_ANALISIS'])
  })
  it('C2, opción «activar Reserva y mantener Análisis»', () => {
    const b = resolverConflicto(analisisSinReserva(), 'C2', { opcion: 'ACTIVAR_RESERVA_Y_MANTENER_ANALISIS' })
    expect(config(b)).toMatchObject({ moduloReserva: true, moduloAnalisis: true })
    expect(codigos(b)).toEqual([])
  })
  it('C2, opción «quitar Análisis»', () => {
    const b = resolverConflicto(analisisSinReserva(), 'C2', { opcion: 'QUITAR_ANALISIS' })
    expect(config(b)).toMatchObject({ moduloReserva: false, moduloAnalisis: false })
    expect(codigos(b)).toEqual([])
  })
  it('Análisis sin Deudas ni Reserva produce C1 y C2 a la vez, y quitar el análisis resuelve ambos', () => {
    const b = elegirCampo(crearBorrador(), 'moduloAnalisis', true)
    expect(codigos(b)).toEqual(['C1', 'C2'])
    expect(codigos(resolverConflicto(b, 'C1', { opcion: 'QUITAR_ANALISIS' }))).toEqual([])
  })

  const salirDeDeudasSinModulo = () => elegirCampo(elegirCampo(crearBorrador(), 'enfoque', 'DEUDAS'), 'moduloDeudas', false)
  it('C3: enfoque «Salir de deudas» con Deudas desactivadas', () => {
    const b = salirDeDeudasSinModulo()
    expect(codigos(b)).toEqual(['C3'])
    expect(conflictos(b)[0].opciones).toEqual(['ACTIVAR_DEUDAS', 'CAMBIAR_ENFOQUE'])
    expect(config(b)).toMatchObject({ enfoque: 'DEUDAS', moduloDeudas: false })
  })
  it('C3, opción «activar Deudas»', () => {
    const b = resolverConflicto(salirDeDeudasSinModulo(), 'C3', { opcion: 'ACTIVAR_DEUDAS' })
    expect(config(b)).toMatchObject({ enfoque: 'DEUDAS', moduloDeudas: true })
    expect(codigos(b)).toEqual([])
  })
  it('C3, opción «cambiar el enfoque» (y no vale elegir otra vez el mismo)', () => {
    const b = resolverConflicto(salirDeDeudasSinModulo(), 'C3', { opcion: 'CAMBIAR_ENFOQUE', enfoque: 'AHORRO' })
    expect(config(b)).toMatchObject({ enfoque: 'AHORRO', moduloDeudas: false })
    expect(codigos(b)).toEqual([])
    expect(() => resolverConflicto(salirDeDeudasSinModulo(), 'C3', { opcion: 'CAMBIAR_ENFOQUE', enfoque: 'DEUDAS' })).toThrow()
  })

  const formarReservaSinModulo = () => elegirCampo(elegirCampo(crearBorrador(), 'enfoque', 'RESERVA'), 'moduloReserva', false)
  it('C4: enfoque «Formar mi reserva» con Reserva desactivada', () => {
    const b = formarReservaSinModulo()
    expect(codigos(b)).toEqual(['C4'])
    expect(conflictos(b)[0].opciones).toEqual(['ACTIVAR_RESERVA', 'CAMBIAR_ENFOQUE'])
  })
  it('C4, opción «activar Reserva»', () => {
    const b = resolverConflicto(formarReservaSinModulo(), 'C4', { opcion: 'ACTIVAR_RESERVA' })
    expect(config(b)).toMatchObject({ enfoque: 'RESERVA', moduloReserva: true })
    expect(codigos(b)).toEqual([])
  })
  it('C4, opción «cambiar el enfoque» (y no vale elegir otra vez el mismo)', () => {
    const b = resolverConflicto(formarReservaSinModulo(), 'C4', { opcion: 'CAMBIAR_ENFOQUE', enfoque: 'COMPLETO' })
    expect(config(b)).toMatchObject({ enfoque: 'COMPLETO', moduloReserva: false })
    expect(codigos(b)).toEqual([])
    expect(() => resolverConflicto(formarReservaSinModulo(), 'C4', { opcion: 'CAMBIAR_ENFOQUE', enfoque: 'RESERVA' })).toThrow()
  })

  const dijoDeudasSinModulo = () => elegirCampo(responderSituaciones(crearBorrador(), ['DEUDAS']), 'moduloDeudas', false)
  it('C5: «Tengo deudas» con Deudas desactivadas', () => {
    const b = dijoDeudasSinModulo()
    expect(codigos(b)).toEqual(['C5'])
    expect(conflictos(b)[0].opciones).toEqual(['ACTIVAR_DEUDAS', 'MANTENER_DESACTIVADO'])
  })
  it('C5, opción «activar Deudas»', () => {
    const b = resolverConflicto(dijoDeudasSinModulo(), 'C5', { opcion: 'ACTIVAR_DEUDAS' })
    expect(config(b).moduloDeudas).toBe(true)
    expect(codigos(b)).toEqual([])
  })
  it('C5, opción «mantenerlo desactivado»: queda confirmado y no se pide de nuevo', () => {
    const b = resolverConflicto(dijoDeudasSinModulo(), 'C5', { opcion: 'MANTENER_DESACTIVADO' })
    expect(config(b).moduloDeudas).toBe(false)
    expect(codigos(b)).toEqual([])
    expect(confirmar(prepararRevision(b)).tipo).toBe('ESCRIBIR')
  })
  it('lo confirmado de C5 se invalida si cambian los datos que lo originan (la respuesta o el módulo)', () => {
    const confirmado = resolverConflicto(dijoDeudasSinModulo(), 'C5', { opcion: 'MANTENER_DESACTIVADO' })
    expect(codigos(responderSituaciones(confirmado, ['DEUDAS', 'RESERVA']))).toEqual(['C5'])
    expect(codigos(elegirCampo(elegirCampo(confirmado, 'moduloDeudas', true), 'moduloDeudas', false))).toEqual(['C5'])
  })

  it('C6: «Ninguna» junto con otra situación; solo se corrige volviendo a responder la pregunta', () => {
    const b = verTodo(responderSituaciones(crearBorrador(), ['NINGUNA', 'DEUDAS']))
    expect(codigos(b)).toEqual(['C6'])
    expect(conflictos(b)[0].opciones).toEqual(['CORREGIR_PREGUNTA'])
    expect(() => resolverConflicto(b, 'C6', { opcion: 'ACTIVAR_DEUDAS' } as never)).toThrow()
    expect(codigos(responderSituaciones(b, ['NINGUNA']))).toEqual([])
    expect(codigos(responderSituaciones(b, ['DEUDAS']))).toEqual([])
  })
  it('«Ninguna» sola, o «No sé» con otras, no son contradicción', () => {
    expect(codigos(verTodo(responderSituaciones(crearBorrador(), ['NINGUNA'])))).toEqual([])
    expect(codigos(verTodo(responderSituaciones(crearBorrador(), ['NO_SE', 'RESERVA'])))).toEqual([])
  })

  it('resolver un conflicto que no está pendiente, o con una opción que no le corresponde, es un error', () => {
    expect(() => resolverConflicto(crearBorrador(), 'C1', { opcion: 'QUITAR_ANALISIS' })).toThrow(/no está pendiente/)
    expect(() => resolverConflicto(analisisSinDeudas(), 'C1', { opcion: 'ACTIVAR_RESERVA' })).toThrow(/no corresponde/)
  })

  it('ningún conflicto cambia valores por sí solo: detectar no modifica el borrador', () => {
    for (const b of [analisisSinDeudas(), analisisSinReserva(), salirDeDeudasSinModulo(), formarReservaSinModulo(), dijoDeudasSinModulo()]) {
      const antes = copia(b)
      conflictos(b)
      revisar(b)
      expect(copia(b)).toEqual(antes)
    }
  })

  it('en una repetición, quitar Deudas con Análisis activo produce C1 (no se desactiva el análisis solo)', () => {
    const b = elegirCampo(crearBorrador(perfilVigente()), 'moduloDeudas', false)
    expect(codigos(b)).toEqual(['C1'])
    expect(config(b)).toMatchObject({ moduloDeudas: false, moduloAnalisis: true })
    expect(confirmar(b).tipo).toBe('BLOQUEADO')
  })

  it('en una repetición, una contradicción C3 que ya existía en el perfil vigente no bloquea ni cuenta como cambio', () => {
    const vigente = perfilVigente({ enfoque: 'DEUDAS', moduloDeudas: false, moduloAnalisis: false })
    const b = crearBorrador(vigente)
    expect(codigos(b)).toEqual([])
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
    // en cuanto se toca uno de los campos implicados, deja de ser «heredada»
    expect(codigos(elegirCampo(b, 'enfoque', 'AHORRO'))).toEqual([])
    expect(codigos(elegirCampo(elegirCampo(b, 'enfoque', 'RESERVA'), 'moduloReserva', false))).toEqual(['C4'])
  })
})

describe('contradicciones heredadas: la excepción exige que los campos implicados conserven el origen ACTUAL', () => {
  const c3 = () => perfilVigente({ enfoque: 'DEUDAS', moduloDeudas: false, moduloAnalisis: false })
  const c4 = () => perfilVigente({ enfoque: 'RESERVA', moduloReserva: false, moduloAnalisis: false })

  it('C3 y C4 heredados e intactos no bloquean y no cuentan como cambio', () => {
    for (const v of [c3(), c4()]) {
      const b = verTodo(crearBorrador(v))
      expect(codigos(b)).toEqual([])
      expect(revisar(b).puedeConfirmar).toBe(true)
      expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
    }
  })

  it('activar y volver a desactivar el módulo implicado: el conflicto deja de considerarse heredado', () => {
    const d = elegirCampo(elegirCampo(crearBorrador(c3()), 'moduloDeudas', true), 'moduloDeudas', false)
    expect(config(d)).toMatchObject({ enfoque: 'DEUDAS', moduloDeudas: false })
    expect(codigos(d)).toEqual(['C3'])
    expect(confirmar(d).tipo).toBe('BLOQUEADO')
    const r = elegirCampo(elegirCampo(crearBorrador(c4()), 'moduloReserva', true), 'moduloReserva', false)
    expect(codigos(r)).toEqual(['C4'])
    expect(confirmar(r).tipo).toBe('BLOQUEADO')
  })

  it('elegir de nuevo explícitamente el enfoque original aplica la detección normal', () => {
    const d = elegirCampo(crearBorrador(c3()), 'enfoque', 'DEUDAS')
    expect(revisar(d).lineas.find((l) => l.campo === 'enfoque')?.origen).toBe('ELEGIDO')
    expect(codigos(d)).toEqual(['C3'])
    expect(codigos(elegirCampo(crearBorrador(c4()), 'enfoque', 'RESERVA'))).toEqual(['C4'])
  })

  it('elegir de nuevo explícitamente el valor original del módulo también aplica la detección normal', () => {
    expect(codigos(elegirCampo(crearBorrador(c3()), 'moduloDeudas', false))).toEqual(['C3'])
    expect(codigos(elegirCampo(crearBorrador(c4()), 'moduloReserva', false))).toEqual(['C4'])
  })
})

describe('preparar la revisión congela todo lo que se muestra', () => {
  it('con campos aún no visitados: cambiar después respuestas anteriores no cambia ningún valor revisado', () => {
    let b = mostrar(elegirCampo(crearBorrador(), 'enfoque', 'AHORRO'), 'enfoque')
    b = responderConocimiento(b, 'AVANZADO')
    const preparado = prepararRevision(b)
    const antes = revisar(preparado)
    expect(ORDEN_CAMPOS.every((c) => preparado.campos[c].visto)).toBe(true)
    // la sugerencia vigente al preparar sí se tomó, con origen SUGERIDO
    expect(antes.lineas.find((l) => l.campo === 'vista')).toMatchObject({ valor: 'DETALLADA', origen: 'SUGERIDO' })

    let despues = responderConocimiento(preparado, 'PRINCIPIANTE')
    despues = responderSituaciones(despues, ['DEUDAS', 'RESERVA', 'INVERSIONES'])
    const r = revisar(despues)
    expect(r.configuracion).toEqual(antes.configuracion)
    expect(r.lineas).toEqual(antes.lineas)
    // lo nuevo solo aparece como sugerencia pendiente
    expect(r.sugerenciasPendientes.map((p) => p.campo).sort()).toEqual(
      ['explicacion', 'moduloDeudas', 'moduloInversiones', 'moduloReserva', 'vista'].sort(),
    )
  })

  it('un campo sin sugerencia queda neutro y congelado: una respuesta posterior no lo cambia', () => {
    const preparado = prepararRevision(crearBorrador())
    expect(revisar(preparado).lineas.every((l) => l.origen === 'NEUTRO')).toBe(true)
    const despues = responderSituaciones(responderConocimiento(preparado, 'PRINCIPIANTE'), ['INVERSIONES'])
    expect(config(despues)).toEqual(NEUTRO)
    expect(sugerenciasPendientes(despues).map((p) => p.campo).sort()).toEqual(['explicacion', 'moduloInversiones'])
  })

  it('sin preparar, el borrador no cambia: revisar() no tiene efectos ocultos y prepararRevision no muta lo que recibe', () => {
    const b = responderConocimiento(crearBorrador(), 'AVANZADO')
    const foto = copia(b)
    revisar(b)
    expect(copia(b)).toEqual(foto)
    const preparado = prepararRevision(b)
    expect(copia(b)).toEqual(foto)
    expect(preparado).not.toBe(b)
    expect(ORDEN_CAMPOS.some((c) => b.campos[c].visto)).toBe(false)
    expect(Object.isFrozen(preparado)).toBe(true)
  })

  it('en una repetición no cambia nada: todo ya estaba visto', () => {
    const b = crearBorrador(perfilVigente())
    expect(prepararRevision(b)).toEqual(b)
  })
})

describe('confirmar() exige preparar la revisión: nada se escribe con campos que la persona no vio', () => {
  it('primer uso sin preparar: BLOQUEADO, sin perfil a escribir y sin cambios en el borrador', () => {
    const b = responderConocimiento(crearBorrador(), 'AVANZADO')
    const foto = copia(b)
    const r = confirmar(b)
    expect(r.tipo).toBe('BLOQUEADO')
    expect(r).not.toHaveProperty('perfil')
    expect(copia(b)).toEqual(foto)
    expect(ORDEN_CAMPOS.some((c) => b.campos[c].visto)).toBe(false)
  })

  it('el bloqueo identifica sin ambigüedad que falta preparar la revisión y qué campos no se vieron', () => {
    const r = confirmar(mostrar(crearBorrador(), 'enfoque', 'vista'))
    expect(r).toMatchObject({ tipo: 'BLOQUEADO', motivo: 'REVISION_SIN_PREPARAR', conflictos: [] })
    if (r.tipo === 'BLOQUEADO' && r.motivo === 'REVISION_SIN_PREPARAR') {
      expect(r.mensaje).toMatch(/preparar la revisión/)
      expect(r.camposSinVer).toEqual(['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis', 'explicacion'])
    }
  })

  it('con un solo campo sin ver ya bloquea, y tampoco da «sin cambios»', () => {
    const casi = mostrar(crearBorrador(), 'enfoque', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis', 'vista')
    expect(confirmar(casi)).toMatchObject({ tipo: 'BLOQUEADO', motivo: 'REVISION_SIN_PREPARAR', camposSinVer: ['explicacion'] })
    expect(confirmar(mostrarCampo(casi, 'explicacion')).tipo).toBe('ESCRIBIR')
  })

  it('el resultado bloqueado por falta de preparación está congelado', () => {
    const r = confirmar(crearBorrador())
    expect(Object.isFrozen(r)).toBe(true)
    if (r.tipo === 'BLOQUEADO' && r.motivo === 'REVISION_SIN_PREPARAR') {
      expect(Object.isFrozen(r.camposSinVer)).toBe(true)
      expect(Object.isFrozen(r.conflictos)).toBe(true)
    } else throw new Error('debía bloquear por falta de preparación')
    expect(() => {
      ;(r as { tipo: string }).tipo = 'ESCRIBIR'
    }).toThrow()
  })

  it('tras prepararRevision y sin conflictos funciona', () => {
    expect(confirmar(prepararRevision(crearBorrador()))).toEqual({ tipo: 'ESCRIBIR', perfil: NEUTRO })
  })

  it('un bloqueo por conflictos conserva su motivo propio, distinto del de falta de preparación', () => {
    const r = confirmar(prepararRevision(elegirCampo(crearBorrador(), 'moduloAnalisis', true)))
    expect(r).toMatchObject({ tipo: 'BLOQUEADO', motivo: 'CONFLICTOS' })
  })

  it('en repetición funciona sin llamar prepararRevision: todos los campos nacen vistos', () => {
    const b = crearBorrador(perfilVigente())
    expect(ORDEN_CAMPOS.every((c) => b.campos[c].visto)).toBe(true)
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
    expect(confirmar(elegirCampo(b, 'vista', 'SENCILLA'))).toMatchObject({ tipo: 'ESCRIBIR', perfil: { vista: 'SENCILLA' } })
  })

  it('revisar() sigue sin exigir nada ni tener efectos: se puede revisar sin preparar', () => {
    const b = crearBorrador()
    const foto = copia(b)
    expect(revisar(b).configuracion).toEqual(NEUTRO)
    expect(copia(b)).toEqual(foto)
  })
})

describe('resultados exteriores congelados y orden fijo', () => {
  it('las tres ramas de confirmar() devuelven objetos congelados', () => {
    const escribir = confirmar(prepararRevision(crearBorrador()))
    const sinCambios = confirmar(crearBorrador(perfilVigente()))
    const bloqueado = confirmar(elegirCampo(crearBorrador(perfilVigente()), 'moduloDeudas', false))
    expect([escribir.tipo, sinCambios.tipo, bloqueado.tipo]).toEqual(['ESCRIBIR', 'SIN_CAMBIOS', 'BLOQUEADO'])
    for (const r of [escribir, sinCambios, bloqueado]) expect(Object.isFrozen(r)).toBe(true)
    if (escribir.tipo === 'ESCRIBIR') expect(Object.isFrozen(escribir.perfil)).toBe(true)
    if (bloqueado.tipo === 'BLOQUEADO') {
      expect(Object.isFrozen(bloqueado.conflictos)).toBe(true)
      for (const c of bloqueado.conflictos) expect(Object.isFrozen(c)).toBe(true)
    }
    expect(() => {
      ;(escribir as { tipo: string }).tipo = 'otro'
    }).toThrow()
  })

  it('ORDEN_CAMPOS está congelado en ejecución', () => {
    expect(Object.isFrozen(ORDEN_CAMPOS)).toBe(true)
    expect(() => (ORDEN_CAMPOS as CampoPerfil[]).push('vista')).toThrow()
    expect(() => {
      ;(ORDEN_CAMPOS as CampoPerfil[])[0] = 'vista'
    }).toThrow()
    expect(ORDEN_CAMPOS).toHaveLength(7)
  })

  it('una sugerencia pendiente no bloquea confirmar cuando no hay conflictos', () => {
    const b = responderConocimiento(mostrar(crearBorrador(), 'vista'), 'AVANZADO')
    expect(sugerenciasPendientes(b).map((p) => p.campo)).toEqual(['vista'])
    expect(conflictos(b)).toEqual([])
    expect(revisar(b).puedeConfirmar).toBe(true)
    expect(confirmar(prepararRevision(b))).toMatchObject({ tipo: 'ESCRIBIR', perfil: { vista: 'SENCILLA' } })
  })
})

describe('repetición: parte del perfil vigente y no reconstruye lo que no se guardó', () => {
  it('las respuestas de conocimiento y situación empiezan sin responder', () => {
    const b = crearBorrador(perfilVigente())
    expect(b.conocimiento).toBeNull()
    expect(b.situaciones).toBeNull()
  })

  it('omitirlas conserva la configuración vigente: es «sin cambios» y no se escribe nada', () => {
    const vigente = perfilVigente({ vista: 'DETALLADA', enfoque: 'AHORRO', moduloInversiones: true })
    let b = crearBorrador(vigente)
    b = responderConocimiento(b, null)
    b = responderSituaciones(b, null)
    b = verTodo(b)
    const r = revisar(b)
    expect(r.configuracion).toEqual({ ...BORRADOR_INICIAL, vista: 'DETALLADA', enfoque: 'AHORRO', moduloInversiones: true })
    expect(r.sinCambios).toBe(true)
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
  })

  it('las respuestas nuevas generan notas con «Aplicar»; nunca se preseleccionan sobre el valor vigente', () => {
    const b = responderConocimiento(crearBorrador(perfilVigente({ vista: 'DETALLADA', explicacion: 'SOLO_ALERTAS' })), 'PRINCIPIANTE')
    expect(config(b)).toMatchObject({ vista: 'DETALLADA', explicacion: 'SOLO_ALERTAS' })
    expect(sugerenciasPendientes(b).map((p) => [p.campo, p.valorSugerido])).toEqual([
      ['vista', 'SENCILLA'],
      ['explicacion', 'UNA_ACCION'],
    ])
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
  })

  it('aplicar una nota cambia solo ese campo y el resto queda como el perfil vigente', () => {
    const vigente = perfilVigente({ vista: 'DETALLADA' })
    const b = aplicarSugerencia(responderConocimiento(crearBorrador(vigente), 'PRINCIPIANTE'), 'vista')
    const r = confirmar(b)
    expect(r.tipo).toBe('ESCRIBIR')
    if (r.tipo === 'ESCRIBIR') {
      const esperado: BorradorPerfil = { ...BORRADOR_INICIAL, vista: 'SENCILLA' }
      expect(r.perfil).toEqual(esperado)
    }
  })

  it('el enfoque del perfil vigente no se usa como respuesta de esta sesión: no sugiere módulos', () => {
    const b = crearBorrador(perfilVigente({ enfoque: 'DEUDAS', moduloDeudas: false, moduloAnalisis: false }))
    expect(sugerir(b, 'moduloDeudas')).toBeNull()
    expect(sugerenciasPendientes(b)).toEqual([])
  })

  it('responder «Tengo deudas» con Deudas desactivadas en el perfil vigente produce C5 y una nota; nada cambia solo', () => {
    const vigente = perfilVigente({ moduloDeudas: false, moduloAnalisis: false })
    const b = responderSituaciones(crearBorrador(vigente), ['DEUDAS'])
    expect(codigos(b)).toEqual(['C5'])
    expect(sugerenciasPendientes(b).map((p) => p.campo)).toEqual(['moduloDeudas'])
    expect(config(b).moduloDeudas).toBe(false)
    expect(confirmar(b).tipo).toBe('BLOQUEADO')
    const resuelto = resolverConflicto(b, 'C5', { opcion: 'ACTIVAR_DEUDAS' })
    expect(confirmar(resuelto)).toMatchObject({ tipo: 'ESCRIBIR', perfil: { moduloDeudas: true } })
  })

  it('acepta tanto un Perfil (con fechas) como un BorradorPerfil, y solo conserva los ocho campos', () => {
    const conFechas = crearBorrador(perfilVigente())
    const sinFechas = crearBorrador({ ...BORRADOR_INICIAL })
    expect(conFechas.vigente).toEqual(sinFechas.vigente)
    expect(Object.keys(conFechas.vigente ?? {}).sort()).toEqual(Object.keys(BORRADOR_INICIAL).sort())
  })
})

describe('configuración sin cambios', () => {
  it('elegir el mismo valor que ya tiene el perfil vigente sigue siendo «sin cambios»', () => {
    const b = elegirCampo(crearBorrador(perfilVigente()), 'vista', BORRADOR_INICIAL.vista)
    expect(revisar(b).sinCambios).toBe(true)
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
  })

  it('cambiar un campo hay algo que escribir, y el perfil completo se entrega', () => {
    const b = elegirCampo(crearBorrador(perfilVigente()), 'vista', 'SENCILLA')
    expect(revisar(b).sinCambios).toBe(false)
    expect(confirmar(b)).toEqual({ tipo: 'ESCRIBIR', perfil: { ...BORRADOR_INICIAL, vista: 'SENCILLA' } })
  })

  it('cambiar un campo y volverlo a su valor vigente vuelve a ser «sin cambios»', () => {
    let b = elegirCampo(crearBorrador(perfilVigente()), 'explicacion', 'SOLO_ALERTAS')
    expect(confirmar(b).tipo).toBe('ESCRIBIR')
    b = elegirCampo(b, 'explicacion', BORRADOR_INICIAL.explicacion)
    expect(confirmar(b)).toEqual({ tipo: 'SIN_CAMBIOS' })
  })

  it('con conflictos pendientes no se decide nada: manda el bloqueo, aunque también haya cambios', () => {
    const b = elegirCampo(crearBorrador(perfilVigente()), 'moduloReserva', false)
    expect(confirmar(b).tipo).toBe('BLOQUEADO')
  })
})

describe('cancelar descarta el borrador y no escribe', () => {
  it('en el primer uso: sin perfil vigente, sin escritura y sin borrador', () => {
    const b = verTodo(responderConocimiento(crearBorrador(), 'AVANZADO'))
    expect(cancelar(b)).toEqual({ borrador: null, escribir: false, perfilVigente: null })
  })

  it('en una repetición: devuelve el perfil vigente exactamente como estaba, sin los cambios del borrador', () => {
    const vigente = perfilVigente({ vista: 'DETALLADA' })
    const b = elegirCampo(responderConocimiento(crearBorrador(vigente), 'PRINCIPIANTE'), 'vista', 'SENCILLA')
    const r = cancelar(b)
    expect(r.borrador).toBeNull()
    expect(r.escribir).toBe(false)
    expect(r.perfilVigente).toEqual({ ...BORRADOR_INICIAL, vista: 'DETALLADA' })
    expect(r.perfilVigente).not.toBe(b.vigente) // copia: nada compartido
  })

  it('cancelar no altera el perfil que se le dio al borrador', () => {
    const vigente = Object.freeze(perfilVigente())
    const antes = copia(vigente)
    cancelar(elegirCampo(crearBorrador(vigente), 'vista', 'SENCILLA'))
    expect(copia(vigente)).toEqual(antes)
  })
})

describe('inmutabilidad: ninguna función modifica lo que recibe', () => {
  it('el perfil de entrada, congelado, sobrevive a un recorrido completo sin cambios ni errores', () => {
    const vigente = Object.freeze(perfilVigente({ enfoque: 'AHORRO', vista: 'DETALLADA' }))
    const antes = copia(vigente)
    let b = crearBorrador(vigente)
    b = responderConocimiento(b, 'PRINCIPIANTE')
    b = responderSituaciones(b, ['DEUDAS', 'RESERVA'])
    b = elegirCampo(b, 'moduloDeudas', false)
    b = resolverConflicto(b, 'C5', { opcion: 'ACTIVAR_DEUDAS' })
    b = aplicarSugerencia(b, 'vista')
    revisar(b)
    confirmar(b)
    cancelar(b)
    expect(copia(vigente)).toEqual(antes)
  })

  it('un borrador no cambia cuando se le aplica una operación: cada una devuelve uno nuevo', () => {
    const b0 = crearBorrador(perfilVigente())
    const instantanea = copia(b0)
    const b1 = elegirCampo(b0, 'vista', 'SENCILLA')
    const b2 = responderSituaciones(b0, ['INVERSIONES'])
    expect(copia(b0)).toEqual(instantanea)
    expect(b1).not.toBe(b0)
    expect(b2).not.toBe(b0)
    expect(b0.campos.vista.valor).toBe(BORRADOR_INICIAL.vista)
  })

  it('lo que devuelve está congelado: mutarlo falla en vez de pasar inadvertido', () => {
    const b = crearBorrador(perfilVigente())
    expect(() => {
      ;(b as unknown as { conocimiento: string }).conocimiento = 'AVANZADO'
    }).toThrow(TypeError)
    expect(() => {
      ;(b.campos.vista as unknown as { valor: string }).valor = 'SENCILLA'
    }).toThrow(TypeError)
    expect(() => {
      ;(b.vigente as unknown as { vista: string }).vista = 'SENCILLA'
    }).toThrow(TypeError)
    const r = revisar(b)
    expect(() => {
      ;(r.configuracion as unknown as { vista: string }).vista = 'SENCILLA'
    }).toThrow(TypeError)
    const c = confirmar(elegirCampo(b, 'vista', 'SENCILLA'))
    expect(c.tipo).toBe('ESCRIBIR')
    if (c.tipo === 'ESCRIBIR') {
      expect(() => {
        ;(c.perfil as unknown as { vista: string }).vista = 'DETALLADA'
      }).toThrow(TypeError)
    }
  })

  it('modificar la lista que se pasó a responderSituaciones no altera el borrador', () => {
    const lista: Situacion[] = ['DEUDAS']
    const b = responderSituaciones(crearBorrador(), lista)
    lista.push('RESERVA')
    expect(b.situaciones).toEqual(['DEUDAS'])
  })
})

describe('independencia entre borradores', () => {
  it('dos borradores de primer uso no comparten nada', () => {
    const a = crearBorrador()
    const b = crearBorrador()
    const a2 = verTodo(elegirCampo(responderSituaciones(responderConocimiento(a, 'AVANZADO'), ['DEUDAS']), 'vista', 'SENCILLA'))
    expect(copia(b)).toEqual(copia(crearBorrador()))
    expect(a2.campos.vista.valor).toBe('SENCILLA')
    expect(b.campos.vista.valor).toBeNull()
    expect(b.conocimiento).toBeNull()
  })

  it('dos repeticiones del mismo perfil evolucionan por separado', () => {
    const vigente = perfilVigente()
    const a = crearBorrador(vigente)
    const b = crearBorrador(vigente)
    const a2 = elegirCampo(elegirCampo(a, 'vista', 'SENCILLA'), 'moduloInversiones', true)
    const b2 = responderConocimiento(b, 'PRINCIPIANTE')
    expect(config(a2)).toMatchObject({ vista: 'SENCILLA', moduloInversiones: true })
    expect(config(b2)).toEqual({ ...BORRADOR_INICIAL })
    expect(config(a)).toEqual({ ...BORRADOR_INICIAL })
    expect(a2.vigente).not.toBe(b2.vigente)
  })

  it('cancelar uno no afecta al otro', () => {
    const a = elegirCampo(crearBorrador(), 'vista', 'SENCILLA')
    const b = elegirCampo(crearBorrador(), 'vista', 'DETALLADA')
    cancelar(a)
    expect(config(b).vista).toBe('DETALLADA')
  })
})

describe('validaciones y contratos del perfil existente', () => {
  it('rechaza valores fuera de los dominios del perfil', () => {
    const b = crearBorrador()
    expect(() => elegirCampo(b, 'vista', 'ENORME' as VistaPreferida)).toThrow(/no válido/)
    expect(() => elegirCampo(b, 'enfoque', 'TODO' as EnfoqueFinanciero)).toThrow()
    expect(() => elegirCampo(b, 'explicacion', 'NADA' as NivelExplicacion)).toThrow()
    expect(() => elegirCampo(b, 'moduloDeudas', 'si' as unknown as boolean)).toThrow()
    expect(() => responderConocimiento(b, 'EXPERTO' as Conocimiento)).toThrow()
    expect(() => responderSituaciones(b, ['OTRA' as Situacion])).toThrow()
  })

  it('Gastos y movimientos no se puede elegir ni apagar: siempre sale activo', () => {
    expect(() => elegirCampo(crearBorrador(), 'moduloGastos' as CampoPerfil, false as never)).toThrow(/no editable/)
    expect(config(crearBorrador()).moduloGastos).toBe(true)
  })

  it('los valores neutros están dentro de los dominios y cumplen las reglas del perfil', () => {
    expect(NEUTRO.moduloGastos).toBe(true)
    expect(NEUTRO.moduloAnalisis && !(NEUTRO.moduloDeudas && NEUTRO.moduloReserva)).toBe(false)
  })

  it('lo que se escribe tiene exactamente los ocho campos del perfil existente y ninguno más', () => {
    const r = confirmar(verTodo(responderSituaciones(crearBorrador(), ['DEUDAS'])))
    expect(r.tipo).toBe('ESCRIBIR')
    if (r.tipo === 'ESCRIBIR') expect(Object.keys(r.perfil).sort()).toEqual(['enfoque', 'explicacion', 'moduloAnalisis', 'moduloDeudas', 'moduloGastos', 'moduloInversiones', 'moduloReserva', 'vista'])
  })

  it('en TODAS las combinaciones elegibles, ESCRIBIR respeta las reglas del perfil y lo demás se bloquea', () => {
    const enfoques: EnfoqueFinanciero[] = ['CONTROL_GASTOS', 'DEUDAS', 'RESERVA', 'AHORRO', 'COMPLETO']
    const booleanos = [false, true]
    let escritos = 0
    let bloqueados = 0
    for (const enfoque of enfoques) {
      for (const deudas of booleanos) {
        for (const reserva of booleanos) {
          for (const inversiones of booleanos) {
            for (const analisis of booleanos) {
              let b = crearBorrador()
              b = elegirCampo(b, 'enfoque', enfoque)
              b = elegirCampo(b, 'moduloDeudas', deudas)
              b = elegirCampo(b, 'moduloReserva', reserva)
              b = elegirCampo(b, 'moduloInversiones', inversiones)
              b = elegirCampo(b, 'moduloAnalisis', analisis)
              const r = confirmar(prepararRevision(b))
              const hayConflicto = (analisis && (!deudas || !reserva)) || (enfoque === 'DEUDAS' && !deudas) || (enfoque === 'RESERVA' && !reserva)
              if (hayConflicto) {
                expect(r.tipo).toBe('BLOQUEADO')
                bloqueados++
              } else {
                expect(r.tipo).toBe('ESCRIBIR')
                if (r.tipo === 'ESCRIBIR') {
                  expect(r.perfil.moduloGastos).toBe(true)
                  expect(r.perfil.moduloAnalisis && !(r.perfil.moduloDeudas && r.perfil.moduloReserva)).toBe(false)
                  expect(r.perfil).toMatchObject({ enfoque, moduloDeudas: deudas, moduloReserva: reserva, moduloInversiones: inversiones, moduloAnalisis: analisis })
                }
                escritos++
              }
            }
          }
        }
      }
    }
    expect(escritos + bloqueados).toBe(5 * 16)
    expect(escritos).toBeGreaterThan(0)
    expect(bloqueados).toBeGreaterThan(0)
  })

  it('es determinista: la misma secuencia produce el mismo resultado', () => {
    const recorrido = () => {
      let b = crearBorrador(perfilVigente({ vista: 'DETALLADA' }))
      b = responderConocimiento(b, 'PRINCIPIANTE')
      b = responderSituaciones(b, ['RESERVA', 'INVERSIONES'])
      b = elegirCampo(b, 'moduloInversiones', true)
      return { r: revisar(b), c: confirmar(b) }
    }
    expect(recorrido()).toEqual(recorrido())
  })
})

describe('ejemplos de revisión del documento', () => {
  it('ejemplo 1: sin conflictos, con orígenes distintos por línea', () => {
    let b = crearBorrador()
    b = responderConocimiento(b, 'PRINCIPIANTE')
    b = elegirCampo(b, 'enfoque', 'CONTROL_GASTOS')
    b = responderSituaciones(b, ['RESERVA'])
    b = mostrar(b, 'moduloDeudas')
    b = mostrar(b, 'moduloReserva') // preseleccionado por la situación
    b = elegirCampo(b, 'moduloReserva', true) // la persona lo confirma
    b = mostrar(b, 'moduloInversiones', 'moduloAnalisis', 'vista') // vista sugerida por el conocimiento
    b = elegirCampo(b, 'explicacion', 'UNA_ACCION')
    const r = revisar(b)
    const origen = (c: CampoPerfil) => r.lineas.find((l) => l.campo === c)?.origen
    expect(origen('enfoque')).toBe('ELEGIDO')
    expect(origen('moduloReserva')).toBe('ELEGIDO')
    expect(origen('vista')).toBe('SUGERIDO')
    expect(origen('explicacion')).toBe('ELEGIDO')
    expect(r.configuracion).toMatchObject({ enfoque: 'CONTROL_GASTOS', moduloReserva: true, moduloDeudas: false, vista: 'SENCILLA', explicacion: 'UNA_ACCION' })
    expect(r.puedeConfirmar).toBe(true)
    expect(r.conflictos).toEqual([])
  })

  it('ejemplo 2: conflicto C1, «Confirmar» bloqueado hasta elegir una opción', () => {
    const b = elegirCampo(crearBorrador(), 'moduloAnalisis', true)
    const r = revisar(elegirCampo(b, 'moduloReserva', true))
    expect(r.conflictos.map((c) => c.codigo)).toEqual(['C1'])
    expect(r.puedeConfirmar).toBe(false)
  })

  it('ejemplo 3: respuestas «No sé»: solo Gastos activo y valores neutros con su motivo', () => {
    const r = revisar(verTodo(responderSituaciones(responderConocimiento(crearBorrador(), 'PREFIERO_NO_DECIR'), ['NO_SE'])))
    expect(r.configuracion).toMatchObject({ moduloDeudas: false, moduloReserva: false, moduloInversiones: false, moduloAnalisis: false, vista: 'SENCILLA' })
    expect(r.lineas.find((l) => l.campo === 'vista')?.motivo).toBe('Valor neutro: no indicaste tu nivel.')
  })
})
