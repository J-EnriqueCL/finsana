// POST /functions/v1/verificar  {tokenDeCompra, tipo: "COMPRA_INICIAL"|"SUSCRIPCION", producto}
// Sesión de Supabase -> UID -> identificador ofuscado; consulta a Google; ata la compra a la cuenta. Devuelve el derecho de la cuenta (sin correo ni identificadores).
import postgres from 'npm:postgres@3'
import { dependencias, registrar, requerido, responder } from '../_compartido/entorno.ts'
import { ErrorDeServicio, verificarCompra } from '../_compartido/servicio.ts'
import { uidDeLaSesion } from '../_compartido/sesion-supabase.ts'

declare const Deno: { serve(manejador: (r: Request) => Promise<Response> | Response): void }

const sql = postgres(requerido('SUPABASE_DB_URL'), { max: 1 })
const deps = dependencias((texto, parametros) => sql.unsafe(texto, parametros as never[]) as unknown as Promise<Array<Record<string, any>>>)

Deno.serve(async (req) => {
  if (req.method !== 'POST') return responder(405, { codigo: 'METODO_NO_PERMITIDO' })
  const uid = await uidDeLaSesion(req)
  if (!uid) return responder(401, { codigo: 'NO_AUTENTICADO' })
  let cuerpo: any
  try {
    const texto = await req.text()
    if (texto.length > 16_384) return responder(413, { codigo: 'CUERPO_DEMASIADO_GRANDE' })
    cuerpo = JSON.parse(texto)
  } catch {
    return responder(400, { codigo: 'CUERPO_INVALIDO' })
  }
  const tipo = cuerpo?.tipo
  if (typeof cuerpo?.tokenDeCompra !== 'string' || (tipo !== 'COMPRA_INICIAL' && tipo !== 'SUSCRIPCION') || typeof cuerpo?.producto !== 'string') {
    return responder(400, { codigo: 'CUERPO_INVALIDO' })
  }
  try {
    const r = await verificarCompra({ uid, tokenDeCompra: cuerpo.tokenDeCompra, tipo, producto: cuerpo.producto }, deps)
    return r.pendiente ? responder(202, { pendiente: true }) : responder(200, r.derecho)
  } catch (e) {
    if (e instanceof ErrorDeServicio) return responder(e.estado, { codigo: e.codigo })
    registrar('VERIFICAR_ERROR_INTERNO')
    return responder(500, { codigo: 'ERROR_INTERNO' })
  }
})
