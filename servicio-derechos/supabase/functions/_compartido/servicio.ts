// Nucleo del servicio de derechos: verificar una compra, aplicar una notificacion de Google y consultar el derecho. TypeScript puro: el repositorio (la base) y
// Google se INYECTAN, asi se prueba entero sin red ni base de datos.
//
// Lo que el servicio sabe de una persona: SOLO el identificador ofuscado (derivado de la sesion, nunca enviado por el cliente), el estado del derecho, su
// vencimiento y la huella del token de compra. No recibe ni guarda correo, UID, token de compra ni datos financieros.

import type { CompraGoogle, EstadoSuscripcion, PedidoGoogle, PreferenciaDeRevision, SuscripcionGoogle } from './google.ts'
import { ErrorDeGoogle } from './google.ts'
import { huellaDeToken, idOfuscado } from './identificador.ts'
import type { Notificacion } from './rtdn.ts'

export type TipoDeCompra = 'COMPRA_INICIAL' | 'SUSCRIPCION'

/** Lo que guarda el servicio por cuenta. Es exactamente lo que la app necesita para su almacen local (DatosDeDerecho). */
export interface Derecho {
  idOfuscado: string
  compraEn: string | null
  compraReembolsada: boolean
  suscripcionEstado: EstadoSuscripcion | null
  suscripcionHasta: string | null
  ultimaConfirmacion: string
  /** Cuando llego el primer aviso de un contracargo en revision; `null` si no hay ninguno. */
  enRevisionDesde: string | null
  /** Pedidos de Google cuyo contracargo se esta revisando. Mientras haya alguno, la cuenta NO concede derecho. */
  pedidosEnRevision: string[]
}

/** Cuanto debe llevar una cuenta en revision antes de que se pueda liberar, aunque Google ya muestre el pedido como procesado. */
export const REVISION_MINIMA_MS = 24 * 60 * 60 * 1000

export interface CompraRegistrada {
  idOfuscado: string
  tipo: TipoDeCompra
  producto: string
}

export interface Repositorio {
  derecho(id: string): Promise<Derecho | null>
  guardarDerecho(d: Derecho): Promise<void>
  /** Registra la compra. Devuelve `OTRA_CUENTA` si esa huella ya pertenece a otra cuenta (una compra, una cuenta). */
  registrarCompra(huella: string, c: CompraRegistrada): Promise<'NUEVA' | 'MISMA' | 'OTRA_CUENTA'>
  compraPorHuella(huella: string): Promise<CompraRegistrada | null>
  /** `true` si el mensaje es nuevo; `false` si ya se procesó (idempotencia). */
  registrarMensaje(idMensaje: string): Promise<boolean>
  /** Quita el mensaje (para que un reintento de Pub/Sub lo vuelva a procesar si el procesamiento falló). */
  olvidarMensaje(idMensaje: string): Promise<void>
  borrarCuenta(id: string): Promise<void>
}

export interface Google {
  suscripcion(token: string, productoId?: string): Promise<SuscripcionGoogle>
  compra(productoId: string, token: string): Promise<CompraGoogle>
  /** El pedido tal como lo ve Google: confirma si una compra en revision sigue valida o se reembolso. */
  pedido(idDePedido: string): Promise<PedidoGoogle>
  /** Responde a Google la revision de un contracargo (la primera respuesta es la que cuenta). */
  responderRevision(r: { idDePedido: string; tokenDeRevision: string; preferencia: PreferenciaDeRevision }): Promise<void>
}

export interface Dependencias {
  repositorio: Repositorio
  google: Google
  ahora: () => Date
  /** Productos conocidos: la compra inicial y la suscripcion anual. Un producto ajeno no concede nada. */
  productos: { compraInicial: string; suscripcion: string }
  /** Preferencia que se le sugiere a Google en la revision de un contracargo. Por omision, sin preferencia. */
  preferenciaDeRevision?: PreferenciaDeRevision
}

/** Error de negocio con el estado HTTP que le corresponde. Su `codigo` es fijo (nunca incluye datos de la persona). */
export class ErrorDeServicio extends Error {
  readonly estado: number
  readonly codigo: string
  constructor(estado: number, codigo: string) {
    super(codigo)
    this.estado = estado
    this.codigo = codigo
  }
}

const vacio = (id: string, ahora: string): Derecho => ({
  idOfuscado: id, compraEn: null, compraReembolsada: false, suscripcionEstado: null, suscripcionHasta: null, ultimaConfirmacion: ahora,
  enRevisionDesde: null, pedidosEnRevision: [],
})

