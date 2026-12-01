// Nucleo del proxy del asistente: valida la pregunta, aplica las cuotas, llama al proveedor y normaliza lo que propone el modelo. TypeScript puro: las cuotas
// (la base), el proveedor (Gemini) y el reloj se INYECTAN, asi se prueba entero sin red ni base de datos.
//
// Lo que el servicio sabe de una persona: SOLO el identificador ofuscado (derivado de la sesion) y dos contadores diarios. No guarda ni registra la pregunta,
// la respuesta, el correo ni el UID.

import { CONSULTAS_POR_DIA, FALLOS_POR_DIA } from './cuotas.ts'
import type { Cuotas } from './cuotas.ts'
import { diaDeNegocio } from './dia.ts'
import { aplicarFechaCalendario, mesDeNegocio } from './fecha-calendario.ts'
import { idOfuscado } from './identificador.ts'
import { normalizarPropuesta } from './propuesta.ts'
import type { Propuesta } from './propuesta.ts'
import { validarPregunta } from './pregunta.ts'
import type { MotivoPregunta } from './pregunta.ts'
import { ErrorDeProveedor } from './proveedor.ts'
import type { ProveedorDeModelo, TipoDeFallo, UsoDeTokens } from './proveedor.ts'

export interface Dependencias {
  cuotas: Cuotas
  proveedor: ProveedorDeModelo
  ahora: () => Date
}

export type Resultado =
  | { tipo: 'PROPUESTA'; propuesta: Propuesta; consultasRestantes: number; fallosRestantes: number; uso: UsoDeTokens | null }
  | { tipo: 'PREGUNTA_INVALIDA'; motivo: MotivoPregunta }
  | { tipo: 'CUOTA_AGOTADA'; motivo: 'CONSULTAS' | 'FALLOS' }
  | { tipo: 'FALLO'; fallo: TipoDeFallo; estadoHttp: number | null }

/**
 * Orden: 1) se valida la pregunta (una pregunta invalida no gasta ninguna cuota); 2) se reserva UNA consulta del dia de forma atomica; 3) se llama al
 * proveedor; 4) se normaliza lo que propone. Si 3 o 4 fallan, la consulta se devuelve y se cuenta un fallo, SALVO el limite del proveedor (429): la
 * consulta se devuelve y NO se cuenta ningun fallo (es un limite de la clave compartida, no de la persona).
 * `uid` es el de la sesion de Supabase: este servicio nunca acepta un identificador enviado por el cliente.
 */
export async function procesarConsulta(entrada: { uid: string; pregunta: unknown; variante?: string }, deps: Dependencias): Promise<Resultado> {
  const validada = validarPregunta(entrada.pregunta)
  if (!validada.ok) return { tipo: 'PREGUNTA_INVALIDA', motivo: validada.motivo }

  const id = await idOfuscado(entrada.uid)
  const dia = diaDeNegocio(deps.ahora())
  const reserva = await deps.cuotas.reservar(id, dia)
  if (reserva.estado === 'FALLOS_AGOTADOS') return { tipo: 'CUOTA_AGOTADA', motivo: 'FALLOS' }
  if (reserva.estado === 'CONSULTAS_AGOTADAS') return { tipo: 'CUOTA_AGOTADA', motivo: 'CONSULTAS' }

  let fallo: TipoDeFallo | null = null
  let estadoHttp: number | null = null
  let propuesta: Propuesta | null = null
  let uso: UsoDeTokens | null = null
  try {
    const r = await deps.proveedor.proponer(validada.pregunta, entrada.variante === undefined ? undefined : { variante: entrada.variante })
    uso = r.uso
    propuesta = normalizarPropuesta(r.propuesta)
    if (propuesta === null) fallo = 'RESPUESTA_INVALIDA'
    // Una fecha de calendario en la pregunta («marzo de 2027») la calcula el codigo, no el modelo; si no se puede, queda fuera_de_lista (no es un fallo).
    else propuesta = aplicarFechaCalendario(validada.pregunta, propuesta, mesDeNegocio(deps.ahora()))
  } catch (e) {
    // Cualquier error se reduce a un codigo fijo (y, si lo hay, al numero de estado HTTP): su mensaje podria llevar texto de la pregunta o de la respuesta.
    fallo = e instanceof ErrorDeProveedor ? e.tipo : 'PROVEEDOR'
    estadoHttp = e instanceof ErrorDeProveedor ? e.estadoHttp : null
  }
  if (fallo !== null || propuesta === null) {
    const tipo = fallo ?? 'PROVEEDOR'
    if (tipo === 'LIMITE_PROVEEDOR') await deps.cuotas.devolverConsulta(id, dia)
    else await deps.cuotas.registrarFallo(id, dia)
    return { tipo: 'FALLO', fallo: tipo, estadoHttp }
  }
  return {
    tipo: 'PROPUESTA',
    propuesta,
    consultasRestantes: CONSULTAS_POR_DIA - reserva.consultas,
    fallosRestantes: FALLOS_POR_DIA - reserva.fallos,
    uso,
  }
}
