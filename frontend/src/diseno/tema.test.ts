import { describe, expect, it } from 'vitest'
import { aplicarTema, CLAVE_TEMA, guardarTema, leerTema, normalizarTema, type Almacen } from './tema'

const almacen = (inicial: Record<string, string> = {}): Almacen & { datos: Record<string, string> } => ({
  datos: { ...inicial },
  getItem(k) {
    return this.datos[k] ?? null
  },
  setItem(k, v) {
    this.datos[k] = v
  },
})
const roto: Almacen = {
  getItem() {
    throw new Error('sin acceso')
  },
  setItem() {
    throw new Error('sin acceso')
  },
}
function raizFalsa() {
  const atributos: Record<string, string> = {}
  const meta: Record<string, string> = {}
  return {
    atributos,
    meta,
    documentElement: {
      setAttribute: (n: string, v: string) => void (atributos[n] = v),
      removeAttribute: (n: string) => void delete atributos[n],
    },
    querySelector: () => ({ setAttribute: (n: string, v: string) => void (meta[n] = v) }),
  }
}

describe('tema: elección y almacenamiento', () => {
  it('solo reconoce claro y oscuro; todo lo demás es «sistema»', () => {
    expect(normalizarTema('claro')).toBe('claro')
    expect(normalizarTema('oscuro')).toBe('oscuro')
    for (const raro of ['sistema', '', 'OSCURO', 'negro', null, undefined, 3, {}]) expect(normalizarTema(raro)).toBe('sistema')
  })

  it('la elección guardada se lee de vuelta', () => {
    const a = almacen()
    expect(leerTema(a)).toBe('sistema')
    expect(guardarTema('oscuro', a)).toBe(true)
    expect(a.datos[CLAVE_TEMA]).toBe('oscuro')
    expect(leerTema(a)).toBe('oscuro')
    guardarTema('claro', a)
    expect(leerTema(a)).toBe('claro')
  })

  it('un valor guardado corrupto se trata como «sistema»', () => {
    expect(leerTema(almacen({ [CLAVE_TEMA]: '{"x":1}' }))).toBe('sistema')
  })

  it('sin almacenamiento (o con uno que falla) nada se rompe: no guarda, y sigue al sistema', () => {
    expect(guardarTema('oscuro', null)).toBe(false)
    expect(guardarTema('oscuro', roto)).toBe(false)
    expect(leerTema(null)).toBe('sistema')
    expect(leerTema(roto)).toBe('sistema')
  })

  it('no guarda nada más que la palabra elegida', () => {
    const a = almacen()
    guardarTema('oscuro', a)
    expect(Object.keys(a.datos)).toEqual([CLAVE_TEMA])
  })
})

describe('tema: aplicación al documento', () => {
  it('«oscuro» y «claro» fuerzan el atributo y «sistema» lo quita', () => {
    const d = raizFalsa()
    aplicarTema('oscuro', d, false)
    expect(d.atributos['data-tema']).toBe('oscuro')
    aplicarTema('claro', d, true)
    expect(d.atributos['data-tema']).toBe('claro')
    aplicarTema('sistema', d, false)
    expect(d.atributos['data-tema']).toBeUndefined()
  })

  it('el color de la barra del sistema sigue al tema efectivo', () => {
    const d = raizFalsa()
    aplicarTema('oscuro', d, false)
    expect(d.meta.content).toBe('#17211f')
    aplicarTema('claro', d, true)
    expect(d.meta.content).toBe('#ffffff')
    aplicarTema('sistema', d, true)
    expect(d.meta.content).toBe('#17211f')
    aplicarTema('sistema', d, false)
    expect(d.meta.content).toBe('#ffffff')
  })

  it('sin documento no hace nada', () => {
    expect(() => aplicarTema('oscuro', null)).not.toThrow()
  })
})