const enRevision = (d: Derecho) => d.pedidosEnRevision.length > 0

/** La respuesta que recibe la app: sin el identificador (la app ya lo conoce) y con nombres que la app traduce a su dominio. */
export function paraLaApp(d: Derecho) {
  return {
    compraInicial: d.compraEn ? { compradaEn: d.compraEn, reembolsada: d.compraReembolsada } : null,
    suscripcion: d.suscripcionEstado ? { estado: d.suscripcionEstado, vigenteHasta: d.suscripcionHasta } : null,
    ultimaConfirmacion: d.ultimaConfirmacion,
    enRevision: enRevision(d),
  }
}

function traducirGoogle(e: unknown): never {
  if (e instanceof ErrorDeGoogle) {
    if (e.codigo === 'COMPRA_NO_ENCONTRADA') throw new ErrorDeServicio(404, 'COMPRA_NO_ENCONTRADA')
    throw new ErrorDeServicio(502, 'GOOGLE_NO_DISPONIBLE')
  }
  throw e
}

/**
 * Verifica una compra de ESTA cuenta con Google y la ata a ella. [uid] viene de la sesión de Supabase ya validada por quien llama.
 *  1. el identificador ofuscado y la huella se derivan aquí;
 *  2. se consulta a Google (nunca se confía en lo que diga el cliente);
 *  3. Google debe haber registrado la compra con el MISMO identificador ofuscado: así una compra hecha para otra cuenta no se puede atar a esta;
 *  4. una huella ya atada a otra cuenta se rechaza (una compra, una cuenta);
 *  5. se actualiza el derecho con la confirmación de ahora.
 * Una compra pendiente de pago no concede nada y no se guarda.
 */
export async function verificarCompra(
  entrada: { uid: string; tokenDeCompra: string; tipo: TipoDeCompra; producto: string },
  d: Dependencias,
) {
  const esperado = entrada.tipo === 'COMPRA_INICIAL' ? d.productos.compraInicial : d.productos.suscripcion
  if (entrada.producto !== esperado) throw new ErrorDeServicio(400, 'PRODUCTO_DESCONOCIDO')
  const id = await idOfuscado(entrada.uid)
  const huella = await huellaDeToken(entrada.tokenDeCompra)
  const ahora = d.ahora().toISOString()
  let derecho = (await d.repositorio.derecho(id)) ?? vacio(id, ahora)

  if (entrada.tipo === 'COMPRA_INICIAL') {
    const g = await d.google.compra(entrada.producto, entrada.tokenDeCompra).catch(traducirGoogle)
    if (g.estado === 'PENDIENTE') return { pendiente: true as const }
    if (g.cuentaOfuscada !== id) throw new ErrorDeServicio(403, 'CUENTA_NO_COINCIDE')
    await atar(d, huella, { idOfuscado: id, tipo: entrada.tipo, producto: entrada.producto }, derecho, ahora)
    derecho = { ...derecho, compraEn: g.compradaEn, compraReembolsada: g.estado === 'CANCELADA', ultimaConfirmacion: ahora }
  } else {
    const g = await d.google.suscripcion(entrada.tokenDeCompra, entrada.producto).catch(traducirGoogle)
    if (g.pendiente || g.estado === null) return { pendiente: true as const }
    if (g.cuentaOfuscada !== id) throw new ErrorDeServicio(403, 'CUENTA_NO_COINCIDE')
    await atar(d, huella, { idOfuscado: id, tipo: entrada.tipo, producto: entrada.producto }, derecho, ahora)
    derecho = { ...derecho, suscripcionEstado: g.estado, suscripcionHasta: g.vigenteHasta, ultimaConfirmacion: ahora }
  }
  await d.repositorio.guardarDerecho(derecho)
  return { pendiente: false as const, derecho: paraLaApp(derecho) }
}

/** Ata la huella a la cuenta (creando antes la fila del derecho: la compra la referencia). */
async function atar(d: Dependencias, huella: string, compra: CompraRegistrada, derecho: Derecho, _ahora: string) {
  if ((await d.repositorio.derecho(compra.idOfuscado)) === null) await d.repositorio.guardarDerecho(derecho)
  const r = await d.repositorio.registrarCompra(huella, compra)
  if (r === 'OTRA_CUENTA') throw new ErrorDeServicio(409, 'COMPRA_DE_OTRA_CUENTA')
}

