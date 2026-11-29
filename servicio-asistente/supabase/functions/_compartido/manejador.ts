// El manejador HTTP del proxy, con Request/Response estandar: se prueba entero en Node. Lo unico que queda fuera es el cableado de Deno (index.ts).
//
// Privacidad: este manejador NUNCA registra la pregunta, la respuesta, las cabeceras ni el UID. `registrar` recibe solo codigos fijos.

import { procesarConsulta } from './servicio.ts'
import type { Dependencias } from './servicio.ts'

export interface DependenciasHttp extends Dependencias {
  /** El UID de la sesion `Authorization: Bearer <jwt>` de Supabase, o `null` si no es valida. Es la UNICA fuente de identidad. */
  autenticar(req: Request): Promise<string | null>
  /** Registro de eventos: SOLO codigos fijos, nunca datos de la persona. */
  registrar(codigo: string): void
}

/** Tamano maximo del cuerpo: una pregunta de 500 caracteres cabe de sobra. */
export const CUERPO_MAXIMO = 4096

export function responder(estado: number, cuerpo?: unknown): Response {
  return new Response(cuerpo === undefined ? null : JSON.stringify(cuerpo), {
    status: estado,
    headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
  })
}

export async function manejarPeticion(req: Request, deps: DependenciasHttp): Promise<Response> {
  if (req.method !== 'POST') return responder(405, { codigo: 'METODO_NO_PERMITIDO' })
  try {
    const uid = await deps.autenticar(req)
    if (!uid) return responder(401, { codigo: 'NO_AUTENTICADO' })

    const texto = await req.text()
    if (texto.length > CUERPO_MAXIMO) return responder(413, { codigo: 'CUERPO_DEMASIADO_GRANDE' })
    let cuerpo: any
    try {
      cuerpo = JSON.parse(texto)
    } catch {
      return responder(400, { codigo: 'CUERPO_INVALIDO' })
    }
    if (typeof cuerpo !== 'object' || cuerpo === null || Array.isArray(cuerpo) || Object.keys(cuerpo).join() !== 'pregunta') {
      return responder(400, { codigo: 'CUERPO_INVALIDO' })
    }

    const r = await procesarConsulta({ uid, pregunta: cuerpo.pregunta }, deps)
    switch (r.tipo) {
      case 'PREGUNTA_INVALIDA':
        deps.registrar('ASISTENTE_PREGUNTA_INVALIDA')
        return responder(422, { codigo: 'PREGUNTA_INVALIDA', motivo: r.motivo })
      case 'CUOTA_AGOTADA':
        deps.registrar('ASISTENTE_CUOTA_AGOTADA')
        return responder(429, { codigo: 'CUOTA_AGOTADA', motivo: r.motivo })
      case 'FALLO':
        deps.registrar(`ASISTENTE_FALLO_${r.fallo}`)
        return responder(502, { codigo: 'FALLO_DEL_PROVEEDOR', fallo: r.fallo })
      case 'PROPUESTA':
        deps.registrar('ASISTENTE_OK')
        return responder(200, {
          herramienta: r.propuesta.herramienta,
          parametros: r.propuesta.parametros,
          consultasRestantes: r.consultasRestantes,
          fallosRestantes: r.fallosRestantes,
        })
    }
  } catch {
    deps.registrar('ASISTENTE_ERROR_INTERNO')
    return responder(500, { codigo: 'ERROR_INTERNO' })
  }
}
