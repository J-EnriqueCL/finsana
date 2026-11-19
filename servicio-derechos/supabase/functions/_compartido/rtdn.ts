// Receptor de notificaciones en tiempo real de Google Play (RTDN) por Pub/Sub PUSH: autenticidad (token OIDC), forma del mensaje y tipo.
// Funciones puras con WebCrypto; los certificados de Google se INYECTAN. Nada de esto lee ni guarda datos personales.

export type Certificados = () => Promise<{ keys: Array<Record<string, unknown>> }>

export interface OpcionesOidc {
  /** Audiencia configurada en la suscripcion push (por ejemplo la URL de la funcion). */
  audiencia: string
  /** Cuenta de servicio con la que Pub/Sub firma el token (configurada en la suscripcion push). */
  correoEsperado: string
  certificados: Certificados
  ahoraSegundos: number
}

export type ResultadoOidc = { ok: true } | { ok: false; motivo: string }

const decodificar = (s: string) => Uint8Array.from(atob(s.replaceAll('-', '+').replaceAll('_', '/').padEnd(Math.ceil(s.length / 4) * 4, '=')), (c) => c.charCodeAt(0))
const json = (s: string) => JSON.parse(new TextDecoder().decode(decodificar(s)))

/**
 * Valida el `Authorization: Bearer <JWT>` que Pub/Sub adjunta al empujar un mensaje: firma RS256 con una clave de los certificados de Google, `iss` de
 * Google, `aud` igual a la audiencia configurada, `email` igual a la cuenta de servicio esperada, `email_verified` verdadero y vigencia (`exp`/`iat`).
 * Cualquier fallo o excepcion es rechazo: la autenticidad nunca se supone.
 */