/**
 * El derecho guardado de esta cuenta (o ninguno). No consulta a Google: lee lo ya confirmado (por la verificación y las notificaciones). La RESPUESTA del servicio es
 * en sí una confirmación (docs/suscripcion.md, D10): lleva la hora de ahora, para que la app pueda restaurar en un teléfono nuevo sin tener los tokens de compra.
 */
export async function consultarDerecho(uid: string, d: Dependencias) {
  let derecho = await d.repositorio.derecho(await idOfuscado(uid))
  // Una cuenta con un contracargo en revision se vuelve a mirar con Google: solo se libera si Google confirma que la compra sigue valida.
  if (derecho && enRevision(derecho)) derecho = await resolverRevision(derecho, d)
  return derecho
    ? { ...paraLaApp(derecho), ultimaConfirmacion: d.ahora().toISOString() }
    : { compraInicial: null, suscripcion: null, ultimaConfirmacion: null, enRevision: false }
}

/**
 * Resuelve los contracargos en revision de una cuenta preguntando a Google por cada pedido. Todo fallo, estado desconocido o respuesta ambigua DEJA la revision
 * como esta: nunca se concede por duda.
 *  - reembolsado, reembolsado en parte o cancelado: la fuente de ese pedido (compra inicial o suscripcion, segun su producto) deja de dar derecho y el pedido sale
 *    de la revision. Si el producto no es ninguno de los dos, el pedido se queda en revision (lo resolvera el aviso de compra anulada).
 *  - procesado: Google confirma que la compra sigue valida; solo se libera si la cuenta lleva en revision al menos [REVISION_MINIMA_MS].
 *  - pendiente de reembolso, pendiente o desconocido: sigue en revision.
 */
async function resolverRevision(derecho: Derecho, d: Dependencias): Promise<Derecho> {
  const ahora = d.ahora()
  const desde = derecho.enRevisionDesde ? Date.parse(derecho.enRevisionDesde) : NaN
  const transcurrido = Number.isFinite(desde) ? ahora.getTime() - desde : -1
  let nuevo = derecho
  const quedan: string[] = []
  for (const pedido of derecho.pedidosEnRevision) {
    let g: PedidoGoogle
    try {
      g = await d.google.pedido(pedido)
    } catch {
      quedan.push(pedido)
      continue
    }
    if (g.estado === 'PROCESADO') {
      if (transcurrido >= REVISION_MINIMA_MS) continue // Google confirma que sigue valida: sale de la revision
      quedan.push(pedido)
    } else if (g.estado === 'REEMBOLSADO' || g.estado === 'REEMBOLSO_PARCIAL' || g.estado === 'CANCELADO') {
      const esCompra = g.productos.includes(d.productos.compraInicial)
      const esSuscripcion = g.productos.includes(d.productos.suscripcion)
      if (!esCompra && !esSuscripcion) {
        quedan.push(pedido)
        continue
      }
      if (esCompra) nuevo = { ...nuevo, compraReembolsada: true }
      if (esSuscripcion) nuevo = { ...nuevo, suscripcionEstado: 'REEMBOLSADA', suscripcionHasta: nuevo.suscripcionHasta ?? ahora.toISOString() }
    } else {
      quedan.push(pedido)
    }
  }
  if (quedan.length === derecho.pedidosEnRevision.length && nuevo === derecho) return derecho
  nuevo = { ...nuevo, pedidosEnRevision: quedan, enRevisionDesde: quedan.length > 0 ? derecho.enRevisionDesde : null }
  await d.repositorio.guardarDerecho(nuevo)
  return nuevo
}

/** Borra el derecho y las compras de esta cuenta (las compras caen en cascada). La suscripcion de Play se cancela APARTE: este servicio no puede hacerlo. */
export async function borrarDerechos(uid: string, d: Dependencias) {
  await d.repositorio.borrarCuenta(await idOfuscado(uid))
}

export type ResultadoNotificacion = 'PROCESADA' | 'DUPLICADA' | 'IGNORADA' | 'SIN_CUENTA'

/**
 * Aplica una notificación de Google ya autenticada. Idempotente por `messageId`. El estado NUNCA sale del mensaje: se consulta de nuevo a Google con el
 * token (salvo una compra anulada, que se marca directamente). Un token que ninguna cuenta ha atado todavía se ignora con acuse: la app lo ata al
 * verificar, y esa verificación trae el estado actual. Si el procesamiento falla, el mensaje se olvida y se relanza el error (5xx): Pub/Sub reintenta.
 */
