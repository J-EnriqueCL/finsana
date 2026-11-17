import { afterEach, describe, expect, it, vi } from 'vitest'
import { BORRADOR_INICIAL } from './perfil'
import {
  ENFOQUES,
  PASOS,
  PREGUNTAS,
  RUTA_CUESTIONARIO,
  buscarDelPaso,
  pasoDesdeUrl,
  profundidadDe,
  camposDelPaso,
  comprobarPrimerUso,
  debeOfrecer,
  enfoquesParaResolver,
  entrarEnPaso,
  marcarOfertaMostrada,
  ofertaMostrada,
  pasoAnterior,
  pasoDelCampo,
  progreso,
  reiniciarOferta,
  siguientePaso,
  textoDeValor,
  type Paso,
} from './cuestionario'
import {
  aplicarSugerencia,
  cancelar,
  confirmar,
  crearBorrador,
  elegirCampo,
  prepararRevision,
  resolverConflicto,
  responderConocimiento,
  responderSituaciones,
  revisar,
  sugerenciasPendientes,
  type Borrador,
} from './personalizacion'
import type { Perfil } from '../api/tipos'

const SIN: { personalizacion: boolean; personalizacionPospuesta: boolean } = { personalizacion: false, personalizacionPospuesta: false }
const CON = { personalizacion: true, personalizacionPospuesta: false }
const POSPUESTA = { personalizacion: true, personalizacionPospuesta: true }

const vigente = (c: Partial<Perfil> = {}): Perfil => ({ ...BORRADOR_INICIAL, creadoEn: '2026-11-03T19:00:00Z', actualizadoEn: '2026-11-03T19:00:00Z', ...c })

/** Recorre las pantallas como lo hace la interfaz: cada pregunta muestra sus campos. */
const visitar = (b: Borrador, ...pasos: Paso[]) => pasos.reduce((acc, p) => entrarEnPaso(acc, p), b)

describe('recorrido: pasos, progreso y campos de cada pregunta', () => {
  it('el orden es bienvenida, seis preguntas y revisión', () => {
    expect(PASOS).toEqual(['BIENVENIDA', 'P1', 'P2', 'P3', 'P4', 'P5', 'P6', 'REVISION'])
    expect(PREGUNTAS).toHaveLength(6)
    expect(Object.isFrozen(PASOS)).toBe(true)
  })

  it('siguiente y anterior se detienen en los extremos', () => {
    expect(siguientePaso('BIENVENIDA')).toBe('P1')
    expect(siguientePaso('P6')).toBe('REVISION')
    expect(siguientePaso('REVISION')).toBe('REVISION')
    expect(pasoAnterior('P1')).toBe('BIENVENIDA')
    expect(pasoAnterior('REVISION')).toBe('P6')
    expect(pasoAnterior('BIENVENIDA')).toBe('BIENVENIDA')
  })

  it('el progreso es «n de 6» solo en las preguntas', () => {
    expect(progreso('BIENVENIDA')).toBeNull()
    expect(progreso('REVISION')).toBeNull()
    expect(PREGUNTAS.map((p) => progreso(p))).toEqual([1, 2, 3, 4, 5, 6].map((actual) => ({ actual, total: 6 })))
  })

  it('las preguntas 1 y 3 no deciden ningún campo; las demás, los suyos', () => {
    expect(camposDelPaso('P1')).toEqual([])
    expect(camposDelPaso('P3')).toEqual([])
    expect(camposDelPaso('P2')).toEqual(['enfoque'])
    expect(camposDelPaso('P4')).toEqual(['moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis'])
    expect(camposDelPaso('P5')).toEqual(['vista'])
    expect(camposDelPaso('P6')).toEqual(['explicacion'])
  })

  it('«Cambiar» en la revisión lleva a la pregunta que decide ese campo', () => {
    expect(pasoDelCampo('enfoque')).toBe('P2')
    expect(pasoDelCampo('moduloDeudas')).toBe('P4')
    expect(pasoDelCampo('moduloAnalisis')).toBe('P4')
    expect(pasoDelCampo('vista')).toBe('P5')
    expect(pasoDelCampo('explicacion')).toBe('P6')
  })

  it('mostrar una pregunta muestra sus campos con la sugerencia vigente; las demás no se tocan', () => {
    let b = responderConocimiento(crearBorrador(), 'PRINCIPIANTE')
    b = entrarEnPaso(b, 'P5')
    expect(b.campos.vista).toMatchObject({ valor: 'SENCILLA', origen: 'SUGERIDO', visto: true })
    expect(b.campos.explicacion.visto).toBe(false)
    b = entrarEnPaso(b, 'P6')
    expect(b.campos.explicacion).toMatchObject({ valor: 'UNA_ACCION', origen: 'SUGERIDO' })
  })

  it('volver a una pregunta ya vista no cambia sus valores (congelación)', () => {
    let b = visitar(responderConocimiento(crearBorrador(), 'AVANZADO'), 'P5')
    expect(b.campos.vista.valor).toBe('DETALLADA')
    b = responderConocimiento(b, 'PRINCIPIANTE')
    b = entrarEnPaso(b, 'P5')
    expect(b.campos.vista.valor).toBe('DETALLADA')
    expect(sugerenciasPendientes(b).map((p) => p.campo)).toEqual(['vista'])
  })
})

