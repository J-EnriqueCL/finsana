// Cliente de la API de Google Play Developer (androidpublisher v3) y traduccion de sus respuestas a los estados del derecho.
// Sin dependencias: `fetch` y WebCrypto se INYECTAN (en Deno son los globales; en las pruebas, simulados). El secreto de la cuenta de servicio solo vive en
// el servidor (secreto de la funcion): nunca llega a la app ni al repositorio.

export type EstadoSuscripcion = 'ACTIVA' | 'CANCELADA' | 'EN_GRACIA_DE_PAGO' | 'EN_RETENCION' | 'PAUSADA' | 'VENCIDA' | 'REEMBOLSADA'

export interface SuscripcionGoogle {
  /** `null` = compra pendiente de pago: no da derecho y no se guarda. */
  estado: EstadoSuscripcion | null
  vigenteHasta: string | null
  cuentaOfuscada: string | null
  pendiente: boolean
}

export interface CompraGoogle {
  /** `COMPRADA`, `CANCELADA` (reembolsada o anulada) o `PENDIENTE`. */
  estado: 'COMPRADA' | 'CANCELADA' | 'PENDIENTE'
  compradaEn: string | null
  cuentaOfuscada: string | null
}

/** Estado de un pedido segun la API de pedidos de Google (`orders`). `DESCONOCIDO` = cualquier valor que este servicio no conozca: nunca concede. */
export type EstadoDePedido = 'PROCESADO' | 'PENDIENTE_DE_REEMBOLSO' | 'REEMBOLSADO' | 'REEMBOLSO_PARCIAL' | 'CANCELADO' | 'PENDIENTE' | 'DESCONOCIDO'

export interface PedidoGoogle {
  estado: EstadoDePedido
  /** Productos del pedido (para saber si es la compra inicial o la suscripcion). */
  productos: string[]
}

/** Preferencia que se le sugiere a Google al revisar un contracargo (`orders.reviewrefund`). */
export type PreferenciaDeRevision = 'APPROVE' | 'DECLINE' | 'NEUTRAL'

const PEDIDOS: Record<string, EstadoDePedido> = {
  PROCESSED: 'PROCESADO',
  PENDING_REFUND: 'PENDIENTE_DE_REEMBOLSO',
  REFUNDED: 'REEMBOLSADO',
  PARTIALLY_REFUNDED: 'REEMBOLSO_PARCIAL',
  CANCELED: 'CANCELADO',
  PENDING: 'PENDIENTE',
}

/** Traduce un `Order`. Un estado que no se conoce es `DESCONOCIDO`: el servicio nunca concede ni libera nada por un valor nuevo. */
export function mapearPedido(r: any): PedidoGoogle {
  const lineas: any[] = Array.isArray(r?.lineItems) ? r.lineItems : []
  return {
    estado: PEDIDOS[r?.state as string] ?? 'DESCONOCIDO',
    productos: lineas.map((l) => l?.productId).filter((p): p is string => typeof p === 'string' && p.length > 0),
  }
}

/** Estados de `subscriptionsv2` (subscriptionState) -> estados del derecho. Lo desconocido se trata como vencido: nunca se concede por un estado nuevo. */
const ESTADOS: Record<string, EstadoSuscripcion | 'PENDIENTE'> = {
  SUBSCRIPTION_STATE_ACTIVE: 'ACTIVA',
  SUBSCRIPTION_STATE_CANCELED: 'CANCELADA',
  SUBSCRIPTION_STATE_IN_GRACE_PERIOD: 'EN_GRACIA_DE_PAGO',
  SUBSCRIPTION_STATE_ON_HOLD: 'EN_RETENCION',
  SUBSCRIPTION_STATE_PAUSED: 'PAUSADA',
  SUBSCRIPTION_STATE_EXPIRED: 'VENCIDA',
  SUBSCRIPTION_STATE_PENDING: 'PENDIENTE',
  SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED: 'VENCIDA',
}

function cuentaDe(r: any): string | null {
  const v = r?.externalAccountIdentifiers?.obfuscatedExternalAccountId ?? r?.obfuscatedExternalAccountId
  return typeof v === 'string' && v.length > 0 ? v : null
}

