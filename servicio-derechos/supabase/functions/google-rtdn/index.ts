// POST /functions/v1/google-rtdn   Receptor de notificaciones de Google Play (Pub/Sub PUSH).
//  - Autenticidad: token OIDC de Pub/Sub (firma, audiencia y cuenta de servicio). Sin él, 401 (nadie más puede publicar).
//  - Idempotencia: cada messageId se procesa una sola vez; un duplicado se acusa (200) sin repetir nada.
//  - Reintentos: si el procesamiento falla se responde 5xx y se olvida el mensaje, así Pub/Sub lo reenvía. Todo lo demás se acusa con 2xx.
import postgres from 'npm:postgres@3'
import { dependencias, registrar, requerido, responder } from '../_compartido/entorno.ts'
import { interpretarMensaje, verificarOidc } from '../_compartido/rtdn.ts'
import { aplicarNotificacion } from '../_compartido/servicio.ts'

declare const Deno: { serve(manejador: (r: Request) => Promise<Response> | Response): void }

const sql = postgres(requerido('SUPABASE_DB_URL'), { max: 1 })
const deps = dependencias((texto, parametros) => sql.unsafe(texto, parametros as never[]) as unknown as Promise<Array<Record<string, any>>>)
const CERTIFICADOS = 'https://www.googleapis.com/oauth2/v3/certs'
let cache: { en: number; jwks: { keys: Array<Record<string, unknown>> } } | null = null
const certificados = async () => {
  if (!cache || Date.now() - cache.en > 3_600_000) cache = { en: Date.now(), jwks: await (await fetch(CERTIFICADOS)).json() }
  return cache.jwks
}

Deno.serve(async (req) => {
  if (req.method !== 'POST') return responder(405, { codigo: 'METODO_NO_PERMITIDO' })
  const autenticidad = await verificarOidc(req.headers.get('Authorization'), {
    audiencia: requerido('PUBSUB_AUDIENCIA'),
    correoEsperado: requerido('PUBSUB_CUENTA_DE_SERVICIO'),
    certificados,
    ahoraSegundos: Math.floor(Date.now() / 1000),
  })
  if (!autenticidad.ok) {
    registrar(`RTDN_RECHAZADA_${autenticidad.motivo}`)
    return responder(401, { codigo: 'NO_AUTENTICADO' })
  }
  let cuerpo: unknown
  try {
    const texto = await req.text()
    if (texto.length > 65_536) return responder(413, { codigo: 'CUERPO_DEMASIADO_GRANDE' })
    cuerpo = JSON.parse(texto)
  } catch {
    return responder(400, { codigo: 'CUERPO_INVALIDO' })
  }
  const m = interpretarMensaje(cuerpo, requerido('PLAY_PACKAGE_NAME'))
  // Un mensaje mal formado no mejora con reintentos: se acusa (2xx) para que Pub/Sub no lo reenvíe sin fin.
  if (!m.ok) {
    registrar(`RTDN_DESCARTADA_${m.motivo}`)
    return responder(200, { resultado: 'DESCARTADA' })
  }
  try {
    return responder(200, { resultado: await aplicarNotificacion(m.notificacion, deps) })
  } catch {
    registrar('RTDN_ERROR_TRANSITORIO')
    return responder(503, { codigo: 'REINTENTAR' }) // Pub/Sub reintenta con espera creciente
  }
})
