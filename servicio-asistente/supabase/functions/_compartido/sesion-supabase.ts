// Cableado de la validacion de sesion (Deno): lee el entorno que la plataforma inyecta y usa el `fetch` real. La logica esta en `sesion.ts` y se prueba en Node.
// Ya NO importa supabase-js (ni ningun paquete npm): una dependencia menos que descargar y auditar.
//
// Variables predefinidas que usa: SUPABASE_URL y SUPABASE_ANON_KEY (la clave PUBLICA: la funcion ya no necesita la clave de servidor para validar la sesion).
// NO COMPROBADO que la pila local de v3.4.0 inyecte SUPABASE_ANON_KEY en las funciones (se observara al probar).

import { requerido } from './entorno.ts'
import { uidDeLaSesion as validar } from './sesion.ts'
import type { FetchSesion } from './sesion.ts'

/** El UID de la sesión `Authorization: Bearer <jwt>`, o `null` si no es válida. */
export const uidDeLaSesion = (req: Request): Promise<string | null> =>
  validar(req, { urlBase: requerido('SUPABASE_URL'), claveApi: requerido('SUPABASE_ANON_KEY'), fetch: fetch as unknown as FetchSesion })