export async function verificarOidc(cabecera: string | null | undefined, o: OpcionesOidc): Promise<ResultadoOidc> {
  try {
    const partes = (cabecera ?? '').split(' ')
    if (partes.length !== 2 || partes[0] !== 'Bearer') return { ok: false, motivo: 'SIN_TOKEN' }
    const trozos = partes[1].split('.')
    if (trozos.length !== 3) return { ok: false, motivo: 'FORMATO' }
    const cab = json(trozos[0])
    const carga = json(trozos[1])
    if (cab.alg !== 'RS256') return { ok: false, motivo: 'ALGORITMO' }
    const jwks = await o.certificados()
    const jwk = jwks.keys.find((k) => k.kid === cab.kid && k.kty === 'RSA')
    if (!jwk) return { ok: false, motivo: 'CLAVE_DESCONOCIDA' }
    const clave = await crypto.subtle.importKey('jwk', jwk as JsonWebKey, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify'])
    const firmaValida = await crypto.subtle.verify('RSASSA-PKCS1-v1_5', clave, decodificar(trozos[2]), new TextEncoder().encode(`${trozos[0]}.${trozos[1]}`))
    if (!firmaValida) return { ok: false, motivo: 'FIRMA' }
    if (carga.iss !== 'https://accounts.google.com' && carga.iss !== 'accounts.google.com') return { ok: false, motivo: 'EMISOR' }
    if (carga.aud !== o.audiencia) return { ok: false, motivo: 'AUDIENCIA' }
    if (carga.email !== o.correoEsperado || carga.email_verified !== true) return { ok: false, motivo: 'CUENTA' }
    if (typeof carga.exp !== 'number' || carga.exp <= o.ahoraSegundos) return { ok: false, motivo: 'CADUCADO' }
    if (typeof carga.iat === 'number' && carga.iat > o.ahoraSegundos + 300) return { ok: false, motivo: 'DEL_FUTURO' }
    return { ok: true }
  } catch {
    return { ok: false, motivo: 'INVALIDO' }
  }
}

// ---------------------------------------------------------------------------------------------------------------------------- el mensaje

export type Notificacion =
  | { tipo: 'PRUEBA'; idMensaje: string }
  | { tipo: 'SUSCRIPCION'; idMensaje: string; token: string; notificacion: number }
  | { tipo: 'COMPRA'; idMensaje: string; token: string; producto: string; notificacion: number }
  | { tipo: 'ANULADA'; idMensaje: string; token: string; esSuscripcion: boolean; idDePedido: string | null }
  /** Contracargo pendiente de revision: SIN token de compra; trae el identificador ofuscado de la cuenta, el pedido y el token para responderle a Google. */
  | { tipo: 'REVISION'; idMensaje: string; idOfuscado: string; idDePedido: string; tokenDeRevision: string }
  | { tipo: 'IGNORADA'; idMensaje: string }

/** `refundReason` 7 = CHARGEBACK: el unico motivo que Google envia hoy a revision. */
export const MOTIVO_CONTRACARGO = 7

/** Un identificador de pedido de Google (por ejemplo `GPA.1234-5678-9012-34567`): solo letras, cifras y `.` `_` `-`, o nada. */
const pedido = (x: unknown): string | null => (typeof x === 'string' && /^[A-Za-z0-9._-]{1,100}$/.test(x) ? x : null)

export type ResultadoMensaje = { ok: true; notificacion: Notificacion } | { ok: false; motivo: string }

/**
 * Interpreta el cuerpo de Pub/Sub (`{message:{data(base64), messageId}, subscription}`). Rechaza un mensaje de OTRA aplicacion (`packageName`). Los tipos que
 * no afectan al derecho se ignoran con un acuse; la revision de un CONTRACARGO si afecta: suspende el derecho mientras dure (ver `aplicarNotificacion`). NUNCA se confia en el contenido del mensaje para conceder algo:
 * solo se extrae el token, y el estado se vuelve a consultar a Google.
 */
export function interpretarMensaje(cuerpo: unknown, paqueteEsperado: string): ResultadoMensaje {
  const m = (cuerpo as any)?.message
  const idMensaje = m?.messageId
  if (typeof idMensaje !== 'string' || idMensaje.length === 0 || idMensaje.length > 200 || typeof m?.data !== 'string') return { ok: false, motivo: 'FORMA' }
  let d: any
  try {
    d = json(m.data)
  } catch {
    return { ok: false, motivo: 'DATOS' }
  }
  // Estricto, tambien para la notificacion de prueba: un mensaje sin el paquete esperado no es de esta aplicacion.
  if (d?.packageName !== paqueteEsperado) return { ok: false, motivo: 'PAQUETE' }
  const token = (x: any) => (typeof x?.purchaseToken === 'string' && x.purchaseToken.length >= 10 ? (x.purchaseToken as string) : null)
  if (d.testNotification !== undefined) return { ok: true, notificacion: { tipo: 'PRUEBA', idMensaje } }
  if (d.subscriptionNotification) {
    const t = token(d.subscriptionNotification)
    return t ? { ok: true, notificacion: { tipo: 'SUSCRIPCION', idMensaje, token: t, notificacion: Number(d.subscriptionNotification.notificationType) } } : { ok: false, motivo: 'TOKEN' }
  }
  if (d.oneTimeProductNotification) {
    const t = token(d.oneTimeProductNotification)
    const sku = d.oneTimeProductNotification.sku
    return t && typeof sku === 'string' && sku.length > 0
      ? { ok: true, notificacion: { tipo: 'COMPRA', idMensaje, token: t, producto: sku, notificacion: Number(d.oneTimeProductNotification.notificationType) } }
      : { ok: false, motivo: 'TOKEN' }
  }
  if (d.voidedPurchaseNotification) {
    const t = token(d.voidedPurchaseNotification)
    return t
      ? { ok: true, notificacion: { tipo: 'ANULADA', idMensaje, token: t, esSuscripcion: d.voidedPurchaseNotification.productType === 1, idDePedido: pedido(d.voidedPurchaseNotification.orderId) } }
      : { ok: false, motivo: 'TOKEN' }
  }
  if (d.pendingRefundReviewNotification) {
    const p = d.pendingRefundReviewNotification
    // Solo el contracargo (motivo 7) afecta al derecho; cualquier otro motivo, o un aviso incompleto, se acusa sin efecto.
    if (Number(p.refundReason) !== MOTIVO_CONTRACARGO) return { ok: true, notificacion: { tipo: 'IGNORADA', idMensaje } }
    const idDePedido = pedido(p.orderId)
    const idOfuscado = typeof p.obfuscatedAccountId === 'string' && /^[0-9a-f]{64}$/.test(p.obfuscatedAccountId) ? (p.obfuscatedAccountId as string) : null
    const tokenDeRevision = typeof p.pendingRefundToken === 'string' && p.pendingRefundToken.length >= 1 && p.pendingRefundToken.length <= 2048 ? (p.pendingRefundToken as string) : null
    return idDePedido && idOfuscado && tokenDeRevision
      ? { ok: true, notificacion: { tipo: 'REVISION', idMensaje, idOfuscado, idDePedido, tokenDeRevision } }
      : { ok: true, notificacion: { tipo: 'IGNORADA', idMensaje } }
  }
  return { ok: true, notificacion: { tipo: 'IGNORADA', idMensaje } }
}