describe('textos', () => {
  it('las tres etiquetas del estilo de orientación son las del documento', () => {
    expect(textoDeValor('explicacion', 'UNA_ACCION')).toBe('Destacar una acción')
    expect(textoDeValor('explicacion', 'VARIAS_OPCIONES')).toBe('Varias opciones')
    expect(textoDeValor('explicacion', 'SOLO_ALERTAS')).toBe('Destacar solo lo importante')
  })

  it('los módulos se leen como activado o desactivado, y vista y enfoque con su nombre', () => {
    expect(textoDeValor('moduloDeudas', true)).toBe('Activado')
    expect(textoDeValor('moduloAnalisis', false)).toBe('Desactivado')
    expect(textoDeValor('vista', 'SENCILLA')).toBe('Sencilla')
    expect(textoDeValor('enfoque', 'AHORRO')).toBe('Ahorrar más')
  })

  it('elegir el mismo enfoque que causó C3 o C4 no se ofrece como solución', () => {
    expect(enfoquesParaResolver('C3').map(([v]) => v)).not.toContain('DEUDAS')
    expect(enfoquesParaResolver('C4').map(([v]) => v)).not.toContain('RESERVA')
    expect(enfoquesParaResolver('C3')).toHaveLength(ENFOQUES.length - 1)
  })
})

describe('cuándo se ofrece el cuestionario', () => {
  afterEach(() => reiniciarOferta())

  it('solo con la capacidad, perfil sin configurar, apertura no pospuesta y sin ofrecerse ya', () => {
    expect(debeOfrecer(CON, false, false)).toBe(true)
    expect(debeOfrecer(SIN, false, false)).toBe(false)
    expect(debeOfrecer(CON, true, false)).toBe(false) // perfil ya configurado
    expect(debeOfrecer(POSPUESTA, false, false)).toBe(false) // «Configurar después» en esta apertura
    expect(debeOfrecer(CON, false, true)).toBe(false) // ya se ofreció en este documento
  })

  it('sin la capacidad NO se consulta nada: ni siquiera el perfil', async () => {
    const leer = vi.fn(async () => false)
    expect(await comprobarPrimerUso(SIN, leer)).toBe('NADA')
    expect(leer).not.toHaveBeenCalled()
  })

  it('con la apertura pospuesta no se consulta ni se ofrece', async () => {
    const leer = vi.fn(async () => false)
    expect(await comprobarPrimerUso(POSPUESTA, leer)).toBe('NADA')
    expect(leer).not.toHaveBeenCalled()
  })

  it('con capacidad y perfil sin configurar se ofrece, tras una sola lectura', async () => {
    const leer = vi.fn(async () => false)
    expect(await comprobarPrimerUso(CON, leer)).toBe('OFRECER')
    expect(leer).toHaveBeenCalledTimes(1)
  })

  it('con capacidad y perfil ya configurado no se ofrece', async () => {
    expect(await comprobarPrimerUso(CON, async () => true)).toBe('NADA')
  })

  it('si la lectura del perfil falla no se ofrece: el cuestionario nunca impide entrar', async () => {
    expect(await comprobarPrimerUso(CON, async () => Promise.reject(new Error('sin respuesta')))).toBe('NADA')
  })

  it('tras ofrecerlo una vez en este documento no vuelve a ofrecerse ni a consultarse; un documento nuevo sí', async () => {
    const leer = vi.fn(async () => false)
    expect(ofertaMostrada()).toBe(false)
    marcarOfertaMostrada()
    expect(await comprobarPrimerUso(CON, leer)).toBe('NADA')
    expect(leer).not.toHaveBeenCalled()
    reiniciarOferta() // «WebView recreada»: el módulo nace limpio
    expect(await comprobarPrimerUso(CON, leer)).toBe('OFRECER')
  })
})