/** Traduce una `SubscriptionPurchaseV2`. El vencimiento es el MAYOR `expiryTime` de las lineas del producto pedido (si se indica) o de todas. */
export function mapearSuscripcion(r: any, productoId?: string): SuscripcionGoogle {
  const crudo = ESTADOS[r?.subscriptionState as string] ?? 'VENCIDA'
  const lineas: any[] = Array.isArray(r?.lineItems) ? r.lineItems : []
  const delProducto = productoId ? lineas.filter((l) => l?.productId === productoId) : lineas
  const tiempos = delProducto.map((l) => Date.parse(l?.expiryTime)).filter((t) => Number.isFinite(t))
  const hasta = tiempos.length > 0 ? new Date(Math.max(...tiempos)).toISOString() : null
  if (crudo === 'PENDIENTE') return { estado: null, vigenteHasta: null, cuentaOfuscada: cuentaDe(r), pendiente: true }
  // Sin fecha de vencimiento no hay nada que conceder.
  if (hasta === null) return { estado: 'VENCIDA', vigenteHasta: new Date(0).toISOString(), cuentaOfuscada: cuentaDe(r), pendiente: false }
  return { estado: crudo, vigenteHasta: hasta, cuentaOfuscada: cuentaDe(r), pendiente: false }
}

/** Traduce una `ProductPurchase`: `purchaseState` 0 = comprada, 1 = cancelada, 2 = pendiente. Cualquier otro valor NO concede. */
export function mapearCompra(r: any): CompraGoogle {
  const t = Number(r?.purchaseTimeMillis)
  const compradaEn = Number.isFinite(t) && t > 0 ? new Date(t).toISOString() : null
  const s = r?.purchaseState
  const estado = s === 0 ? 'COMPRADA' : s === 2 ? 'PENDIENTE' : 'CANCELADA'
  return { estado: estado === 'COMPRADA' && compradaEn === null ? 'CANCELADA' : estado, compradaEn, cuentaOfuscada: cuentaDe(r) }
}

// ---------------------------------------------------------------------------------------------------------------------------- cuenta de servicio

export interface CuentaDeServicio {
  client_email: string
  private_key: string
  token_uri?: string
}

export type Fetch = (url: string, init?: { method?: string; headers?: Record<string, string>; body?: string }) => Promise<{ ok: boolean; status: number; json(): Promise<any> }>

const b64url = (bytes: Uint8Array | string) => {
  const b = typeof bytes === 'string' ? new TextEncoder().encode(bytes) : bytes
  let s = ''
  for (const x of b) s += String.fromCharCode(x)
  return btoa(s).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '')
}

function pemABytes(pem: string): Uint8Array {
  const cuerpo = pem.replace(/-----[A-Z ]+-----/g, '').replace(/\s+/g, '')
  return Uint8Array.from(atob(cuerpo), (c) => c.charCodeAt(0))
}

