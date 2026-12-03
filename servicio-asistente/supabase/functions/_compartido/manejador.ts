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
  /**
   * Modo EXPERIMENTOS (`ASISTENTE_EXPERIMENTOS=1`; apagado por omision): permite elegir la variante del prompt con la cabecera `X-Variante-Prompt` y
   * devuelve el uso de tokens (solo numeros) en la respuesta. Solo para medir con el modelo real; nunca debe estar encendido en produccion.
   */
  experimentos?: boolean
}

/** Tamano maximo del cuerpo: una pregunta de 500 caracteres cabe de sobra. */
export const CUERPO_MAXIMO = 4096

export function responder(estado: number, cuerpo?: unknown): Response {
  return new Response(cuerpo === undefined ? null : JSON.stringify(cuerpo), {
    status: estado,
    headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
  })
}

/** Solo letras minusculas y digitos (hasta 8): el nombre de una variante del prompt. Otra cosa se ignora. */
const varianteDeLaCabecera = (req: Request): string | undefined => {
  const v = req.headers.get('X-Variante-Prompt')
  return v !== null && /^[a-z0-9]{1,8}$/.test(v) ? v : undefined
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

    const variante = deps.experimentos === true ? varianteDeLaCabecera(req) : undefined
    const r = await procesarConsulta({ uid, pregunta: cuerpo.pregunta, variante }, deps)
    switch (r.tipo) {
      case 'PREGUNTA_INVALIDA':
        deps.registrar('ASISTENTE_PREGUNTA_INVALIDA')
        return responder(422, { codigo: 'PREGUNTA_INVALIDA', motivo: r.motivo })
      case 'CUOTA_AGOTADA':
        deps.registrar('ASISTENTE_CUOTA_AGOTADA')
        return responder(429, { codigo: 'CUOTA_AGOTADA', motivo: r.motivo })
      case 'FALLO':
        deps.registrar(`ASISTENTE_FALLO_${r.fallo}`)
        // El limite del proveedor (429) no es un fallo de la persona: 503, sin gastar ni su consulta ni su cuota de fallos.
        if (r.fallo === 'LIMITE_PROVEEDOR') return responder(503, { codigo: 'PROVEEDOR_SATURADO', estadoProveedor: r.estadoHttp })
        return responder(502, { codigo: 'FALLO_DEL_PROVEEDOR', fallo: r.fallo, estadoProveedor: r.estadoHttp })
      case 'PROPUESTA':
        deps.registrar('ASISTENTE_OK')
        return responder(200, {
          herramienta: r.propuesta.herramienta,
          parametros: r.propuesta.parametros,
          consultasRestantes: r.consultasRestantes,
          fallosRestantes: r.fallosRestantes,
          ...(deps.experimentos === true && r.uso !== null ? { uso: r.uso } : {}),
        })
    }
  } catch {
    deps.registrar('ASISTENTE_ERROR_INTERNO')
    return responder(500, { codigo: 'ERROR_INTERNO' })
  }
}
