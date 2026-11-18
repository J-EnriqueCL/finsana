// POST /functions/v1/consultar   El derecho YA confirmado de la cuenta de la sesión (sin consultar a Google): lo que la app usa al restaurar en un teléfono nuevo.
// Sin correo, sin identificadores y sin datos financieros en la respuesta.
import postgres from 'npm:postgres@3'
import { dependencias, registrar, requerido, responder } from '../_compartido/entorno.ts'
import { consultarDerecho } from '../_compartido/servicio.ts'
import { uidDeLaSesion } from '../_compartido/sesion-supabase.ts'

declare const Deno: { serve(manejador: (r: Request) => Promise<Response> | Response): void }

const sql = postgres(requerido('SUPABASE_DB_URL'), { max: 1 })
const deps = dependencias((texto, parametros) => sql.unsafe(texto, parametros as never[]) as unknown as Promise<Array<Record<string, any>>>)

Deno.serve(async (req) => {
  if (req.method !== 'POST') return responder(405, { codigo: 'METODO_NO_PERMITIDO' })
  const uid = await uidDeLaSesion(req)
  if (!uid) return responder(401, { codigo: 'NO_AUTENTICADO' })
  try {
    return responder(200, await consultarDerecho(uid, deps))
  } catch {
    registrar('CONSULTAR_ERROR_INTERNO')
    return responder(500, { codigo: 'ERROR_INTERNO' })
  }
})
