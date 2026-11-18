// Identificadores del servicio de derechos. Funciones puras (solo WebCrypto: funcionan igual en Deno y en Node).
//
// CONTRATO con la app (la variante comercial calcula lo mismo): identificador ofuscado = SHA-256 en hexadecimal (64 caracteres) de
// "finsana-derecho-v1:" + UID de la cuenta de Supabase. Es lo que la app pasa a Google Play como identificador ofuscado de la cuenta. El SERVICIO lo
// deriva de la sesion de Supabase que recibe y NUNCA confia en un identificador que envie el cliente.

export const ETIQUETA_CUENTA = 'finsana-derecho-v1'
export const ETIQUETA_COMPRA = 'finsana-compra-v1'

const UID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/

export function uidValido(uid: unknown): uid is string {
  return typeof uid === 'string' && UID.test(uid)
}

async function sha256Hex(texto: string): Promise<string> {
  const bytes = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(texto)))
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

/** Identificador ofuscado de la cuenta (64 caracteres hexadecimales). Rechaza lo que no sea un UID canonico: nunca se ofusca un correo. */
export async function idOfuscado(uid: string): Promise<string> {
  if (!uidValido(uid)) throw new Error('UID no valido')
  return sha256Hex(`${ETIQUETA_CUENTA}:${uid}`)
}

/** Huella del token de compra (64 hexadecimales). El token nunca se guarda: solo esta huella, que impone «una compra, una cuenta». */
export async function huellaDeToken(token: string): Promise<string> {
  if (typeof token !== 'string' || token.length < 10 || token.length > 4096) throw new Error('token de compra no valido')
  return sha256Hex(`${ETIQUETA_COMPRA}:${token}`)
}
