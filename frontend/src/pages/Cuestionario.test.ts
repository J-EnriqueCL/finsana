import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Bienvenida, Pregunta, Recorrido, Revision } from './Cuestionario'
import { Mas } from './Mas'
import { PrimerUso } from './PrimerUso'
import { BORRADOR_INICIAL } from '../util/perfil'
import { PREGUNTAS as TODAS, entrarEnPaso, reiniciarOferta, marcarOfertaMostrada, type PasoPregunta } from '../util/cuestionario'
import { crearBorrador, elegirCampo, prepararRevision, responderConocimiento, responderSituaciones, type Borrador, type Modo } from '../util/personalizacion'
import type { Perfil } from '../api/tipos'

const PREGUNTAS = TODAS as readonly PasoPregunta[]
const nada = () => undefined
const html = (e: ReactElement) => renderToStaticMarkup(e)
const enRuta = (e: ReactElement) => html(createElement(StaticRouter, { location: '/' }, e))
const botones = (h: string) => [...h.matchAll(/<button[^>]*>([^<]*)<\/button>/g)].map((m) => m[1])
const deshabilitado = (h: string, texto: string) => new RegExp(`<button[^>]*disabled[^>]*>${texto}</button>`).test(h)

const vigente = (c: Partial<Perfil> = {}): Perfil => ({ ...BORRADOR_INICIAL, creadoEn: 'x', actualizadoEn: 'x', ...c })

function recorrido(location: string, perfil: Perfil | null = null) {
  return html(createElement(StaticRouter, { location }, createElement(Recorrido, { vigente: perfil })))
}
function bienvenida(modo: Modo, enCurso = false) {
  return html(createElement(Bienvenida, { modo, enCurso, alEmpezar: nada, alPosponer: nada, alCancelar: nada }))
}
function pregunta(paso: PasoPregunta, b: Borrador, desdeRevision = false) {
  return html(createElement(Pregunta, { paso, borrador: entrarEnPaso(b, paso), desdeRevision, alCambiar: nada, alAdelante: nada, alAtras: nada, alCancelar: nada }))
}
function revision(b: Borrador, enCurso = false) {
  return html(
    createElement(Revision, { borrador: b, enCurso, alCambiar: nada, alEditar: nada, alCorregirPregunta: nada, alAtras: nada, alConfirmar: nada, alCancelar: nada }),
  )
}

describe('bienvenida', () => {
  it('primer uso: explicación breve y los botones «Empezar» y «Configurar después»', () => {
    const h = bienvenida('PRIMER_USO')
    expect(h).toContain('6 preguntas cortas')
    expect(h).toContain('Tus datos se quedan en este teléfono')
    expect(botones(h)).toEqual(['Empezar', 'Configurar después'])
  })

  it('repetición: parte de la configuración actual y se sale con «Cancelar» (no hay «Configurar después»)', () => {
    const h = bienvenida('REPETICION')
    expect(h).toContain('Partimos de tu configuración actual')
    expect(botones(h)).toEqual(['Empezar', 'Cancelar'])
    expect(h).not.toContain('Configurar después')
  })

  it('mientras se registra «Configurar después» los botones se bloquean', () => {
    const h = bienvenida('PRIMER_USO', true)
    expect(deshabilitado(h, 'Empezar')).toBe(true)
    expect(deshabilitado(h, 'Un momento…')).toBe(true)
  })
})

describe('recorrido: el paso sale de la URL', () => {
  it('sin paso muestra la bienvenida, en primer uso o en repetición según haya perfil vigente', () => {
    const primer = recorrido('/personalizar')
    expect(primer).toContain('data-paso="BIENVENIDA"')
    expect(primer).toContain('data-modo="PRIMER_USO"')
    expect(botones(primer)).toEqual(['Empezar', 'Configurar después'])
    const rep = recorrido('/personalizar', vigente())
    expect(rep).toContain('data-modo="REPETICION"')
    expect(botones(rep)).toEqual(['Empezar', 'Cancelar'])
  })

  it('una URL con un paso, en un componente recién montado (sin borrador), no muestra nada: vuelve a la bienvenida', () => {
    for (const paso of ['P1', 'P3', 'P6', 'REVISION']) {
      expect(recorrido('/personalizar?paso=' + paso)).toBe('')
      expect(recorrido('/personalizar?paso=' + paso, vigente())).toBe('')
    }
  })

  it('un paso desconocido se trata como la bienvenida', () => {
    expect(recorrido('/personalizar?paso=XYZ')).toContain('data-paso="BIENVENIDA"')
  })
})

