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
  | 'FALTA_FECHA'
  | 'FUERA_DE_LISTA'

export interface TextoChat {
  lineas: string[]
  supuestos: string[]
  descargo: string
}

export interface MesOfrecido {
  etiqueta: string
  anio: number
  mes: number
}

/** Lo que el teléfono entendió de la pregunta. Las líneas ya vienen redactadas; el resto sirve para corregir o elegir el mes. */
export interface EntendidoChat {
  opcion: OpcionGuiada
  importe?: string
  /** Sin `anio` ni `mes`: falta el mes y hay que elegirlo. */
  anio?: number
  mes?: number
  lineas: string[]
  /** Tras cuántas líneas de la respuesta va el bloque. */
  despuesDe: number
  opcionesDeMes: MesOfrecido[]
}

export interface ResultadoChat {
  estado: 'LISTA'
  modo: ModoChat
  aviso: AvisoChat | null
  respuesta: TextoChat
  consultasRestantes: number | null
  fallosRestantes: number | null
  /** Solo cuando la respuesta pide el costo de un gasto: el mes ya resuelto por el calendario del teléfono. */
  pideCosto?: { anio: number; mes: number }
  entendido?: EntendidoChat
}

/** `200` con la respuesta ya lista (mensaje rechazado en el teléfono) o `202` con la tarea a consultar. */
export type InicioChat = ResultadoChat | { tarea: string }

export type EstadoTarea = { estado: 'PENDIENTE' } | ResultadoChat

export const esResultado = (x: InicioChat | EstadoTarea): x is ResultadoChat => (x as { estado?: unknown }).estado === 'LISTA'

/** El cuerpo es EXACTAMENTE `{texto}`: el teléfono ignora y rechaza cualquier otra clave. */
export const iniciarConsulta = (texto: string) => post<InicioChat>('/asistente/mensajes', { texto })

export const consultarTarea = (tarea: string) => get<EstadoTarea>(`/asistente/mensajes/${encodeURIComponent(tarea)}`)

// ---- modo guiado (sin red: no sale nada del teléfono; funciona con la cuota agotada o sin conexión) ----------------------------------------------------

export type OpcionGuiada = 'SIMULAR_GASTO' | 'RESOLVER_FECHA' | 'VIABILIDAD_GASTO'

export interface OpcionDeMenu {
  codigo: OpcionGuiada
  titulo: string
}

export interface MenuGuiado {
  opciones: OpcionDeMenu[]
}

/** Dentro de N meses, o un mes de calendario. Los números van como números JSON (enteros). */
export type FechaGuiada = { meses: number } | { anio: number; mes: number }

/** El importe viaja como CADENA decimal (regla del proyecto), nunca como número. */
export type SolicitudGuiada = (
  | { opcion: 'SIMULAR_GASTO'; importe: string; fecha: FechaGuiada }
  | { opcion: 'RESOLVER_FECHA'; fecha: FechaGuiada }
  /** Sin `importe` el teléfono informa lo disponible y pide el costo. */
  | { opcion: 'VIABILIDAD_GASTO'; importe?: string; fecha: FechaGuiada }
) & {
  /** Solo en los botones de mes de la conversación: la respuesta muestra «Entendí». */
  mesElegido?: true
}

export const menuGuiado = () => get<MenuGuiado>('/asistente/menu')

/** `200` con la misma forma que el chat (`modo` siempre `LOCAL`). Una entrada sin la forma exacta es `400` (el cliente ya la valida antes). */
export const consultaGuiada = (solicitud: SolicitudGuiada) => post<ResultadoChat>('/asistente/guiado', solicitud)
