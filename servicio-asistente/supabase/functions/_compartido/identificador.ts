// Identificador del asistente. Funciones puras (solo WebCrypto: funcionan igual en Deno y en Node).
//
// El identificador ofuscado = SHA-256 en hexadecimal (64 caracteres) de "finsana-asistente-v1:" + UID de la cuenta de Supabase. La ETIQUETA es distinta de la
// del servicio de derechos a proposito: las dos tablas no se pueden cruzar por identificador. El UID lo toma el servicio de la sesion de Supabase; nunca
// confia en un identificador que envie el cliente.

export const ETIQUETA_CUENTA = 'finsana-asistente-v1'

const UID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/

export function uidValido(uid: unknown): uid is string {
  return typeof uid === 'string' && UID.test(uid)
}

async function sha256Hex(texto: string): Promise<string> {
  const bytes = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(texto)))
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

/** Identificador ofuscado de la cuenta (64 hexadecimales). Rechaza lo que no sea un UID canonico: nunca se ofusca un correo. */
export async function idOfuscado(uid: string): Promise<string> {
  if (!uidValido(uid)) throw new Error('UID no valido')
  return sha256Hex(`${ETIQUETA_CUENTA}:${uid}`)
}
