import { createElement, type ReactElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Bienvenida, Pregunta, Recorrido, Revision } from './Cuestionario'
import { MasVista } from './Mas'
import { ListaFunciones } from './FuncionesDesactivadas'
import { Cuentas } from './Patrimonio'
import { comprobarPrimerUso, entrarEnPaso, marcarOfertaMostrada, reiniciarOferta } from '../util/cuestionario'
import { crearBorrador, elegirCampo, prepararRevision, type Borrador, type Modo } from '../util/personalizacion'
import { BORRADOR_INICIAL } from '../util/perfil'
import type { Perfil } from '../api/tipos'

/** Rediseño, fase 3 (solo `prueba`): cuestionario a pantalla completa y obligatorio la primera vez (V8). */
const nada = () => undefined
const html = (e: ReactElement) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, e))
const perfil = (c: Partial<Perfil> = {}): Perfil => ({ ...BORRADOR_INICIAL, creadoEn: 'x', actualizadoEn: 'x', ...c })
const PRUEBA = { finsanaNativo: {}, finsanaCapacidades: { personalizacion: true, personalizacionPospuesta: false, disenoNuevo: true } }
const salidas = ['Configurar después', 'Cancelar']

const bienvenida = (modo: Modo) => html(createElement(Bienvenida, { nuevo: true, modo, enCurso: false, alEmpezar: nada, alPosponer: nada, alCancelar: nada }))
const pregunta = (b: Borrador, desdeRevision = false) =>
  html(createElement(Pregunta, { nuevo: true, paso: 'P2', borrador: entrarEnPaso(b, 'P2'), desdeRevision, alCambiar: nada, alAdelante: nada, alAtras: nada, alCancelar: nada }))
const revision = (b: Borrador) =>
  html(createElement(Revision, { nuevo: true, borrador: b, enCurso: false, alCambiar: nada, alEditar: nada, alCorregirPregunta: nada, alAtras: nada, alConfirmar: nada, alCancelar: nada }))

afterEach(() => vi.unstubAllGlobals())

