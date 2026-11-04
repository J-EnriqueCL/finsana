import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, api, obtenerCsrf, olvidarCsrf, registrarAlPerderSesion } from './http'

// NO EJECUTADAS todavía: en la máquina de desarrollo no hay Node (ver docs/ESTADO.md, sección 5d).

function json(estado: number, cuerpo?: unknown): Response {
  return new Response(cuerpo === undefined ? null : JSON.stringify(cuerpo), {
    status: estado,
    headers: { 'Content-Type': 'application/json' },
  })
}
const csrf = (token: string) => json(200, { headerName: 'X-XSRF-TOKEN', token })
const csrfInvalido = () => json(403, { codigo: 'CSRF_INVALIDO', mensaje: 'x', detalles: [] })

describe('cliente HTTP', () => {
  const fetchMock = vi.fn<(url: string, init?: RequestInit) => Promise<Response>>()

  beforeEach(() => {
    fetchMock.mockReset()
    vi.stubGlobal('fetch', fetchMock)
    olvidarCsrf()
    registrarAlPerderSesion(null)
  })
  afterEach(() => vi.unstubAllGlobals())

  const cabecera = (llamada: number) =>
    (fetchMock.mock.calls[llamada][1]?.headers as Record<string, string>)['X-XSRF-TOKEN']

  it('una lectura no pide ni envía token CSRF', async () => {
    fetchMock.mockResolvedValueOnce(json(200, { ok: true }))
    await api('GET', '/contexto')
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(cabecera(0)).toBeUndefined()
  })

  it('una escritura pide el token una vez y lo envía en la cabecera', async () => {
    fetchMock.mockResolvedValueOnce(csrf('t1')).mockResolvedValueOnce(json(201, { id: 1 })).mockResolvedValueOnce(json(201, { id: 2 }))
    await api('POST', '/movimientos', { cuerpo: { a: 1 } })
    await api('POST', '/movimientos', { cuerpo: { a: 2 } })
    expect(fetchMock).toHaveBeenCalledTimes(3) // 1 token + 2 escrituras
    expect(cabecera(1)).toBe('t1')
    expect(cabecera(2)).toBe('t1')
  })

  it('ante 403 CSRF_INVALIDO pide un token nuevo y repite la petición una sola vez', async () => {
    fetchMock
      .mockResolvedValueOnce(csrf('viejo'))
      .mockResolvedValueOnce(csrfInvalido())
      .mockResolvedValueOnce(csrf('nuevo'))
      .mockResolvedValueOnce(json(201, { id: 9 }))
    const r = await api<{ id: number }>('POST', '/movimientos', { cuerpo: { a: 1 } })
    expect(r.id).toBe(9)
    expect(cabecera(1)).toBe('viejo')
    expect(cabecera(3)).toBe('nuevo')
  })

  it('no reintenta una segunda vez si el 403 CSRF_INVALIDO se repite', async () => {
    fetchMock
      .mockResolvedValueOnce(csrf('a'))
      .mockResolvedValueOnce(csrfInvalido())
      .mockResolvedValueOnce(csrf('b'))
      .mockResolvedValueOnce(csrfInvalido())
    await expect(api('POST', '/movimientos', { cuerpo: {} })).rejects.toMatchObject({ estado: 403, codigo: 'CSRF_INVALIDO' })
    expect(fetchMock).toHaveBeenCalledTimes(4)
  })

  it('no reintenta otros errores, incluidos otros 403', async () => {
    fetchMock
      .mockResolvedValueOnce(csrf('a'))
      .mockResolvedValueOnce(json(403, { codigo: 'REGISTRO_DESHABILITADO', mensaje: 'cerrado', detalles: [] }))
    await expect(api('POST', '/auth/registro', { cuerpo: {} })).rejects.toMatchObject({ codigo: 'REGISTRO_DESHABILITADO' })
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('un error de red no se reintenta', async () => {
    fetchMock.mockResolvedValueOnce(csrf('a')).mockRejectedValueOnce(new TypeError('fallo'))
    await expect(api('POST', '/movimientos', { cuerpo: {} })).rejects.toMatchObject({ estado: 0, codigo: 'RED' })
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('un 401 NO_AUTENTICADO avisa de la pérdida de sesión', async () => {
    const aviso = vi.fn()
    registrarAlPerderSesion(aviso)
    fetchMock.mockResolvedValueOnce(json(401, { codigo: 'NO_AUTENTICADO', mensaje: 'x', detalles: [] }))
    await expect(api('GET', '/movimientos')).rejects.toBeInstanceOf(ApiError)
    expect(aviso).toHaveBeenCalledTimes(1)
  })

  it('un 204 devuelve undefined y los parámetros vacíos no viajan', async () => {
    fetchMock.mockResolvedValueOnce(csrf('a')).mockResolvedValueOnce(new Response(null, { status: 204 }))
    await expect(api('DELETE', '/movimientos/1')).resolves.toBeUndefined()
    fetchMock.mockResolvedValueOnce(json(200, {}))
    await api('GET', '/movimientos', { params: { mes: '2026-10', tipo: '', categoria: undefined, pagina: 0 } })
    expect(fetchMock.mock.calls[2][0]).toBe('/api/v1/movimientos?mes=2026-10&pagina=0')
  })

  it('obtenerCsrf guarda el token y usa el nombre de cabecera que indica el servidor', async () => {
    fetchMock.mockResolvedValueOnce(json(200, { headerName: 'X-XSRF-TOKEN', token: 'tt' })).mockResolvedValueOnce(json(200, {}))
    await obtenerCsrf()
    await api('PUT', '/x', { cuerpo: {} })
    expect(cabecera(1)).toBe('tt')
  })
})
