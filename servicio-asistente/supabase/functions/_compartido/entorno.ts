// Cableado de la funcion de Supabase (Deno): lee el entorno y construye el proveedor. Es lo UNICO que toca el entorno de ejecucion.
//
// Secretos y configuracion (solo en el servidor; `supabase secrets set`, nunca en el repositorio, en la app ni en los registros):
//   GEMINI_API_KEY        clave de la API de Gemini (SECRETO)
//   GEMINI_MODELO         nombre del modelo (se elige en la etapa 3b con la tabla vigente; no esta fijado en el codigo)
//   GEMINI_RAZONAMIENTO   JSON del control de razonamiento del modelo elegido, p. ej. {"thinkingBudget":0} o {"thinkingLevel":"LOW"}
//   ASISTENTE_EXPERIMENTOS (opcional; SOLO para medir con el modelo real) 1 = permite elegir la variante del prompt (cabecera X-Variante-Prompt) y devuelve el uso de tokens
//   GEMINI_URL_BASE       (opcional, solo configuracion) otra URL base para las pruebas locales con un Gemini falso; por omision, la oficial. Solo se
//                         acepta la oficial o un host local (localhost, 127.0.0.1, host.docker.internal): ver `validarUrlBase`.
// Predefinidas por Supabase: SUPABASE_URL, SUPABASE_ANON_KEY (clave publica, para validar la sesion) y SUPABASE_DB_URL. La funcion NO usa SUPABASE_SERVICE_ROLE_KEY.

import { ProveedorGemini } from './gemini.ts'
import type { FetchGemini } from './gemini.ts'

declare const Deno: { env: { get(nombre: string): string | undefined } }

export function requerido(nombre: string): string {
  const v = Deno.env.get(nombre)
  if (!v) throw new Error(`falta el secreto ${nombre}`)
  return v
}

/** Modo experimentos (variantes del prompt y uso de tokens en la respuesta): APAGADO salvo que ASISTENTE_EXPERIMENTOS valga exactamente 1. Nunca en produccion. */
export const experimentosActivados = (): boolean => Deno.env.get('ASISTENTE_EXPERIMENTOS') === '1'

export const registrar = (codigo: string) => console.log(JSON.stringify({ evento: codigo })) // SOLO codigos fijos: nunca datos de la persona

/** El proveedor de Gemini con el entorno real. No hay valores por omision: sin modelo o sin control de razonamiento, la funcion no arranca. */
export function proveedorDesdeEntorno(fetchReal: unknown): ProveedorGemini {
  const razonamiento = JSON.parse(requerido('GEMINI_RAZONAMIENTO'))
  if (typeof razonamiento !== 'object' || razonamiento === null || Array.isArray(razonamiento)) throw new Error('GEMINI_RAZONAMIENTO no es un objeto')
  const urlBase = Deno.env.get('GEMINI_URL_BASE')
  return new ProveedorGemini({
    clave: requerido('GEMINI_API_KEY'),
    modelo: requerido('GEMINI_MODELO'),
    razonamiento,
    fetch: fetchReal as FetchGemini,
    urlBase: urlBase && urlBase.length > 0 ? urlBase : undefined,
  })
}
