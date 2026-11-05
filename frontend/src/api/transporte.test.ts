import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, CODIGO_TIMEOUT, api, olvidarCsrf } from './http'
import { esNativo, reiniciarTransporteNativo, solicitarNativo, type PuenteNativo } from './transporte'

/** Puente falso: guarda lo que se envía y permite responder cuando se quiera. */
function puenteFalso() {
  const enviados: Array<{ id: string; metodo: string; url: string; cuerpo: string | null }> = []
  const puente: PuenteNativo = {
    onmessage: null,
    postMessage(m) {
      enviados.push(JSON.parse(m))
    },
  }
  const responder = (id: string, estado: number, cuerpo: unknown) =>
    puente.onmessage?.({ data: JSON.stringify({ id, estado, cuerpo: cuerpo === null ? null : JSON.stringify(cuerpo) }) })
  return { puente, enviados, responder }
}

describe('transporte nativo', () => {
  beforeEach(() => {
    reiniciarTransporteNativo()
    olvidarCsrf()
  })
  afterEach(() => vi.unstubAllGlobals())

  it('fuera de la app no hay puente', () => {
    vi.stubGlobal('window', {})
    expect(esNativo()).toBe(false)
  })

  it('entrega la respuesta como un Response estándar', async () => {
    const { puente, enviados, responder } = puenteFalso()
    const p = solicitarNativo(puente, 'GET', '/api/v1/contexto', undefined)
    expect(enviados).toEqual([{ id: 'n1', metodo: 'GET', url: '/api/v1/contexto', cuerpo: null }])
    responder('n1', 200, { fechaNegocio: '2026-11-05' })
    const r = await p
    expect(r.status).toBe(200)
    expect(await r.json()).toEqual({ fechaNegocio: '2026-11-05' })
  })

  it('una respuesta 204 no lleva cuerpo', async () => {
    const { puente, responder } = puenteFalso()
    const p = solicitarNativo(puente, 'DELETE', '/api/v1/movimientos/1', undefined)
    responder('n1', 204, null)
    const r = await p
    expect(r.status).toBe(204)
    expect(await r.text()).toBe('')
  })

  it('correlaciona por identificador aunque las respuestas lleguen en otro orden', async () => {
    const { puente, responder } = puenteFalso()
    const a = solicitarNativo(puente, 'GET', '/api/v1/a', undefined)
    const b = solicitarNativo(puente, 'GET', '/api/v1/b', undefined)
    responder('n2', 200, { de: 'b' })
    responder('n1', 200, { de: 'a' })
    expect(await (await a).json()).toEqual({ de: 'a' })
    expect(await (await b).json()).toEqual({ de: 'b' })
  })

  it('abortar rechaza con AbortError y una respuesta tardía no deja nada pendiente ni falla', async () => {
    const { puente, responder } = puenteFalso()
    const control = new AbortController()
    const p = solicitarNativo(puente, 'GET', '/api/v1/lenta', undefined, control.signal)
    control.abort()
    await expect(p).rejects.toMatchObject({ name: 'AbortError' })
    expect(() => responder('n1', 200, { tarde: true })).not.toThrow()
  })

  it('una señal ya abortada rechaza sin enviar nada', async () => {
    const { puente, enviados } = puenteFalso()
    const control = new AbortController()
    control.abort()
    await expect(solicitarNativo(puente, 'GET', '/api/v1/x', undefined, control.signal)).rejects.toMatchObject({ name: 'AbortError' })
    expect(enviados).toHaveLength(0)
  })

  it('si el canal falla al enviar, la promesa se rechaza (no queda pendiente)', async () => {
    const puente: PuenteNativo = {
      onmessage: null,
      postMessage() {
        throw new Error('canal roto')
      },
    }
    await expect(solicitarNativo(puente, 'GET', '/api/v1/x', undefined)).rejects.toThrow('canal roto')
  })

  it('ignora mensajes que no son texto, no son JSON o no corresponden a ninguna solicitud', async () => {
    const { puente, responder } = puenteFalso()
    const p = solicitarNativo(puente, 'GET', '/api/v1/x', undefined)
    puente.onmessage?.({ data: 42 })
    puente.onmessage?.({ data: 'esto no es json' })
    responder('n999', 200, {})
    responder('n1', 200, { ok: true })
    expect(await (await p).json()).toEqual({ ok: true })
  })

  describe('integrado con api()', () => {
    it('una lectura usa el puente en lugar de fetch', async () => {
      const { puente, enviados, responder } = puenteFalso()
      const fetchMock = vi.fn()
      vi.stubGlobal('fetch', fetchMock)
      vi.stubGlobal('window', { finsanaNativo: puente })
      const p = api<{ ok: boolean }>('GET', '/contexto')
      await Promise.resolve()
      responder(enviados[0].id, 200, { ok: true })
      expect(await p).toEqual({ ok: true })
      expect(enviados[0]).toMatchObject({ metodo: 'GET', url: '/api/v1/contexto', cuerpo: null })
      expect(fetchMock).not.toHaveBeenCalled()
    })

    it('una escritura pide el token por el puente y envía el cuerpo como texto JSON', async () => {
      const { puente, enviados, responder } = puenteFalso()
      vi.stubGlobal('window', { finsanaNativo: puente })
      const p = api<{ id: number }>('POST', '/deudas', { cuerpo: { nombre: 'Tarjeta', saldoActual: '100.00' } })
      await Promise.resolve()
      expect(enviados[0]).toMatchObject({ metodo: 'GET', url: '/api/v1/auth/csrf' })
      responder(enviados[0].id, 200, { headerName: 'X-XSRF-TOKEN', token: 't' })
      await new Promise((r) => setTimeout(r, 0))
      expect(enviados[1]).toMatchObject({ metodo: 'POST', url: '/api/v1/deudas' })
      expect(JSON.parse(enviados[1].cuerpo as string)).toEqual({ nombre: 'Tarjeta', saldoActual: '100.00' })
      responder(enviados[1].id, 201, { id: 7 })
      expect(await p).toEqual({ id: 7 })
    })

    it('un error del lado nativo llega como ApiError con su código y detalles', async () => {
      const { puente, enviados, responder } = puenteFalso()
      vi.stubGlobal('window', { finsanaNativo: puente })
      const p = api('GET', '/movimientos/9')
      await Promise.resolve()
      responder(enviados[0].id, 404, { codigo: 'RECURSO_NO_ENCONTRADO', mensaje: 'no existe', detalles: [] })
      await expect(p).rejects.toMatchObject({ estado: 404, codigo: 'RECURSO_NO_ENCONTRADO' })
    })

    it('si el lado nativo no responde, el temporizador termina la petición con TIMEOUT', async () => {
      vi.useFakeTimers()
      try {
        const { puente } = puenteFalso()
        vi.stubGlobal('window', { finsanaNativo: puente })
        const p = api('GET', '/contexto')
        const comprobacion = expect(p).rejects.toMatchObject({ codigo: CODIGO_TIMEOUT })
        await vi.advanceTimersByTimeAsync(20_001)
        await comprobacion
        expect(await p.catch((e) => e)).toBeInstanceOf(ApiError)
      } finally {
        vi.useRealTimers()
      }
    })
  })
})
