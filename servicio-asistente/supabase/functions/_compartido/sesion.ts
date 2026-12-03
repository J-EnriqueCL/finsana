// Validacion de la sesion de Supabase de la persona SIN supabase-js: una llamada `fetch` al endpoint de usuario de GoTrue (`/auth/v1/user`). TypeScript puro:
// `fetch` se INYECTA, asi se prueba entero en Node.
//
// REGLA: de la respuesta se toma SOLO el `id` del usuario. El correo viaja dentro de la respuesta (es un dato interno de Supabase); este servicio nunca lo lee,
// ni lo registra, ni lo copia: por eso solo se accede a `.id`.
//
// Sin sesion valida (cabecera ausente o mal formada, o GoTrue la rechaza) devuelve `null` (el manejador responde 401). Si GoTrue no responde bien (caida, tiempo
// agotado, 5xx), LANZA un error de codigo fijo (el manejador responde 500): una caida de infraestructura no es una sesion invalida.
//
// NO COMPROBADO contra una pila real: las cabeceras exactas que exige `/auth/v1/user` y que estados devuelve ante un JWT invalido (se observara al probar).

import { uidValido } from './identificador.ts'

export const TIEMPO_LIMITE_SESION_MS = 5000

/** Lo minimo que se usa de `fetch` y de su respuesta (compatible con el `fetch` real). */
export type FetchSesion = (
  url: string,
  init: { method: string; headers: Record<string, string>; signal: AbortSignal },
) => Promise<{ ok: boolean; status: number; json(): Promise<unknown> }>

export interface OpcionesSesion {
  /** `SUPABASE_URL` (inyectada por la plataforma). */
  urlBase: string
  /** Clave de API publica (anon): GoTrue la pide en la cabecera `apikey`. NO es la clave de servidor. */
  claveApi: string
  fetch: FetchSesion
  tiempoMs?: number
}

/** Solo los caracteres de un JWT (base64url y puntos), con tope de longitud. */
const BEARER = /^Bearer ([A-Za-z0-9._~+/-]{1,4096}=*)$/

/** Estados con los que GoTrue dice «esta sesion no vale». Cualquier otro estado de error es un fallo de infraestructura. */
const SESION_RECHAZADA = new Set([400, 401, 403, 404])

/** El UID de la sesion `Authorization: Bearer <jwt>`, o `null` si no es valida. Lanza `SESION_NO_DISPONIBLE` si GoTrue no responde bien. */
export async function uidDeLaSesion(req: Request, o: OpcionesSesion): Promise<string | null> {
  const m = BEARER.exec(req.headers.get('Authorization') ?? '')
  if (!m) return null

  const control = new AbortController()
  const temporizador = setTimeout(() => control.abort(), o.tiempoMs ?? TIEMPO_LIMITE_SESION_MS)
  try {
    let r
    try {
      r = await o.fetch(`${o.urlBase.replace(/\/+$/, '')}/auth/v1/user`, {
        method: 'GET',
        headers: { apikey: o.claveApi, Authorization: `Bearer ${m[1]}` },
        signal: control.signal,
      })
    } catch {
      throw new Error('SESION_NO_DISPONIBLE')
    }
    if (SESION_RECHAZADA.has(r.status)) return null
    if (!r.ok) throw new Error('SESION_NO_DISPONIBLE')
    let cuerpo: unknown
    try {
      cuerpo = await r.json()
    } catch {
      return null
    }
    const id = typeof cuerpo === 'object' && cuerpo !== null ? (cuerpo as { id?: unknown }).id : undefined
    return uidValido(id) ? id : null
  } finally {
    clearTimeout(temporizador)
  }
}
