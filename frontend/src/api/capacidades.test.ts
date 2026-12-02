import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { leerCapacidades, posponerPersonalizacion, tieneCapacidad } from './capacidades'
import { olvidarCsrf } from './http'

const poner = (valor: unknown) => vi.stubGlobal('window', { finsanaCapacidades: valor })

describe('tieneCapacidad(asistente): el chat financiero de la variante prueba', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('solo con personalizacion y asistente exactamente true', () => {
    poner({ personalizacion: true, asistente: true })
    expect(tieneCapacidad('asistente')).toBe(true)
  })

  it('sin objeto, sin window o con la lectura rota no hay capacidad (app personal, web)', () => {
    vi.stubGlobal('window', {})
    expect(tieneCapacidad('asistente')).toBe(false)
    vi.stubGlobal('window', undefined)
    expect(tieneCapacidad('asistente')).toBe(false)
    vi.stubGlobal('window', {
      get finsanaCapacidades() {
        throw new Error('no')
      },
    })
    expect(tieneCapacidad('asistente')).toBe(false)
  })

  it('texto, número, null, objetos o falta de personalización no la habilitan', () => {
    for (const raro of ['true', 1, null, {}, [], 'si', false]) {
      poner({ personalizacion: true, asistente: raro })
      expect(tieneCapacidad('asistente'), String(raro)).toBe(false)
    }
    poner({ personalizacion: false, asistente: true })
    expect(tieneCapacidad('asistente')).toBe(false)
    poner({ asistente: true })
    expect(tieneCapacidad('asistente')).toBe(false)
  })

  it('no se mezcla con las otras capacidades', () => {
    poner({ personalizacion: true, derechos: true, exportacion: true })
    expect(tieneCapacidad('asistente')).toBe(false)
    poner({ personalizacion: true, asistente: true })
    expect(tieneCapacidad('derechos')).toBe(false)
    expect(tieneCapacidad('exportacion')).toBe(false)
  })
})

describe('lector de capacidades', () => {
  afterEach(() => vi.unstubAllGlobals())

  it('sin objeto: no hay capacidad (app personal, web, navegador)', () => {
    vi.stubGlobal('window', {})
    expect(leerCapacidades()).toEqual({ personalizacion: false, personalizacionPospuesta: false })
  })

  it('sin window (entorno sin navegador) tampoco hay capacidad', () => {
    vi.stubGlobal('window', undefined)
    expect(leerCapacidades()).toEqual({ personalizacion: false, personalizacionPospuesta: false })
  })

  it('con la capacidad y sin posponer', () => {
    poner({ personalizacion: true, personalizacionPospuesta: false })
    expect(leerCapacidades()).toEqual({ personalizacion: true, personalizacionPospuesta: false })
  })

  it('con la capacidad y pospuesta', () => {
    poner({ personalizacion: true, personalizacionPospuesta: true })
    expect(leerCapacidades()).toEqual({ personalizacion: true, personalizacionPospuesta: true })
  })

  it('solo cuenta true: texto, número, null u objetos no habilitan nada', () => {
    for (const raro of ['true', 1, null, {}, [], 'si']) {
      poner({ personalizacion: raro, personalizacionPospuesta: true })
      expect(leerCapacidades()).toEqual({ personalizacion: false, personalizacionPospuesta: false })
    }
    poner({ personalizacion: true, personalizacionPospuesta: 'true' })
    expect(leerCapacidades()).toEqual({ personalizacion: true, personalizacionPospuesta: false })
    poner({ personalizacion: true })
    expect(leerCapacidades()).toEqual({ personalizacion: true, personalizacionPospuesta: false })
  })

  it('un valor que no es un objeto no habilita nada', () => {
    for (const raro of [true, 'x', 5, null, undefined]) {
      poner(raro)
      expect(leerCapacidades().personalizacion).toBe(false)
    }
  })

  it('lee el valor en cada llamada y devuelve un objeto congelado', () => {
    poner({ personalizacion: true, personalizacionPospuesta: false })
    const a = leerCapacidades()
    poner({ personalizacion: true, personalizacionPospuesta: true })
    expect(leerCapacidades().personalizacionPospuesta).toBe(true)
    expect(a.personalizacionPospuesta).toBe(false)
    expect(Object.isFrozen(a)).toBe(true)
    expect(Object.isFrozen(leerCapacidades())).toBe(true)
  })

  it('si leer la propiedad lanza, no hay capacidad', () => {
    vi.stubGlobal('window', {
      get finsanaCapacidades() {
        throw new Error('no')
      },
    })
    expect(leerCapacidades().personalizacion).toBe(false)
  })
})

describe('posponerPersonalizacion: PUT sin cuerpo y sin parámetros', () => {
  const fetchMock = vi.fn<(url: string, init?: RequestInit) => Promise<Response>>()
  beforeEach(() => {
    fetchMock.mockReset()
    vi.stubGlobal('fetch', fetchMock)
    olvidarCsrf()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('envía PUT a /api/v1/personalizacion/pospuesto sin cuerpo ni parámetros y acepta 204', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 't' }), { status: 200 }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    await expect(posponerPersonalizacion()).resolves.toBeUndefined()
    const [url, init] = fetchMock.mock.calls[1]
    expect(url).toBe('/api/v1/personalizacion/pospuesto')
    expect(url).not.toContain('?')
    expect(init?.method).toBe('PUT')
    expect(init?.body).toBeUndefined()
    expect((init?.headers as Record<string, string>)['Content-Type']).toBeUndefined()
  })
})
