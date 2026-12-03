import { afterEach, describe, expect, it, vi } from 'vitest'

/**
 * El enlace al chat en «Más»: solo existe en la construcción de prueba (`MODE === 'prueba'`) y solo si la capacidad está declarada (`conChat`). En la
 * construcción normal el bloque no existe aunque se pida. Cada caso carga todo de nuevo con otro modo (y la misma instancia de React y del enrutador).
 */

afterEach(() => vi.unstubAllEnvs())

const mas = async (modo: string, conChat?: boolean) => {
  vi.resetModules()
  vi.stubEnv('MODE', modo)
  const { createElement } = await import('react')
  const { renderToStaticMarkup } = await import('react-dom/server')
  const { StaticRouter } = await import('react-router-dom')
  const { MasVista } = await import('./Mas')
  const props = conChat === undefined ? { perfil: null, conCapacidad: false } : { perfil: null, conCapacidad: false, conChat }
  return renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, createElement(MasVista, props)))
}

describe('«Más» y el chat financiero', () => {
  it('construcción normal: no hay enlace al chat, ni siquiera pidiéndolo', async () => {
    const h = await mas('production', true)
    expect(h).not.toContain('Chat financiero')
    expect(h).not.toContain('href="/chat"')
  })

  it('construcción de prueba con la capacidad: hay enlace al chat', async () => {
    const h = await mas('prueba', true)
    expect(h).toContain('Chat financiero')
    expect(h).toContain('href="/chat"')
  })

  it('construcción de prueba sin la capacidad (o sin indicarla): no hay enlace', async () => {
    for (const conChat of [false, undefined]) {
      const h = await mas('prueba', conChat)
      expect(h, String(conChat)).not.toContain('href="/chat"')
    }
  })
})
