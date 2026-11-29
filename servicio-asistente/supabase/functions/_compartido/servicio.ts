// Nucleo del proxy del asistente: valida la pregunta, aplica las cuotas, llama al proveedor y normaliza lo que propone el modelo. TypeScript puro: las cuotas
// (la base), el proveedor (Gemini) y el reloj se INYECTAN, asi se prueba entero sin red ni base de datos.
//
// Lo que el servicio sabe de una persona: SOLO el identificador ofuscado (derivado de la sesion) y dos contadores diarios. No guarda ni registra la pregunta,
// la respuesta, el correo ni el UID.

import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from './cuotas.ts'
import type { Cuotas } from './cuotas.ts'
import { diaDeNegocio } from './dia.ts'
import { idOfuscado } from './identificador.ts'
import { normalizarPropuesta } from './propuesta.ts'
import type { Propuesta } from './propuesta.ts'
import { validarPregunta } from './pregunta.ts'
import type { MotivoPregunta } from './pregunta.ts'
import { ErrorDeProveedor } from './proveedor.ts'
import type { ProveedorDeModelo, TipoDeFallo } from './proveedor.ts'

export interface Dependencias {
  cuotas: Cuotas
  proveedor: ProveedorDeModelo
  ahora: () => Date
}

export type Resultado =
  | { tipo: 'PROPUESTA'; propuesta: Propuesta; consultasRestantes: number; fallosRestantes: number }
  | { tipo: 'PREGUNTA_INVALIDA'; motivo: MotivoPregunta }
  | { tipo: 'CUOTA_AGOTADA'; motivo: 'CONSULTAS' | 'FALLOS' }
  | { tipo: 'FALLO'; fallo: TipoDeFallo }

/**
 * Orden: 1) se valida la pregunta (una pregunta invalida no gasta ninguna cuota); 2) se reserva UNA consulta del dia de forma atomica; 3) se llama al
 * proveedor; 4) se normaliza lo que propone. Si 3 o 4 fallan, la consulta se devuelve y se cuenta un fallo.
 * `uid` es el de la sesion de Supabase: este servicio nunca acepta un identificador enviado por el cliente.
 */
export async function procesarConsulta(entrada: { uid: string; pregunta: unknown }, deps: Dependencias): Promise<Resultado> {
  const validada = validarPregunta(entrada.pregunta)
  if (!validada.ok) return { tipo: 'PREGUNTA_INVALIDA', motivo: validada.motivo }

  const id = await idOfuscado(entrada.uid)
  const dia = diaDeNegocio(deps.ahora())
  const reserva = await deps.cuotas.reservar(id, dia)
  if (reserva.estado === 'FALLOS_AGOTADOS') return { tipo: 'CUOTA_AGOTADA', motivo: 'FALLOS' }
  if (reserva.estado === 'CONSULTAS_AGOTADAS') return { tipo: 'CUOTA_AGOTADA', motivo: 'CONSULTAS' }

  let fallo: TipoDeFallo | null = null
  let propuesta: Propuesta | null = null
  try {
    const cruda = await deps.proveedor.proponer(validada.pregunta)
    propuesta = normalizarPropuesta(cruda)
    if (propuesta === null) fallo = 'RESPUESTA_INVALIDA'
  } catch (e) {
    // Cualquier error se reduce a un codigo fijo: su mensaje podria llevar texto de la pregunta o de la respuesta.
    fallo = e instanceof ErrorDeProveedor ? e.tipo : 'PROVEEDOR'
  }
  if (fallo !== null || propuesta === null) {
    await deps.cuotas.registrarFallo(id, dia)
    return { tipo: 'FALLO', fallo: fallo ?? 'PROVEEDOR' }
  }
  return {
    tipo: 'PROPUESTA',
    propuesta,
    consultasRestantes: CONSULTAS_POR_DIA - reserva.consultas,
    fallosRestantes: FALLOS_POR_DIA - reserva.fallos,
  }
}