describe('la primera vez no hay forma de saltarlo', () => {
  const listo = prepararRevision(entrarEnPaso(entrarEnPaso(crearBorrador(), 'P2'), 'P4'))

  it('ni en la bienvenida, ni en una pregunta, ni en la revisión', () => {
    for (const h of [bienvenida('PRIMER_USO'), pregunta(crearBorrador()), revision(listo)]) for (const s of salidas) expect(h).not.toContain(s)
    expect(bienvenida('PRIMER_USO')).toContain('6 preguntas · 1 minuto')
    expect(bienvenida('PRIMER_USO')).toContain('Tus datos se quedan en este teléfono')
  })

  it('al repetirlo, «✕» es «Cancelar» en las tres pantallas y no existe «Configurar después»', () => {
    const rep = crearBorrador(perfil())
    for (const h of [bienvenida('REPETICION'), pregunta(rep), revision(prepararRevision(rep))]) {
      expect(h).toContain('<span class="solo-lectores">Cancelar</span>')
      expect(h).not.toContain('Configurar después')
    }
  })

  it('una sola barra de progreso, la etapa como palabra, «Atrás» arriba y la acción principal en la barra fija', () => {
    const h = pregunta(crearBorrador())
    expect(h.match(/role="progressbar"/g)).toHaveLength(1)
    expect(h).not.toContain('class="etapas"')
    expect(h).toContain('<p class="etapa-palabra">Sobre ti</p>')
    expect(h).not.toMatch(/class="paso[ "]/) // «paso» es del indicador de «Analizar mes»: sus estilos centraban y apagaban el cuestionario
    expect(h).toContain('<span class="solo-lectores">Atrás</span>')
    expect(h).toMatch(/class="barra-accion"><button type="button">Siguiente</)
    expect(pregunta(crearBorrador(), true)).toContain('<span class="solo-lectores">Volver a la revisión</span>')
  })

  it('la revisión es compacta: «sin elegir» una sola vez, lápiz con nombre, y el motivo solo en lo sugerido', () => {
    const h = revision(listo)
    expect(h).toContain('revision compacta')
    expect(h.match(/data-sin-elegir/g)).toHaveLength(1)
    expect(h).not.toContain('>Valor neutro<')
    expect(h).toContain('aria-label="Cambiar Enfoque"')
    expect(h.match(/aria-label="Cambiar /g)).toHaveLength(7)
    const conflicto = revision(elegirCampo(listo, 'moduloAnalisis', true))
    expect(conflicto).toContain('data-conflicto="C1"')
    expect(conflicto).toMatch(/<button type="button" disabled="">Confirmar</)
  })

  it('el recorrido toma el diseño de la capacidad; sin ella (comercial) conserva «Configurar después»', () => {
    const recorrido = () => html(createElement(Recorrido, { vigente: null }))
    vi.stubGlobal('window', PRUEBA)
    expect(recorrido()).toContain('cuestionario nuevo')
    expect(recorrido()).not.toContain('Configurar después')
    vi.stubGlobal('window', { finsanaCapacidades: { personalizacion: true } })
    expect(recorrido()).toContain('Configurar después')
  })
})

describe('cuándo se exige', () => {
  beforeEach(() => reiniciarOferta())
  const capacidades = { personalizacion: true, personalizacionPospuesta: true }

  it('una cuenta sin perfil guardado, aunque antes lo pospusiera o cancelara', async () => {
    marcarOfertaMostrada()
    expect(await comprobarPrimerUso(capacidades, async () => false, true)).toBe('EXIGIR')
    expect(await comprobarPrimerUso(capacidades, async () => true, true)).toBe('NADA')
  })

  it('si el perfil no se puede leer, no se encierra a nadie; sin capacidad ni se consulta', async () => {
    expect(await comprobarPrimerUso(capacidades, async () => Promise.reject(new Error('x')), true)).toBe('NADA')
    const leer = vi.fn(async () => false)
    expect(await comprobarPrimerUso({ personalizacion: false, personalizacionPospuesta: false }, leer, true)).toBe('NADA')
    expect(leer).not.toHaveBeenCalled()
  })

  it('sin la obligación (comercial), lo pospuesto sigue valiendo', async () => {
    expect(await comprobarPrimerUso(capacidades, async () => false)).toBe('NADA')
  })
})

describe('lo apagado sale de los accesos, sin esconder lo guardado', () => {
  const sin = perfil({ moduloAnalisis: false })
  const mas = (ocultarApagadas: boolean) => html(createElement(MasVista, { perfil: sin, conCapacidad: true, ocultarApagadas }))
  const funciones = () =>
    html(createElement(ListaFunciones, { perfil: sin, pendiente: null, plan: null, enCurso: false, error: null, hecho: null, alElegir: nada, alConfirmar: nada, alCancelar: nada }))

  it('«Más» quita el análisis apagado y deja «Funciones desactivadas»; sin el rediseño, como antes', () => {
    expect(mas(true)).not.toContain('data-no-disponible')
    expect(mas(true)).toContain('Funciones desactivadas (')
    expect(mas(false)).toContain('data-no-disponible="analisis"')
  })

  it('los análisis guardados se alcanzan desde «Funciones desactivadas»', () => {
    vi.stubGlobal('window', PRUEBA)
    expect(funciones()).toContain('Ver análisis guardados')
  })
})

describe('rediseño, fase 6: explicaciones en «ⓘ»', () => {
  const cuentas = () => html(createElement(Cuentas, { perfil: null, hayDeudas: false, conCapacidad: true }))
  const AVISO = 'los saldos actuales nunca se guardan solos como históricos'

  it('en «Mis cuentas» los dos textos quedan dentro de «ⓘ», sin cambiar; sin el rediseño, a la vista', () => {
    vi.stubGlobal('window', PRUEBA)
    const h = cuentas()
    expect(h).toContain('<span class="solo-lectores">Sobre esta pantalla</span>')
    const info = h.slice(h.indexOf('<details class="info-pantalla">'), h.indexOf('</details>'))
    expect(info).toContain('FinSana no se conecta con bancos')
    expect(info.replace(/\s+/g, ' ')).toContain(AVISO)
    vi.stubGlobal('window', {})
    expect(cuentas()).not.toContain('info-pantalla')
    expect(cuentas()).toContain('FinSana no se conecta con bancos')
  })
})
