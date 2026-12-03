import { afterEach, describe, expect, it, vi } from 'vitest'
import s from '../styles.css?raw'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { alPerderLaSesion } from '../auth/AuthContext'
import { PantallaSinSesion } from '../App'
import { ProveedorSesion } from '../auth/AuthContext'
import { FuncionNoDisponible } from '../components/AvisosNativos'
import { MasVista } from './Mas'
import { Respaldo } from './Respaldo'
import { AVISO_RESTAURAR_OTRA_CUENTA } from '../util/exportacion'

/** Rediseño, fase 0 y 0b: el respaldo está en las tres variantes Android, con «Volver», y el acceso web no se muestra nunca dentro de la app. */
const PERSONAL = { finsanaNativo: {} }
const PRUEBA = { finsanaNativo: {}, finsanaCapacidades: { personalizacion: true, asistente: true, sugerencia: true } }
const COMERCIAL = { finsanaNativo: {}, finsanaCapacidades: { personalizacion: true, exportacion: true, derechos: true } }
const NAVEGADOR = {}

const en = (ventana: object) => vi.stubGlobal('window', ventana)
const mas = () => renderToStaticMarkup(createElement(StaticRouter, { location: '/mas' }, createElement(MasVista, { perfil: null, conCapacidad: false })))

afterEach(() => vi.unstubAllGlobals())

describe('«Respaldo» en la app Android', () => {
  const pantalla = () => renderToStaticMarkup(createElement(StaticRouter, { location: '/respaldo' }, createElement(Respaldo)))

  it('se ofrece en las tres variantes y no en el navegador', () => {
    for (const [ventana, esperado] of [[PERSONAL, true], [PRUEBA, true], [COMERCIAL, true], [NAVEGADOR, false]] as const) {
      en(ventana)
      expect(mas().includes('href="/respaldo"'), JSON.stringify(ventana)).toBe(esperado)
    }
  })

  it('la pantalla tiene «Volver» arriba, antes del título, y ningún campo de acceso', () => {
    en(PRUEBA)
    const h = pantalla()
    expect(h.indexOf('Volver')).toBeGreaterThanOrEqual(0)
    expect(h.indexOf('Volver')).toBeLessThan(h.indexOf('Respaldo y restauración'))
    expect(h).not.toContain('type="password"')
    expect(h).not.toContain('Iniciar sesión')
  })

  it('con cuentas avisa de que puede venir de otra cuenta; la app personal, no', () => {
    for (const [ventana, esperado] of [[PRUEBA, true], [COMERCIAL, true], [PERSONAL, false]] as const) {
      en(ventana)
      expect(pantalla().includes(AVISO_RESTAURAR_OTRA_CUENTA), JSON.stringify(ventana)).toBe(esperado)
    }
  })
})

describe('el acceso web no existe dentro de la app', () => {
  const sinSesion = () => renderToStaticMarkup(createElement(ProveedorSesion, null, createElement(PantallaSinSesion)))

  it('en la app Android: aviso con «Reintentar», sin formulario de acceso', () => {
    for (const ventana of [PERSONAL, PRUEBA, COMERCIAL]) {
      en(ventana)
      const h = sinSesion()
      expect(h).toContain('Reintentar')
      expect(h).not.toContain('Iniciar sesión')
      expect(h).not.toContain('Crear una cuenta')
      expect(h).not.toContain('type="password"')
    }
  })

  it('en el navegador sigue el acceso de siempre', () => {
    en(NAVEGADOR)
    expect(sinSesion()).toContain('Iniciar sesión')
  })

  it('un 401 en la app avisa sin olvidar a nadie; en el navegador olvida la sesión', () => {
    for (const nativo of [true, false]) {
      const olvidar = vi.fn()
      const avisar = vi.fn()
      alPerderLaSesion(nativo, olvidar, avisar)()
      expect([olvidar.mock.calls.length, avisar.mock.calls.length]).toEqual(nativo ? [0, 1] : [1, 0])
    }
  })

  it('el aviso de función no disponible tiene «Volver» y ningún campo', () => {
    const h = renderToStaticMarkup(createElement(FuncionNoDisponible, { alVolver: () => {} }))
    expect(h).toContain('>Volver</button>')
    expect(h).not.toContain('<input')
  })
})

describe('maquetación', () => {
  it('dentro de la app los márgenes seguros valen cero y no se usan sin pasar por las variables', () => {
    expect(s).toMatch(/:root\.app-nativa \{\s*--seguro-arriba: 0px;\s*--seguro-derecha: 0px;\s*--seguro-abajo: 0px;\s*--seguro-izquierda: 0px;/)
    expect(s.match(/env\(safe-area-inset-/g)).toHaveLength(4) // solo las cuatro definiciones
  })
})