describe('preguntas: una por pantalla, con progreso, «Atrás» y «Cancelar»', () => {
  const b = crearBorrador()

  it.each(PREGUNTAS.map((p, i) => [p, i + 1] as const))('%s muestra «Pregunta %i de 6», Atrás, Cancelar y su avance', (p, n) => {
    const h = pregunta(p, b)
    expect(h).toContain(`Pregunta ${n} de 6`)
    expect(h).toContain(`aria-valuenow="${n}"`)
    const bs = botones(h)
    expect(bs).toContain('Atrás')
    expect(bs).toContain('Cancelar')
    expect(bs).toContain(p === 'P6' ? 'Revisar' : 'Siguiente')
  })

  it('cada pregunta tiene su título y sus opciones', () => {
    expect(pregunta('P1', b)).toContain('¿Qué tanto conoces de finanzas personales?')
    expect(pregunta('P1', b)).toContain('Prefiero no decir')
    expect(pregunta('P2', b)).toContain('Salir de deudas')
    const p3 = pregunta('P3', b)
    for (const t of ['Tengo deudas', 'Tengo dinero apartado para emergencias', 'Tengo inversiones', 'Ninguna', 'No sé']) expect(p3).toContain(t)
    const p4 = pregunta('P4', b)
    expect(p4).toContain('Gastos y movimientos')
    expect(p4).toContain('siempre activo')
    for (const t of ['Deudas', 'Reserva para emergencias', 'Inversiones', 'Análisis de mi situación']) expect(p4).toContain(t)
    expect(pregunta('P5', b)).toContain('Sencilla')
    const p6 = pregunta('P6', b)
    for (const t of ['Destacar una acción', 'Varias opciones', 'Destacar solo lo importante']) expect(p6).toContain(t)
  })

  it('Gastos y movimientos aparece activo y no se puede cambiar', () => {
    expect(pregunta('P4', b)).toMatch(/<input[^>]*type="checkbox"[^>]*checked=""[^>]*disabled=""|<input[^>]*type="checkbox"[^>]*disabled=""[^>]*checked=""/)
  })

  it('una sugerencia llega preseleccionada y marcada «Sugerido», con su motivo', () => {
    const h = pregunta('P5', responderConocimiento(b, 'PRINCIPIANTE'))
    expect(h).toContain('data-origen="SUGERIDO"')
    expect(h).toContain('Sugerido')
    expect(h).toContain('tu respuesta de conocimiento (principiante)')
    expect(h).toMatch(/name="vista"[^>]*checked=""|checked=""[^>]*name="vista"/)
  })

  it('en una repetición los campos parten de la configuración actual, marcada «Actual»', () => {
    const h = pregunta('P5', crearBorrador(vigente({ vista: 'DETALLADA' })))
    expect(h).toContain('data-origen="ACTUAL"')
    expect(h).toContain('>Actual<')
  })

  it('al venir de la revisión el botón vuelve a la revisión', () => {
    const bs = botones(pregunta('P2', b, true))
    expect(bs).toContain('Volver a la revisión')
    expect(bs).toContain('Listo')
    expect(bs).not.toContain('Atrás')
  })

  it('una nota de sugerencia nueva sobre un campo ya visto trae «Aplicar» y no cambia lo elegido', () => {
    let borrador = elegirCampo(entrarEnPaso(crearBorrador(), 'P5'), 'vista', 'DETALLADA')
    borrador = responderConocimiento(borrador, 'PRINCIPIANTE')
    const h = pregunta('P5', borrador)
    expect(h).toContain('data-sugerencia="vista"')
    expect(botones(h)).toContain('Aplicar')
    expect(h).toMatch(/Tu respuesta ahora sugeriría <strong>Sencilla<\/strong>/)
  })
})

