import { afterEach, describe, expect, it, vi } from 'vitest'
import s from '../styles.css?raw'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { alPerderLaSesion } from '../auth/AuthContext'
import { PantallaSinSesion } from '../App'
import { ProveedorSesion } from '../auth/AuthContext'
import { FuncionNoDisponible } from '../components/AvisosNativos'
import { respaldoDisponible } from '../util/respaldoDisponible'
import { MasVista } from './Mas'

/** Rediseño, fase 0: en la app Android nunca se ofrece el respaldo donde está denegado ni se muestra el acceso web. */
const PERSONAL = { finsanaNativo: {} }
const PRUEBA = { finsanaNativo: {}, finsanaCapacidades: { personalizacion: true, asistente: true, sugerencia: true } }
const COMERCIAL = { finsanaNativo: {}, finsanaCapacidades: { personalizacion: true, exportacion: true, derechos: true } }
const NAVEGADOR = {}

const en = (ventana: object) => vi.stubGlobal('window', ventana)
const mas = () => renderToStaticMarkup(createElement(StaticRouter, { location: '/mas' }, createElement(MasVista, { perfil: null, conCapacidad: false })))

afterEach(() => vi.unstubAllGlobals())

describe('«Respaldo» según la variante', () => {
  it('se ofrece en la app personal y en la comercial; no en `prueba` ni en el navegador', () => {
    for (const [ventana, esperado] of [[PERSONAL, true], [COMERCIAL, true], [PRUEBA, false], [NAVEGADOR, false]] as const) {
      en(ventana)
      expect(respaldoDisponible(), JSON.stringify(ventana)).toBe(esperado)
      expect(mas().includes('href="/respaldo"'), JSON.stringify(ventana)).toBe(esperado)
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