describe('recorrido completo con las reglas de B1 (lo que hará la interfaz)', () => {
  it('primer uso, camino feliz: principiante con deudas → revisión sin conflictos → un perfil a escribir', () => {
    let b = crearBorrador()
    b = responderConocimiento(b, 'PRINCIPIANTE')
    b = visitar(b, 'P2')
    b = elegirCampo(b, 'enfoque', 'DEUDAS')
    b = responderSituaciones(b, ['DEUDAS'])
    b = visitar(b, 'P4') // toma la sugerencia: Deudas activado
    expect(b.campos.moduloDeudas).toMatchObject({ valor: true, origen: 'SUGERIDO' })
    b = visitar(b, 'P5', 'P6')
    b = prepararRevision(b)
    const r = revisar(b)
    expect(r.conflictos).toEqual([])
    expect(r.puedeConfirmar).toBe(true)
    expect(confirmar(b)).toMatchObject({
      tipo: 'ESCRIBIR',
      perfil: { enfoque: 'DEUDAS', moduloDeudas: true, moduloReserva: false, moduloAnalisis: false, vista: 'SENCILLA', explicacion: 'UNA_ACCION', moduloGastos: true },
    })
  })

  it('«Prefiero no decir» y «No sé»: valores neutros, nada se activa por ellas, y se puede confirmar', () => {
    let b = responderConocimiento(crearBorrador(), 'PREFIERO_NO_DECIR')
    b = responderSituaciones(b, ['NO_SE'])
    b = prepararRevision(visitar(b, 'P2', 'P4', 'P5', 'P6'))
    expect(revisar(b).lineas.every((l) => l.origen === 'NEUTRO')).toBe(true)
    expect(confirmar(b)).toMatchObject({ tipo: 'ESCRIBIR', perfil: { moduloDeudas: false, vista: 'SENCILLA', explicacion: 'VARIAS_OPCIONES' } })
  })

  it('un conflicto bloquea la confirmación hasta resolverlo con una opción explícita', () => {
    let b = elegirCampo(visitar(crearBorrador(), 'P2', 'P4', 'P5', 'P6'), 'moduloAnalisis', true)
    b = prepararRevision(b)
    expect(revisar(b).conflictos.map((c) => c.codigo)).toEqual(['C1', 'C2'])
    expect(confirmar(b)).toMatchObject({ tipo: 'BLOQUEADO', motivo: 'CONFLICTOS' })
    b = resolverConflicto(b, 'C1', { opcion: 'ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS' })
    b = resolverConflicto(b, 'C2', { opcion: 'ACTIVAR_RESERVA_Y_MANTENER_ANALISIS' })
    expect(confirmar(b)).toMatchObject({ tipo: 'ESCRIBIR', perfil: { moduloAnalisis: true, moduloDeudas: true, moduloReserva: true } })
  })

  it('cambiar una respuesta anterior tras ver la revisión solo produce una nota con «Aplicar»; aplicarla es explícito', () => {
    let b = prepararRevision(visitar(crearBorrador(), 'P2', 'P4', 'P5', 'P6'))
    b = responderSituaciones(b, ['INVERSIONES'])
    expect(revisar(b).configuracion.moduloInversiones).toBe(false)
    expect(revisar(b).sugerenciasPendientes.map((s) => s.campo)).toEqual(['moduloInversiones'])
    expect(confirmar(b)).toMatchObject({ tipo: 'ESCRIBIR', perfil: { moduloInversiones: false } }) // una nota no bloquea
    b = aplicarSugerencia(b, 'moduloInversiones')
    expect(revisar(b).configuracion.moduloInversiones).toBe(true)
  })

  it('repetición: omitir 1 y 3 conserva el perfil vigente y no se escribe nada', () => {
    const b = crearBorrador(vigente({ vista: 'SENCILLA', moduloInversiones: true }))
    expect(b.modo).toBe('REPETICION')
    expect(confirmar(prepararRevision(visitar(b, 'P2', 'P4', 'P5', 'P6')))).toEqual({ tipo: 'SIN_CAMBIOS' })
  })

  it('cancelar en cualquier paso descarta el borrador y no escribe: el perfil vigente queda como estaba', () => {
    const v = vigente({ enfoque: 'AHORRO' })
    let b = crearBorrador(v)
    b = elegirCampo(visitar(b, 'P2'), 'enfoque', 'DEUDAS')
    const r = cancelar(b)
    expect(r.escribir).toBe(false)
    expect(r.borrador).toBeNull()
    expect(r.perfilVigente?.enfoque).toBe('AHORRO')
  })
})

