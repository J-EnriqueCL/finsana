// POST /functions/v1/asistente  {pregunta}   (la pregunta llega YA enmascarada: los importes son marcadores {IMPORTE_n})
// Sesion de Supabase -> UID -> identificador ofuscado; cuotas; Gemini. Devuelve SOLO {herramienta, parametros, consultasRestantes, fallosRestantes}.
// Adaptador fino: toda la logica esta en `_compartido` y se prueba en Node. Este archivo NO se ejecuta en las pruebas (necesita Deno y Supabase).
import postgres from 'npm:postgres@3.4.9'
import { experimentosActivados, proveedorDesdeEntorno, registrar, requerido } from '../_compartido/entorno.ts'
import { manejarPeticion } from '../_compartido/manejador.ts'
import { RepositorioSql } from '../_compartido/repositorio-sql.ts'
import { uidDeLaSesion } from '../_compartido/sesion-supabase.ts'

declare const Deno: { serve(manejador: (r: Request) => Promise<Response> | Response): void }

const sql = postgres(requerido('SUPABASE_DB_URL'), { max: 1 })
const deps = {
  cuotas: new RepositorioSql((texto, parametros) => sql.unsafe(texto, parametros as never[]) as unknown as Promise<Array<Record<string, any>>>),
  proveedor: proveedorDesdeEntorno(fetch),
  ahora: () => new Date(),
  autenticar: uidDeLaSesion,
  registrar,
  experimentos: experimentosActivados(),
}

Deno.serve((req) => manejarPeticion(req, deps))
