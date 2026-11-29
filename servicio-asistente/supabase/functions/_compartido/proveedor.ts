// Interfaz del proveedor de modelo. Hoy Gemini (gemini.ts); Claude despues, sin tocar el resto. El proveedor recibe SOLO la pregunta ya enmascarada
// (con marcadores {IMPORTE_n}) y devuelve lo que el modelo propuso, sin validar: la validacion es del servicio (propuesta.ts).

/** Una llamada fallida cuenta en la cuota de 5 fallos: error del proveedor, tiempo agotado o respuesta invalida. */
export type TipoDeFallo = 'PROVEEDOR' | 'TIEMPO_AGOTADO' | 'RESPUESTA_INVALIDA'

/** Error de un proveedor. El mensaje es SOLO el codigo fijo: nunca lleva texto de la pregunta, de la respuesta ni claves. */
export class ErrorDeProveedor extends Error {
  readonly tipo: TipoDeFallo

  constructor(tipo: TipoDeFallo) {
    super(tipo)
    this.name = 'ErrorDeProveedor'
    this.tipo = tipo
  }
}

export interface ProveedorDeModelo {
  /** Lo que propone el modelo (sin validar). Lanza `ErrorDeProveedor` si falla, se agota el tiempo o la respuesta no se puede leer. */
  proponer(preguntaEnmascarada: string): Promise<unknown>
}