/** Firma el JWT de la cuenta de servicio (RS256) con el alcance de androidpublisher. */
export async function firmarJwtDeServicio(cuenta: CuentaDeServicio, ahoraSegundos: number): Promise<string> {
  const clave = await crypto.subtle.importKey('pkcs8', pemABytes(cuenta.private_key), { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign'])
  const cabecera = b64url(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))
  const carga = b64url(
    JSON.stringify({
      iss: cuenta.client_email,
      scope: 'https://www.googleapis.com/auth/androidpublisher',
      aud: cuenta.token_uri ?? 'https://oauth2.googleapis.com/token',
      iat: ahoraSegundos,
      exp: ahoraSegundos + 3600,
    }),
  )
  const firma = new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', clave, new TextEncoder().encode(`${cabecera}.${carga}`)))
  return `${cabecera}.${carga}.${b64url(firma)}`
}

export class ErrorDeGoogle extends Error {
  readonly estado: number
  readonly codigo: string
  constructor(estado: number, codigo: string) {
    super(codigo)
    this.estado = estado
    this.codigo = codigo
  }
}

const BASE = 'https://androidpublisher.googleapis.com/androidpublisher/v3/applications'

export class ClienteGoogle {
  #acceso: { token: string; hasta: number } | null = null

  readonly cuenta: CuentaDeServicio
  readonly paquete: string
  readonly fetchFn: Fetch
  readonly ahora: () => number

  constructor(cuenta: CuentaDeServicio, paquete: string, fetchFn: Fetch, ahora: () => number = () => Date.now()) {
    this.cuenta = cuenta
    this.paquete = paquete
    this.fetchFn = fetchFn
    this.ahora = ahora
  }

  async #token(): Promise<string> {
    if (this.#acceso && this.#acceso.hasta > this.ahora() + 60_000) return this.#acceso.token
    const jwt = await firmarJwtDeServicio(this.cuenta, Math.floor(this.ahora() / 1000))
    const r = await this.fetchFn(this.cuenta.token_uri ?? 'https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `grant_type=${encodeURIComponent('urn:ietf:params:oauth:grant-type:jwt-bearer')}&assertion=${encodeURIComponent(jwt)}`,
    })
    if (!r.ok) throw new ErrorDeGoogle(r.status, 'GOOGLE_AUTENTICACION')
    const j = await r.json()
    if (typeof j?.access_token !== 'string') throw new ErrorDeGoogle(502, 'GOOGLE_AUTENTICACION')
    this.#acceso = { token: j.access_token, hasta: this.ahora() + Number(j.expires_in ?? 3600) * 1000 }
    return j.access_token
  }

  async #pedir(ruta: string, cuerpo?: unknown): Promise<any> {
    const cabeceras: Record<string, string> = { Authorization: `Bearer ${await this.#token()}` }
    if (cuerpo !== undefined) cabeceras['Content-Type'] = 'application/json'
    const r = await this.fetchFn(`${BASE}/${encodeURIComponent(this.paquete)}/${ruta}`, cuerpo === undefined ? { headers: cabeceras } : { method: 'POST', headers: cabeceras, body: JSON.stringify(cuerpo) })
    // 404/410: el token no existe o caduco; 400: token malformado. Ninguno concede nada.
    if (r.status === 400 || r.status === 404 || r.status === 410) throw new ErrorDeGoogle(r.status, 'COMPRA_NO_ENCONTRADA')
    if (!r.ok) throw new ErrorDeGoogle(r.status, 'GOOGLE_NO_DISPONIBLE')
    return cuerpo === undefined ? r.json() : null // las respuestas de `reviewrefund` vienen vacias
  }

  suscripcion(token: string, productoId?: string): Promise<SuscripcionGoogle> {
    return this.#pedir(`purchases/subscriptionsv2/tokens/${encodeURIComponent(token)}`).then((r) => mapearSuscripcion(r, productoId))
  }

  /** El pedido tal como lo ve Google: confirma si una compra en revision sigue valida (`PROCESADO`) o se reembolso. */
  pedido(idDePedido: string): Promise<PedidoGoogle> {
    return this.#pedir(`orders/${encodeURIComponent(idDePedido)}`).then(mapearPedido)
  }

  /**
   * Responde a la revision de un contracargo (`orders.reviewrefund`). Solo se envia la preferencia: no hay uso de la app que informar (los datos de la persona
   * no salen del telefono) y se declara que la app ofrece una parte gratuita para probarla antes de comprar. Google registra solo la primera respuesta.
   */
  async responderRevision(r: { idDePedido: string; tokenDeRevision: string; preferencia: PreferenciaDeRevision }): Promise<void> {
    await this.#pedir(`orders/${encodeURIComponent(r.idDePedido)}:reviewrefund`, {
      pendingRefundToken: r.tokenDeRevision,
      sampleContentProvided: true,
      refundPreference: r.preferencia,
    })
  }

  compra(productoId: string, token: string): Promise<CompraGoogle> {
    return this.#pedir(`purchases/products/${encodeURIComponent(productoId)}/tokens/${encodeURIComponent(token)}`).then(mapearCompra)
  }
}
