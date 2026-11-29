// Adaptador de Gemini (API generateContent, REST). `fetch` y la clave se INYECTAN: en las pruebas son falsos; en la funcion, el entorno real.
//
//  - La clave viaja en la cabecera `x-goog-api-key`, nunca en la URL ni en el cuerpo (para que no quede en registros de direcciones).
//  - El modelo NO esta fijado aqui: se pasa por configuracion (decision del usuario: se elige uno economico en la 3b con la tabla vigente).
//  - Tiempo limite de 10 s; salida corta; razonamiento limitado por configuracion. El control de razonamiento depende de la familia del modelo
//    (en unas es `thinkingBudget`, en otras `thinkingLevel`), por eso se recibe como objeto y se coloca en `generationConfig.thinkingConfig`.
//  - Los errores llevan SOLO un codigo fijo: nunca el cuerpo de la respuesta (podria repetir la pregunta), ni la clave.

import { ESQUEMA_DE_SALIDA, INSTRUCCIONES } from './prompt.ts'
import { ErrorDeProveedor } from './proveedor.ts'
import type { ProveedorDeModelo } from './proveedor.ts'

export const TIEMPO_LIMITE_MS = 10_000
export const MAXIMO_DE_TOKENS_DE_SALIDA = 256
/** La URL oficial de la API. Es la UNICA que se usa si la configuracion no dice otra cosa. */
export const URL_BASE_OFICIAL = 'https://generativelanguage.googleapis.com/v1beta/models'

/** Hosts locales permitidos para las pruebas con un Gemini falso (el contenedor de la funcion alcanza el equipo con `host.docker.internal`). */
const HOSTS_LOCALES = new Set(['localhost', '127.0.0.1', 'host.docker.internal'])

/**
 * Valida una URL base de configuracion. Solo se acepta la oficial o una de un host LOCAL (para el Gemini falso de las pruebas): una configuracion
 * equivocada no puede mandar la clave ni las preguntas a un servidor ajeno. Sin credenciales, parametros ni fragmento en la URL.
 * Los mensajes de error son fijos y no repiten la URL.
 */
export function validarUrlBase(url: string): string {
  let u: URL
  try {
    u = new URL(url)
  } catch {
    throw new Error('URL base no valida')
  }
  if (u.username || u.password || u.search || u.hash) throw new Error('URL base no permitida')
  const normalizada = `${u.origin}${u.pathname.replace(/\/+$/, '')}`
  if (normalizada === URL_BASE_OFICIAL) return normalizada
  if ((u.protocol === 'http:' || u.protocol === 'https:') && HOSTS_LOCALES.has(u.hostname)) return normalizada
  throw new Error('URL base no permitida: solo la oficial o un host local')
}

/** Lo minimo que se usa de `fetch` y de su respuesta (compatible con el `fetch` real). */
export type FetchGemini = (
  url: string,
  init: { method: string; headers: Record<string, string>; body: string; signal: AbortSignal },
) => Promise<{ ok: boolean; status: number; text(): Promise<string> }>

export interface OpcionesGemini {
  clave: string
  modelo: string
  /** Contenido de `generationConfig.thinkingConfig`, p. ej. `{ thinkingBudget: 0 }` o `{ thinkingLevel: 'LOW' }`. */
  razonamiento: Record<string, unknown>
  fetch: FetchGemini
  tiempoMs?: number
  /** Solo desde configuracion; por omision, la oficial. Ver `validarUrlBase`. */
  urlBase?: string
}

export class ProveedorGemini implements ProveedorDeModelo {
  private readonly clave: string
  private readonly modelo: string
  private readonly razonamiento: Record<string, unknown>
  private readonly fetch: FetchGemini
  private readonly tiempoMs: number
  private readonly urlBase: string

  constructor(o: OpcionesGemini) {
    this.urlBase = validarUrlBase(o.urlBase ?? URL_BASE_OFICIAL)
    if (typeof o.clave !== 'string' || o.clave.length === 0) throw new Error('falta la clave')
    if (typeof o.modelo !== 'string' || !/^[a-z0-9][a-z0-9.\-]{0,63}$/.test(o.modelo)) throw new Error('modelo no valido')
    this.clave = o.clave
    this.modelo = o.modelo
    this.razonamiento = o.razonamiento
    this.fetch = o.fetch
    this.tiempoMs = o.tiempoMs ?? TIEMPO_LIMITE_MS
  }

  async proponer(preguntaEnmascarada: string): Promise<unknown> {
    const control = new AbortController()
    const temporizador = setTimeout(() => control.abort(), this.tiempoMs)
    try {
      let texto: string
      try {
        const respuesta = await this.fetch(`${this.urlBase}/${this.modelo}:generateContent`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'x-goog-api-key': this.clave },
          body: JSON.stringify(this.cuerpo(preguntaEnmascarada)),
          signal: control.signal,
        })
        if (!respuesta.ok) throw new ErrorDeProveedor('PROVEEDOR')
        texto = await respuesta.text()
      } catch (e) {
        if (e instanceof ErrorDeProveedor) throw e
        throw new ErrorDeProveedor(control.signal.aborted ? 'TIEMPO_AGOTADO' : 'PROVEEDOR')
      }
      return this.leer(texto)
    } finally {
      clearTimeout(temporizador)
    }
  }

  private cuerpo(pregunta: string) {
    return {
      systemInstruction: { parts: [{ text: INSTRUCCIONES }] },
      contents: [{ role: 'user', parts: [{ text: pregunta }] }],
      generationConfig: {
        temperature: 0,
        maxOutputTokens: MAXIMO_DE_TOKENS_DE_SALIDA,
        responseMimeType: 'application/json',
        responseSchema: ESQUEMA_DE_SALIDA,
        thinkingConfig: this.razonamiento,
      },
    }
  }

  /** El JSON que propuso el modelo, o `RESPUESTA_INVALIDA`. Una respuesta bloqueada o cortada tambien lo es. */
  private leer(texto: string): unknown {
    let externo: any
    try {
      externo = JSON.parse(texto)
    } catch {
      throw new ErrorDeProveedor('RESPUESTA_INVALIDA')
    }
    if (externo?.promptFeedback?.blockReason) throw new ErrorDeProveedor('RESPUESTA_INVALIDA')
    const candidato = externo?.candidates?.[0]
    if (!candidato || (candidato.finishReason !== undefined && candidato.finishReason !== 'STOP')) throw new ErrorDeProveedor('RESPUESTA_INVALIDA')
    const partes = candidato.content?.parts
    const parte = Array.isArray(partes) ? partes.find((p: any) => typeof p?.text === 'string' && p.thought !== true) : undefined
    if (!parte) throw new ErrorDeProveedor('RESPUESTA_INVALIDA')
    try {
      return JSON.parse(parte.text)
    } catch {
      throw new ErrorDeProveedor('RESPUESTA_INVALIDA')
    }
  }
}
