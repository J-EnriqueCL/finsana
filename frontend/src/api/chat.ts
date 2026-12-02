import { get, post } from './http'

/**
 * Cliente del chat financiero (Etapa 4, `docs/asistente-chat-etapa4.md` §3.A). Rutas que existen SOLO en la variante `prueba` de Android (capacidad
 * `asistente`). Nada de esto se guarda en el navegador: ni el texto, ni las respuestas, ni los avisos (el historial vive en memoria de la pantalla).
 *
 * La consulta al servicio puede tardar decenas de segundos, así que el puente no espera: `POST` devuelve una TAREA (202) y la pantalla pregunta por ella.
 */

export type ModoChat = 'MODELO' | 'LOCAL'

/** Por qué una respuesta no es el resultado normal de una herramienta (los valores exactos del lado de Android). */
export type AvisoChat =
  | 'MENSAJE_RECHAZADO'
  | 'CUOTA_CONSULTAS'
  | 'CUOTA_FALLOS'
  | 'SIN_RED'
  | 'SESION'
  | 'SERVICIO_NO_DISPONIBLE'
  | 'RESPUESTA_INVALIDA'

export interface TextoChat {
  lineas: string[]
  supuestos: string[]
  descargo: string
}

export interface ResultadoChat {
  estado: 'LISTA'
  modo: ModoChat
  aviso: AvisoChat | null
  respuesta: TextoChat
  consultasRestantes: number | null
  fallosRestantes: number | null
}

/** `200` con la respuesta ya lista (mensaje rechazado en el teléfono) o `202` con la tarea a consultar. */
export type InicioChat = ResultadoChat | { tarea: string }

export type EstadoTarea = { estado: 'PENDIENTE' } | ResultadoChat

export const esResultado = (x: InicioChat | EstadoTarea): x is ResultadoChat => (x as { estado?: unknown }).estado === 'LISTA'

/** El cuerpo es EXACTAMENTE `{texto}`: el teléfono ignora y rechaza cualquier otra clave. */
export const iniciarConsulta = (texto: string) => post<InicioChat>('/asistente/mensajes', { texto })

export const consultarTarea = (tarea: string) => get<EstadoTarea>(`/asistente/mensajes/${encodeURIComponent(tarea)}`)
