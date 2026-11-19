import { afterEach, describe, expect, it, vi } from 'vitest'
import { guardarTema, iniciarTema, leerTema, puenteApariencia, temaInicialNativo, type PuenteApariencia } from './tema'

/** El canal nativo de apariencia (app Android): una palabra, sin almacenamiento del navegador. */
function ventana(extra: Record<string, unknown> = {}) {
  const enviados: string[] = []
  const puente: PuenteApariencia = { postMessage: (m) => void enviados.push(m), onmessage: null }
  const w = { finsanaApariencia: puente, dispatchEvent: () => true, matchMedia: () => ({ matches: false }), ...extra }
  vi.stubGlobal('window', w)
  return { enviados, puente, w }
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('tema con el canal nativo de la app Android', () => {
  it('sin canal ni valor inicial, nada cambia', () => {
    vi.stubGlobal('window', {})
    expect(puenteApariencia()).toBeNull()
    expect(temaInicialNativo()).toBeNull()
    expect(leerTema(null)).toBe('sistema')
    expect(guardarTema('oscuro')).toBe(false)
  })

  it('la palabra inicial de la app manda sobre cualquier otro almacén y solo vale una de las tres', () => {
    ventana({ finsanaTemaInicial: 'oscuro' })
    expect(temaInicialNativo()).toBe('oscuro')
    expect(leerTema()).toBe('oscuro')
    for (const raro of ['OSCURO', 'negro', '', 3, null, {}, 'oscuro;alert(1)']) {
      vi.stubGlobal('window', { finsanaTemaInicial: raro })
      expect(temaInicialNativo()).toBeNull()
      expect(leerTema()).toBe('sistema')
    }
  })

  it('guardar manda a la app SOLO la palabra elegida', () => {
    const { enviados } = ventana()
    expect(guardarTema('oscuro')).toBe(true)
    expect(guardarTema('claro')).toBe(true)
    expect(guardarTema('sistema')).toBe(true)
    expect(enviados).toEqual(['oscuro', 'claro', 'sistema'])
  })

  it('con un almacén explícito (PWA) no usa el canal', () => {
    const { enviados } = ventana()
    const datos: Record<string, string> = {}
    expect(guardarTema('oscuro', { getItem: (k) => datos[k] ?? null, setItem: (k, v) => void (datos[k] = v) })).toBe(true)
    expect(enviados).toEqual([])
  })

  it('un canal que falla no rompe la interfaz: se informa que no se guardó', () => {
    ventana({
      finsanaApariencia: {
        postMessage() {
          throw new Error('canal cerrado')
        },
        onmessage: null,
      },
    })
    expect(guardarTema('oscuro')).toBe(false)
  })

  it('al arrancar con la palabra inicial de la app no hace falta pedirla', () => {
    const { enviados } = ventana({ finsanaTemaInicial: 'claro' })
    iniciarTema()
    expect(enviados).toEqual([])
  })

  it('al arrancar sin palabra inicial (WebView sin script) la pide con «leer» y aplica la respuesta', () => {
    const { enviados, puente } = ventana()
    expect(iniciarTema()).toBe('sistema')
    expect(enviados).toEqual(['leer'])
    expect(() => puente.onmessage?.({ data: 'oscuro' })).not.toThrow()
    // una respuesta inválida se ignora
    expect(() => puente.onmessage?.({ data: { x: 1 } })).not.toThrow()
    expect(() => puente.onmessage?.({ data: 'negro' })).not.toThrow()
  })
})
