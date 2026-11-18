// POST /functions/v1/borrar-cuenta   Borra la cuenta de Supabase de la persona y sus filas de derechos (D18).
// Requiere privilegio de servidor para borrar el usuario (no se puede con la clave pública). NO cancela la suscripción de Play (se cancela aparte: la app lo
// avisa) y NO toca datos financieros (viven solo en el teléfono). Las compras caen con el derecho; si la persona vuelve a crear una cuenta, restaura su compra.
import postgres from 'npm:postgres@3'
import { registrar, requerido, responder } from '../_compartido/entorno.ts'
import { RepositorioSql } from '../_compartido/repositorio-sql.ts'
import { idOfuscado } from '../_compartido/identificador.ts'
import { admin, uidDeLaSesion } from '../_compartido/sesion-supabase.ts'

declare const Deno: { serve(manejador: (r: Request) => Promise<Response> | Response): void }

const sql = postgres(requerido('SUPABASE_DB_URL'), { max: 1 })
const repositorio = new RepositorioSql((texto, parametros) => sql.unsafe(texto, parametros as never[]) as unknown as Promise<Array<Record<string, any>>>)

Deno.serve(async (req) => {
  if (req.method !== 'POST') return responder(405, { codigo: 'METODO_NO_PERMITIDO' })
  const uid = await uidDeLaSesion(req)
  if (!uid) return responder(401, { codigo: 'NO_AUTENTICADO' })
  try {
    // Primero los derechos: si falla el borrado de la cuenta se puede reintentar sin dejar filas huérfanas del lado del servicio.
    await repositorio.borrarCuenta(await idOfuscado(uid))
    const { error } = await admin.auth.admin.deleteUser(uid)
    if (error) {
      registrar('BORRAR_CUENTA_FALLO_AUTH')
      return responder(502, { codigo: 'NO_SE_PUDO_BORRAR' })
    }
    return responder(204)
  } catch {
    registrar('BORRAR_CUENTA_ERROR_INTERNO')
    return responder(500, { codigo: 'ERROR_INTERNO' })
  }
})
