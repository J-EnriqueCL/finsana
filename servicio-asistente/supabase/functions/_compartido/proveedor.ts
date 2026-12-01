// Interfaz del proveedor de modelo. Hoy Gemini (gemini.ts); Claude despues, sin tocar el resto. El proveedor recibe SOLO la pregunta ya enmascarada
// (con marcadores {IMPORTE_n}) y devuelve lo que el modelo propuso, sin validar: la validacion es del servicio (propuesta.ts).

/**
 * Una llamada fallida: error del proveedor, tiempo agotado o respuesta invalida CUENTAN en la cuota de 5 fallos de la persona.
 * `LIMITE_PROVEEDOR` (el proveedor dijo 429: limite de peticiones de la CLAVE compartida) NO cuenta contra la persona: se le devuelve la consulta.
 */
export type TipoDeFallo = 'PROVEEDOR' | 'TIEMPO_AGOTADO' | 'RESPUESTA_INVALIDA' | 'LIMITE_PROVEEDOR'

/**
 * Error de un proveedor. El mensaje es SOLO el codigo fijo: nunca lleva texto de la pregunta, de la respuesta ni claves.
 * `estadoHttp` es, si lo hay, SOLO el numero de estado HTTP del proveedor (100 a 599): nunca el cuerpo de su respuesta.
 */
export class ErrorDeProveedor extends Error {
  readonly tipo: TipoDeFallo
  readonly estadoHttp: number | null

  constructor(tipo: TipoDeFallo, estadoHttp: number | null = null) {
    super(tipo)
    this.name = 'ErrorDeProveedor'
    this.tipo = tipo
    this.estadoHttp = Number.isInteger(estadoHttp) && (estadoHttp as number) >= 100 && (estadoHttp as number) <= 599 ? estadoHttp : null
  }
}

/** Tokens que el proveedor dice haber contado en UNA consulta (solo numeros; para medir el costo). */
export interface UsoDeTokens {
  entrada: number
  salida: number
  razonamiento: number
  total: number
}

export interface OpcionesDeConsulta {
  /** Solo para experimentos: nombre de una variante del prompt. Una desconocida se ignora. */
  variante?: string
}

export interface RespuestaDelProveedor {
  /** Lo que propuso el modelo, sin validar. */
  propuesta: unknown
  /** `null` si el proveedor no informo del uso. */
  uso: UsoDeTokens | null
}

export interface ProveedorDeModelo {
  /** Lo que propone el modelo (sin validar). Lanza `ErrorDeProveedor` si falla, se agota el tiempo o la respuesta no se puede leer. */
  proponer(preguntaEnmascarada: string, opciones?: OpcionesDeConsulta): Promise<RespuestaDelProveedor>
}
