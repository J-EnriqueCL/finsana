// Cableado de las funciones de Supabase (Deno): lee el entorno y construye las dependencias del nucleo. Es lo UNICO que toca el entorno de ejecucion.
//
// Secretos (solo en el servidor; `supabase secrets set`, nunca en el repositorio):
//   GOOGLE_SERVICE_ACCOUNT_JSON   cuenta de servicio con acceso a la API de Play (permiso para ver compras y suscripciones)
//   PLAY_PACKAGE_NAME             identificador de la aplicacion comercial en Play
//   PLAY_PRODUCT_COMPRA_INICIAL   id del producto de la compra unica (con 12 meses incluidos)
//   PLAY_PRODUCT_SUSCRIPCION      id de la suscripcion anual
//   PUBSUB_AUDIENCIA              audiencia configurada en la suscripcion push de Pub/Sub
//   PUBSUB_CUENTA_DE_SERVICIO     correo de la cuenta de servicio con la que Pub/Sub firma el token (se compara; no se guarda)
//   PLAY_REVISION_PREFERENCIA     (opcional) APPROVE, DECLINE o NEUTRAL: lo que se le sugiere a Google al revisar un contracargo; por omision NEUTRAL
// La cuenta de servicio necesita, ademas de ver compras y suscripciones, el permiso de Play Console para gestionar pedidos (responder revisiones de contracargos).
// Predefinidas por Supabase: SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY y SUPABASE_DB_URL.

import { ClienteGoogle } from './google.ts'
import type { Fetch, PreferenciaDeRevision } from './google.ts'
import { RepositorioSql } from './repositorio-sql.ts'
import type { Dependencias } from './servicio.ts'

declare const Deno: { env: { get(nombre: string): string | undefined } }

export function requerido(nombre: string): string {
  const v = Deno.env.get(nombre)
  if (!v) throw new Error(`falta el secreto ${nombre}`)
  return v
}

export const registrar = (codigo: string) => console.log(JSON.stringify({ evento: codigo })) // SOLO codigos fijos: nunca datos de la persona

export function responder(estado: number, cuerpo?: unknown): Response {
  return new Response(cuerpo === undefined ? null : JSON.stringify(cuerpo), { status: estado, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } })
}

/** Solo se aceptan los tres valores de Google; cualquier otra cosa (o nada) es `NEUTRAL`. */
export const preferenciaDeRevision = (v: string | undefined): PreferenciaDeRevision => (v === 'APPROVE' || v === 'DECLINE' ? v : 'NEUTRAL')

/** Dependencias del nucleo con el entorno real. `ejecutorSql` lo crea cada funcion con la conexion directa de Supabase. */
export function dependencias(ejecutorSql: ConstructorParameters<typeof RepositorioSql>[0]): Dependencias {
  const cuenta = JSON.parse(requerido('GOOGLE_SERVICE_ACCOUNT_JSON'))
  return {
    repositorio: new RepositorioSql(ejecutorSql),
    google: new ClienteGoogle(cuenta, requerido('PLAY_PACKAGE_NAME'), fetch as unknown as Fetch),
    ahora: () => new Date(),
    productos: { compraInicial: requerido('PLAY_PRODUCT_COMPRA_INICIAL'), suscripcion: requerido('PLAY_PRODUCT_SUSCRIPCION') },
    preferenciaDeRevision: preferenciaDeRevision(Deno.env.get('PLAY_REVISION_PREFERENCIA')),
  }
}
