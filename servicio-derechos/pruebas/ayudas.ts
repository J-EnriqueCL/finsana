// Ayudas de las pruebas: claves RSA de prueba, JWT firmados y un Google / repositorio en memoria. Nada de esto toca la red ni credenciales reales.
import { generateKeyPairSync, createSign } from 'node:crypto'
import { ErrorDeGoogle } from '../supabase/functions/_compartido/google.ts'
import type { CompraGoogle, PedidoGoogle, PreferenciaDeRevision, SuscripcionGoogle } from '../supabase/functions/_compartido/google.ts'
import type { CompraRegistrada, Derecho, Dependencias, Google, Repositorio } from '../supabase/functions/_compartido/servicio.ts'

export const UID_A = 'aaaaaaaa-0000-4000-8000-000000000001'
export const UID_B = 'bbbbbbbb-0000-4000-8000-000000000002'
export const PAQUETE = 'com.finsana.app.comercial'
export const PRODUCTOS = { compraInicial: 'compra_inicial_12m', suscripcion: 'suscripcion_anual' }

const b64u = (b: Buffer | string) => Buffer.from(b).toString('base64url')

export function parDeClaves(kid = 'clave-1') {
  const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
  const jwk = { ...(publicKey.export({ format: 'jwk' }) as object), kid, alg: 'RS256', use: 'sig' } as Record<string, unknown>
  return { publicKey, privateKey, jwk, kid, pem: privateKey.export({ type: 'pkcs8', format: 'pem' }).toString() }
}

export function firmarJwt(privateKey: ReturnType<typeof parDeClaves>['privateKey'], cabecera: object, carga: object): string {
  const a = `${b64u(JSON.stringify(cabecera))}.${b64u(JSON.stringify(carga))}`
  const firma = createSign('RSA-SHA256').update(a).sign(privateKey)
  return `${a}.${b64u(firma)}`
}

export const mensajePubSub = (datos: object, messageId = 'm-1') => ({
  message: { data: Buffer.from(JSON.stringify(datos)).toString('base64'), messageId },
  subscription: 'projects/p/subscriptions/s',
})

/** Repositorio en memoria con la misma semantica que el SQL (una huella pertenece a una sola cuenta). */
export class RepoMemoria implements Repositorio {
  derechos = new Map<string, Derecho>()
  compras = new Map<string, CompraRegistrada>()
  mensajes = new Set<string>()
  async derecho(id: string) { return this.derechos.get(id) ?? null }
  async guardarDerecho(d: Derecho) { this.derechos.set(d.idOfuscado, { ...d }) }
  async registrarCompra(h: string, c: CompraRegistrada) {
    const e = this.compras.get(h)
    if (!e) { this.compras.set(h, c); return 'NUEVA' as const }
    return e.idOfuscado === c.idOfuscado ? ('MISMA' as const) : ('OTRA_CUENTA' as const)
  }
  async compraPorHuella(h: string) { return this.compras.get(h) ?? null }
  async registrarMensaje(id: string) { if (this.mensajes.has(id)) return false; this.mensajes.add(id); return true }
  async olvidarMensaje(id: string) { this.mensajes.delete(id) }
  async borrarCuenta(id: string) {
    this.derechos.delete(id)
    for (const [h, c] of this.compras) if (c.idOfuscado === id) this.compras.delete(h)
  }
}

/** Google simulado: respuestas por token, con contador de llamadas. */
export class GoogleSimulado implements Google {
  suscripciones = new Map<string, SuscripcionGoogle | Error>()
  compras = new Map<string, CompraGoogle | Error>()
  pedidos = new Map<string, PedidoGoogle | Error>()
  /** Las respuestas a revisiones de contracargo que se le dieron a Google. Si `falloAlResponder` es verdadero, la llamada falla. */
  respuestasDeRevision: Array<{ idDePedido: string; tokenDeRevision: string; preferencia: PreferenciaDeRevision }> = []
  falloAlResponder = false
  llamadas: string[] = []
  async pedido(idDePedido: string) {
    this.llamadas.push(`pedido:${idDePedido}`)
    const r = this.pedidos.get(idDePedido)
    if (r instanceof Error) throw r
    if (!r) throw new ErrorDeGoogle(404, 'COMPRA_NO_ENCONTRADA')
    return r
  }
  async responderRevision(r: { idDePedido: string; tokenDeRevision: string; preferencia: PreferenciaDeRevision }) {
    this.llamadas.push(`responderRevision:${r.idDePedido}`)
    if (this.falloAlResponder) throw new ErrorDeGoogle(503, 'GOOGLE_NO_DISPONIBLE')
    this.respuestasDeRevision.push(r)
  }
  async suscripcion(token: string, productoId?: string) {
    this.llamadas.push(`suscripcion:${token}:${productoId ?? ''}`)
    const r = this.suscripciones.get(token)
    if (r instanceof Error) throw r
    if (!r) throw new ErrorDeGoogle(404, 'COMPRA_NO_ENCONTRADA')
    return r
  }
  async compra(productoId: string, token: string) {
    this.llamadas.push(`compra:${productoId}:${token}`)
    const r = this.compras.get(token)
    if (r instanceof Error) throw r
    if (!r) throw new ErrorDeGoogle(404, 'COMPRA_NO_ENCONTRADA')
    return r
  }
}

export function dependencias(repositorio: Repositorio, google: Google, ahora = new Date('2026-11-18T12:00:00Z')): Dependencias {
  return { repositorio, google, ahora: () => ahora, productos: PRODUCTOS }
}
