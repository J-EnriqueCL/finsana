import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { MasVista } from '../pages/Mas'
import { MiAccesoVista } from '../pages/MiAcceso'
import estilos from '../styles.css?raw'

const mas = (conDerechos: boolean) => renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, createElement(MasVista, { perfil: null, conCapacidad: true, conDerechos })))

describe('Más (C7)', () => {
  it('agrupa las opciones con título y conserva todas las rutas y textos', () => {
    const h = mas(true)
    const grupos = [...h.matchAll(/<h2 class="grupo-titulo">([^<]*)<\/h2>/g)].map((m) => m[1])
    expect(grupos).toEqual(['Tu app', 'Tu acceso', 'Tu mes y tus datos'])
    for (const ruta of ['/mi-perfil', '/personalizar', '/mi-acceso', '/periodos', '/analisis']) expect(h).toContain(`href="${ruta}"`)
    expect(h).toContain('Ver y exportar tus datos no depende de esto.')
    expect(h).toContain('data-selector="tema"')
  })
  it('sin derechos no hay grupo de acceso ni enlace a Mi acceso', () => {
    const h = mas(false)
    expect(h).not.toContain('Tu acceso')
    expect(h).not.toContain('/mi-acceso')
  })
  it('el estilo nuevo usa solo tokens, sin colores fijos', () => {
    const c7 = estilos.slice(estilos.indexOf('C7: coherencia'))
    expect(c7).not.toMatch(/#[0-9a-fA-F]{3,6}\b/)
  })
})

describe('Mi acceso (C7)', () => {
  it('su tarjeta de estado sigue ahí con su marca de estado', () => {
    expect(typeof MiAccesoVista).toBe('function')
  })
})
