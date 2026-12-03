import type { CsrfRespuesta, ErrorApi, DetalleError } from './tipos'
import { puenteNativo, solicitarNativo } from './transporte'

/**
 * Cliente HTTP de la API (mismo origen, cookie de sesión HttpOnly). Reglas (docs/seguridad.md, sección 5):
 * - el token CSRF vive SOLO en memoria (variable del módulo); nunca en localStorage, sessionStorage ni URLs;
 * - toda escritura (POST, PUT, PATCH, DELETE) lleva `X-XSRF-TOKEN`;
 * - ante `403` con `codigo = CSRF_INVALIDO` (rechazo del filtro, antes de ejecutar nada) se pide un token nuevo y se repite
 *   la MISMA petición como máximo UNA vez;
 * - errores de red, timeouts y cualquier otra respuesta NO se reintentan automáticamente (no se sabe si la escritura se aplicó).
 */

export const BASE = '/api/v1'
const TIMEOUT_MS = 20_000

export class ApiError extends Error {
  constructor(
    public readonly estado: number,
    public readonly codigo: string,
    mensaje: string,
    public readonly detalles: DetalleError[] = [],
  ) {
    super(mensaje)
    this.name = 'ApiError'
  }
}

export const CODIGO_RED = 'RED'
export const CODIGO_TIMEOUT = 'TIMEOUT'

let tokenCsrf: string | null = null
let nombreCabeceraCsrf = 'X-XSRF-TOKEN'
let alPerderSesion: (() => void) | null = null

/** Registra qué hacer cuando una petición protegida recibe 401 (sesión expirada o cerrada). */
export function registrarAlPerderSesion(fn: (() => void) | null) {
  alPerderSesion = fn
}

export function olvidarCsrf() {
  tokenCsrf = null
}

/** `GET /auth/csrf`. Debe llamarse al iniciar y después de un login o logout correctos (el token cambia). */
export async function obtenerCsrf(): Promise<string> {
  const r = await enviar('GET', `${BASE}/auth/csrf`, undefined, null)
  if (!r.ok) throw await aError(r)
  const cuerpo = (await leerCuerpo(r)) as CsrfRespuesta
  tokenCsrf = cuerpo.token
  nombreCabeceraCsrf = cuerpo.headerName || nombreCabeceraCsrf
  return cuerpo.token
}

type Metodo = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'

export interface Opciones {
  cuerpo?: unknown
  params?: Record<string, string | number | boolean | undefined | null>
}

function construirUrl(ruta: string, params?: Opciones['params']): string {
  const url = ruta.startsWith('/') ? `${BASE}${ruta}` : `${BASE}/${ruta}`
  if (!params) return url
  const q = new URLSearchParams()
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') q.set(k, String(v))
  }
  const s = q.toString()
  return s ? `${url}?${s}` : url
}

async function enviar(metodo: Metodo, url: string, cuerpo: unknown, csrf: string | null): Promise<Response> {
  const cabeceras: Record<string, string> = { Accept: 'application/json' }
  if (cuerpo !== undefined) cabeceras['Content-Type'] = 'application/json'
  if (csrf) cabeceras[nombreCabeceraCsrf] = csrf

  const control = new AbortController()
  const temporizador = setTimeout(() => control.abort(), TIMEOUT_MS)
  // En la app Android la petición viaja por el puente nativo (sin servidor); en el navegador, por fetch.
  const nativo = puenteNativo()
  try {
    if (nativo) {
      return await solicitarNativo(nativo, metodo, url, cuerpo === undefined ? undefined : JSON.stringify(cuerpo), control.signal)
    }
    return await fetch(url, {
      method: metodo,
      headers: cabeceras,
      body: cuerpo === undefined ? undefined : JSON.stringify(cuerpo),
      credentials: 'same-origin',
      cache: 'no-store',
      redirect: 'error',
      signal: control.signal,
    })
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') {
      throw new ApiError(0, CODIGO_TIMEOUT, 'La solicitud tardó demasiado. No se sabe si se aplicó; revisa antes de repetir.')
    }
    throw new ApiError(0, CODIGO_RED, nativo ? 'No se pudo comunicar con la aplicación.' : 'No hay conexión con el servidor.')
  } finally {
    clearTimeout(temporizador)
  }
}

async function leerCuerpo(r: Response): Promise<unknown> {
  if (r.status === 204) return undefined
  const texto = await r.text()
  if (!texto) return undefined
  try {
    return JSON.parse(texto)
  } catch {
    return undefined
  }
}

async function aError(r: Response): Promise<ApiError> {
  const cuerpo = (await leerCuerpo(r)) as Partial<ErrorApi> | undefined
  return new ApiError(
    r.status,
    cuerpo?.codigo ?? `HTTP_${r.status}`,
    cuerpo?.mensaje ?? 'Ocurrió un error inesperado.',
    cuerpo?.detalles ?? [],
  )
}

export async function api<T = void>(metodo: Metodo, ruta: string, opciones: Opciones = {}): Promise<T> {
  const url = construirUrl(ruta, opciones.params)
  const escritura = metodo !== 'GET'
  let reintentado = false

  for (;;) {
    if (escritura && !tokenCsrf) await obtenerCsrf()
    const r = await enviar(metodo, url, opciones.cuerpo, escritura ? tokenCsrf : null)
    if (r.ok) return (await leerCuerpo(r)) as T

    const error = await aError(r)
    if (escritura && !reintentado && r.status === 403 && error.codigo === 'CSRF_INVALIDO') {
      reintentado = true
      tokenCsrf = null // se pedirá uno nuevo en la siguiente vuelta; la petición se repite UNA sola vez
      continue
    }
    if (r.status === 401 && error.codigo === 'NO_AUTENTICADO') alPerderSesion?.()
    throw error
  }
}

export const get = <T>(ruta: string, params?: Opciones['params']) => api<T>('GET', ruta, { params })
export const post = <T = void>(ruta: string, cuerpo?: unknown) => api<T>('POST', ruta, { cuerpo })
export const put = <T = void>(ruta: string, cuerpo?: unknown) => api<T>('PUT', ruta, { cuerpo })
export const patch = <T = void>(ruta: string, cuerpo?: unknown) => api<T>('PATCH', ruta, { cuerpo })
export const del = (ruta: string) => api<void>('DELETE', ruta)