export async function aplicarNotificacion(n: Notificacion, d: Dependencias): Promise<ResultadoNotificacion> {
  if (n.tipo === 'PRUEBA' || n.tipo === 'IGNORADA') return 'IGNORADA'
  if (!(await d.repositorio.registrarMensaje(n.idMensaje))) return 'DUPLICADA'
  try {
    if (n.tipo === 'REVISION') return await abrirRevision(n, d)
    const huella = await huellaDeToken(n.token)
    const compra = await d.repositorio.compraPorHuella(huella)
    if (!compra) return 'SIN_CUENTA'
    const ahora = d.ahora().toISOString()
    const actual = (await d.repositorio.derecho(compra.idOfuscado)) ?? vacio(compra.idOfuscado, ahora)
    let nuevo: Derecho
    if (n.tipo === 'ANULADA') {
      // Reembolso o revocación: la fuente deja de dar derecho, sin consultar nada más.
      nuevo = compra.tipo === 'COMPRA_INICIAL'
        ? { ...actual, compraReembolsada: true, ultimaConfirmacion: ahora }
        : { ...actual, suscripcionEstado: 'REEMBOLSADA', suscripcionHasta: actual.suscripcionHasta ?? ahora, ultimaConfirmacion: ahora }
      // Si ese pedido estaba en revision por un contracargo, ya quedo resuelto: se anulo.
      if (n.idDePedido && nuevo.pedidosEnRevision.includes(n.idDePedido)) {
        const quedan = nuevo.pedidosEnRevision.filter((p) => p !== n.idDePedido)
        nuevo = { ...nuevo, pedidosEnRevision: quedan, enRevisionDesde: quedan.length > 0 ? nuevo.enRevisionDesde : null }
      }
    } else if (compra.tipo === 'SUSCRIPCION') {
      const g = await d.google.suscripcion(n.token, compra.producto)
      if (g.pendiente || g.estado === null) return 'IGNORADA'
      nuevo = { ...actual, suscripcionEstado: g.estado, suscripcionHasta: g.vigenteHasta, ultimaConfirmacion: ahora }
    } else {
      const g = await d.google.compra(compra.producto, n.token)
      if (g.estado === 'PENDIENTE') return 'IGNORADA'
      nuevo = { ...actual, compraEn: g.compradaEn ?? actual.compraEn, compraReembolsada: g.estado === 'CANCELADA', ultimaConfirmacion: ahora }
    }
    await d.repositorio.guardarDerecho(nuevo)
    return 'PROCESADA'
  } catch (e) {
    await d.repositorio.olvidarMensaje(n.idMensaje)
    throw e
  }
}

/** Maximo de pedidos en revision por cuenta: una cuenta normal tiene a lo sumo un par. */
const MAX_PEDIDOS_EN_REVISION = 10

/**
 * Un contracargo llego a revision: desde ESTE momento la cuenta no concede derecho. El aviso no trae token de compra; trae el identificador ofuscado de la
 * cuenta (el mismo que derivamos del UID), que se comprueba contra una cuenta que exista. Primero se guarda la suspension y despues se le responde a Google:
 * si la respuesta falla, el mensaje se relanza (el estado ya esta guardado y repetirlo no cambia nada).
 */
async function abrirRevision(n: Extract<Notificacion, { tipo: 'REVISION' }>, d: Dependencias): Promise<ResultadoNotificacion> {
  const actual = await d.repositorio.derecho(n.idOfuscado)
  if (!actual) return 'SIN_CUENTA'
  const ahora = d.ahora().toISOString()
  const pedidos = actual.pedidosEnRevision.includes(n.idDePedido) ? actual.pedidosEnRevision : [...actual.pedidosEnRevision, n.idDePedido].slice(-MAX_PEDIDOS_EN_REVISION)
  await d.repositorio.guardarDerecho({ ...actual, pedidosEnRevision: pedidos, enRevisionDesde: actual.enRevisionDesde ?? ahora, ultimaConfirmacion: ahora })
  await d.google.responderRevision({ idDePedido: n.idDePedido, tokenDeRevision: n.tokenDeRevision, preferencia: d.preferenciaDeRevision ?? 'NEUTRAL' })
  return 'PROCESADA'
}