describe('el paso vive en la URL: cada paso es una entrada del historial', () => {
  it('sin paso (o con uno desconocido) es la bienvenida', () => {
    for (const s of ['', '?', '?paso=', '?paso=NADA', '?paso=BIENVENIDA', '?otro=1', '?paso=p2']) expect(pasoDesdeUrl(s)).toEqual({ paso: 'BIENVENIDA', desdeRevision: false })
  })

  it('cada paso sale de su URL y vuelve a ella (ida y vuelta)', () => {
    expect(buscarDelPaso('BIENVENIDA')).toBe('')
    expect(buscarDelPaso('P2')).toBe('?paso=P2')
    for (const p of PASOS) expect(pasoDesdeUrl(buscarDelPaso(p)).paso).toBe(p)
    expect(RUTA_CUESTIONARIO).toBe('/personalizar')
  })

  it('«desde la revisión» solo vale en una pregunta', () => {
    expect(buscarDelPaso('P5', true)).toBe('?paso=P5&desde=revision')
    expect(pasoDesdeUrl('?paso=P5&desde=revision')).toEqual({ paso: 'P5', desdeRevision: true })
    expect(buscarDelPaso('REVISION', true)).toBe('?paso=REVISION')
    expect(pasoDesdeUrl('?paso=REVISION&desde=revision').desdeRevision).toBe(false)
    expect(pasoDesdeUrl('?desde=revision').desdeRevision).toBe(false)
  })

  it('la profundidad sale del state de la entrada; sin state o con basura es 0 (la bienvenida)', () => {
    expect(profundidadDe({ n: 3 })).toBe(3)
    for (const x of [undefined, null, {}, { n: 0 }, { n: -1 }, { n: 1.5 }, { n: '2' }, 'x', 7]) expect(profundidadDe(x)).toBe(0)
  })

  /** Un historial mínimo (como el de la WebView): empujar corta lo que hubiera por delante; atrás y adelante se mueven por las entradas. */
  function historial() {
    const e: Array<{ search: string; state: unknown }> = [{ search: '', state: undefined }]
    let i = 0
    return {
      actual: () => ({ ...pasoDesdeUrl(e[i].search), profundidad: profundidadDe(e[i].state) }),
      push(p: Paso, desde = false) {
        const n = profundidadDe(e[i].state) + 1
        e.splice(i + 1)
        e.push({ search: buscarDelPaso(p, desde), state: { n } })
        i++
      },
      atras: () => (i > 0 ? (i--, true) : false),
      adelante: () => (i < e.length - 1 ? (i++, true) : false),
      puedeRetroceder: () => i > 0,
    }
  }

  it('avanzar empuja entradas y «Atrás» del sistema regresa a la pregunta anterior; «Adelante» recorre las ya visitadas', () => {
    const h = historial()
    for (const p of ['P1', 'P2', 'P3'] as Paso[]) h.push(p)
    expect(h.actual().paso).toBe('P3')
    h.atras()
    expect(h.actual().paso).toBe('P2')
    h.atras()
    expect(h.actual().paso).toBe('P1')
    h.atras()
    expect(h.actual()).toMatchObject({ paso: 'BIENVENIDA', profundidad: 0 })
    expect(h.puedeRetroceder()).toBe(false) // desde la bienvenida no hay paso anterior
    expect(h.adelante() && h.actual().paso).toBe('P1')
    expect(h.adelante() && h.actual().paso).toBe('P2')
    h.push('P4') // avanzar desde una pregunta ya visitada corta lo que había por delante
    expect(h.adelante()).toBe(false)
  })

  it('desde la revisión, «Atrás» regresa a la pregunta 6; «Cambiar» empuja la pregunta y «Atrás» regresa a la revisión', () => {
    const h = historial()
    for (const p of ['P1', 'P2', 'P3', 'P4', 'P5', 'P6', 'REVISION'] as Paso[]) h.push(p)
    h.atras()
    expect(h.actual().paso).toBe('P6')
    h.adelante()
    h.push('P5', true)
    expect(h.actual()).toMatchObject({ paso: 'P5', desdeRevision: true, profundidad: 8 })
    h.atras()
    expect(h.actual()).toMatchObject({ paso: 'REVISION', desdeRevision: false })
  })

  it('la profundidad dice cuántas entradas retroceder para salir del recorrido, desde cualquier paso', () => {
    const h = historial()
    for (const p of ['P1', 'P2', 'P3'] as Paso[]) h.push(p)
    let atras = h.actual().profundidad
    expect(atras).toBe(3)
    while (atras-- > 0) h.atras()
    expect(h.actual()).toMatchObject({ paso: 'BIENVENIDA', profundidad: 0 })
  })

  it('el borrador se conserva al retroceder y volver: navegar no lo toca, y mostrar un paso ya visto no cambia nada', () => {
    let b = visitar(crearBorrador(), 'P2')
    b = elegirCampo(b, 'enfoque', 'AHORRO')
    b = responderConocimiento(b, 'PRINCIPIANTE')
    b = visitar(b, 'P4', 'P5', 'P6')
    const h = historial()
    for (const p of ['P1', 'P2', 'P3', 'P4', 'P5', 'P6'] as Paso[]) h.push(p)
    h.atras()
    h.atras()
    h.adelante()
    // al llegar de nuevo a un paso visitado se vuelve a «mostrar»: debe ser la misma referencia (sin cambios)
    for (const p of PREGUNTAS) expect(entrarEnPaso(b, p)).toBe(b)
    expect(b.campos.enfoque).toMatchObject({ valor: 'AHORRO', origen: 'ELEGIDO' })
    expect(b.conocimiento).toBe('PRINCIPIANTE')
    const listo = prepararRevision(b)
    expect(prepararRevision(listo)).toBe(listo) // la revisión, igual
  })

  it('en una repetición rige el mismo mecanismo de pasos', () => {
    const b = crearBorrador(vigente())
    expect(pasoDesdeUrl(buscarDelPaso('P2')).paso).toBe('P2')
    expect(entrarEnPaso(b, 'P2')).toBe(b) // todos los campos ya nacen vistos
    expect(prepararRevision(b)).toBe(b)
  })
})
