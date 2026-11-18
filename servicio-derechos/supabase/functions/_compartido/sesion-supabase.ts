// Validacion de la sesion de Supabase de la persona. Importa supabase-js (Deno); por eso vive aparte del nucleo y no se carga en las pruebas de Node.
//
// REGLA: de la sesion se toma SOLO el `id` del usuario. El correo viaja dentro del token (es un dato interno de Supabase); este servicio nunca lo lee, ni lo
// registra, ni lo copia: por eso solo se desestructura `user.id`.

import { createClient } from 'npm:@supabase/supabase-js@2'
import { uidValido } from './identificador.ts'
import { requerido } from './entorno.ts'

export const admin = createClient(requerido('SUPABASE_URL'), requerido('SUPABASE_SERVICE_ROLE_KEY'), { auth: { persistSession: false, autoRefreshToken: false } })

/** El UID de la sesión `Authorization: Bearer <jwt>`, o `null` si no es válida. */
export async function uidDeLaSesion(req: Request): Promise<string | null> {
  const cabecera = req.headers.get('Authorization') ?? ''
  if (!cabecera.startsWith('Bearer ')) return null
  const { data, error } = await admin.auth.getUser(cabecera.slice(7))
  const id = error ? null : data?.user?.id
  return uidValido(id) ? id : null
}