describe('revisión', () => {
  const listo = (b: Borrador) => prepararRevision(entrarEnPaso(entrarEnPaso(b, 'P2'), 'P4'))

  it('muestra cada ajuste con su origen y motivo, y «Cambiar» en cada línea', () => {
    const b = listo(elegirCampo(responderConocimiento(crearBorrador(), 'PRINCIPIANTE'), 'enfoque' as never, 'AHORRO' as never))
    const h = revision(b)
    expect(h).toContain('Revisión de tu configuración')
    for (const c of ['enfoque', 'moduloDeudas', 'moduloReserva', 'moduloInversiones', 'moduloAnalisis', 'vista', 'explicacion']) expect(h).toContain(`data-campo="${c}"`)
    expect(h).toContain('Elegido por ti.')
    expect(h).toContain('Sugerido por tu respuesta de conocimiento')
    expect(h).toContain('Valor neutro')
    expect(botones(h).filter((t) => t === 'Cambiar')).toHaveLength(7)
    expect(h).toContain('Gastos y movimientos')
    expect(h).toContain('no borra tus datos')
  })

  it('sin conflictos «Confirmar» está habilitado', () => {
    const h = revision(listo(crearBorrador()))
    expect(botones(h)).toContain('Confirmar')
    expect(deshabilitado(h, 'Confirmar')).toBe(false)
    expect(h).not.toContain('data-conflicto')
  })

  it('con un conflicto se muestra con sus opciones y «Confirmar» queda desactivado', () => {
    const h = revision(listo(elegirCampo(crearBorrador(), 'moduloAnalisis', true)))
    expect(h).toContain('data-conflicto="C1"')
    expect(h).toContain('data-conflicto="C2"')
    expect(h).toContain('data-opcion="ACTIVAR_DEUDAS_Y_MANTENER_ANALISIS"')
    expect(h).toContain('data-opcion="QUITAR_ANALISIS"')
    expect(h).toContain('Activar Deudas y mantener el análisis')
    expect(h).toContain('no una exigencia del motor')
    expect(deshabilitado(h, 'Confirmar')).toBe(true)
  })

  it('C3 ofrece cambiar el enfoque sin incluir el enfoque que lo causó; C6 ofrece corregir la pregunta', () => {
    const c3 = revision(elegirCampo(listo(crearBorrador()), 'enfoque', 'DEUDAS'))
    expect(c3).toContain('data-conflicto="C3"')
    const select = c3.match(/<select[\s\S]*?<\/select>/)?.[0] ?? ''
    expect(select).not.toContain('Salir de deudas')
    expect(select).toContain('Ver todo')
    const c6 = revision(listo(responderSituaciones(crearBorrador(), ['NINGUNA', 'DEUDAS'])))
    expect(c6).toContain('data-conflicto="C6"')
    expect(c6).toContain('data-opcion="CORREGIR_PREGUNTA"')
  })

  it('una nota pendiente muestra «Aplicar» y NO bloquea «Confirmar»', () => {
    const b = responderSituaciones(listo(crearBorrador()), ['INVERSIONES'])
    const h = revision(b)
    expect(h).toContain('data-sugerencia="moduloInversiones"')
    expect(botones(h)).toContain('Aplicar')
    expect(deshabilitado(h, 'Confirmar')).toBe(false)
  })

  it('configuración idéntica a la vigente: avisa que no hay nada que guardar y el botón sale sin cambios', () => {
    const h = revision(prepararRevision(crearBorrador(vigente())))
    expect(h).toContain('no hay nada que guardar')
    expect(botones(h)).toContain('Salir sin cambios')
    expect(botones(h)).not.toContain('Confirmar')
  })

  it('mientras se guarda, todo se bloquea', () => {
    const h = revision(listo(crearBorrador()), true)
    expect(deshabilitado(h, 'Guardando…')).toBe(true)
    expect(deshabilitado(h, 'Cancelar')).toBe(true)
    expect(deshabilitado(h, 'Atrás')).toBe(true)
  })
})

describe('con y sin capacidad: «Más» y la comprobación de primer uso', () => {
  beforeEach(() => reiniciarOferta())
  afterEach(() => vi.unstubAllGlobals())

  it('SIN capacidad «Más» no ofrece «Personalizar mi app» (comportamiento de siempre)', () => {
    vi.stubGlobal('window', {})
    const h = enRuta(createElement(Mas))
    expect(h).not.toContain('Personalizar mi app')
    expect(h).toContain('Mi perfil')
    expect(h).not.toContain('/personalizar')
  })

  it('CON capacidad «Más» ofrece «Personalizar mi app»', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    const h = enRuta(createElement(Mas))
    expect(h).toContain('Personalizar mi app')
    expect(h).toContain('href="/personalizar"')
  })

  it('SIN capacidad la aplicación se muestra al instante: no hay pantalla de espera ni consulta', () => {
    vi.stubGlobal('window', {})
    const h = enRuta(createElement(PrimerUso, null, createElement('p', null, 'CONTENIDO')))
    expect(h).toContain('CONTENIDO')
    expect(h).not.toContain('Iniciando')
  })

  it('CON capacidad, sin posponer y sin ofrecer, espera la comprobación antes de mostrar la aplicación', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    const h = enRuta(createElement(PrimerUso, null, createElement('p', null, 'CONTENIDO')))
    expect(h).toContain('Iniciando')
    expect(h).not.toContain('CONTENIDO')
  })

  it('CON capacidad pero pospuesta, o ya ofrecida en este documento, se muestra al instante', () => {
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: true } })
    expect(enRuta(createElement(PrimerUso, null, createElement('p', null, 'CONTENIDO')))).toContain('CONTENIDO')
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false } })
    marcarOfertaMostrada()
    expect(enRuta(createElement(PrimerUso, null, createElement('p', null, 'CONTENIDO')))).toContain('CONTENIDO')
  })
})
