import { get, post } from './http'

/**
 * Exportación legible, cifrado opcional y recordatorios (alcance B, S2). Rutas que existen SOLO en la variante comercial. Funcionan sin derecho, sin red y
 * sin Google. Los selectores de archivo del sistema son asíncronos: iniciar una operación devuelve 202 y se consulta `estado` hasta que termina.
 */

export type FaseExportacion = 'INACTIVO' | 'ESPERANDO_SELECTOR' | 'PROCESANDO' | 'EXPORTADO' | 'CANCELADO' | 'ERROR'
export type MotivoRecordatorio = 'PRIMER_ACCESO' | 'PERIODICO'

export interface UltimaExportacion {
  en: string
  tipo: string | null
  cifrada: boolean | null
}

export interface EstadoExportacion {
  fase: FaseExportacion
  mensaje: string | null
  detalle: { tipo?: string; cifrada?: boolean; bytes?: number; resumen?: Record<string, number> } | null
  /** Solo en `GET /exportacion/estado`. */
  ultima?: UltimaExportacion | null
  diasDesdeUltima?: number | null
  recordar?: boolean
  motivo?: MotivoRecordatorio | null
}

export const esPendiente = (fase: FaseExportacion) => fase === 'ESPERANDO_SELECTOR' || fase === 'PROCESANDO'

export const estadoExportacion = () => get<EstadoExportacion>('/exportacion/estado')
/** `contrasena` vacía o `null` = sin cifrar; si no, de 8 a 128 caracteres. */
export const exportarLegible = (contrasena: string | null) => post<EstadoExportacion>('/exportacion/legible', { contrasena })
export const descifrarExportacion = (contrasena: string) => post<EstadoExportacion>('/exportacion/descifrar', { contrasena })
export const cancelarExportacion = () => post<EstadoExportacion>('/exportacion/cancelar')
export const posponerRecordatorio = () => post<void>('/exportacion/recordatorio/posponer')
/** Anota un respaldo YA exportado (el lado nativo lo confirma con la huella). */
export const registrarRespaldoHecho = (huella: string) => post<void>('/exportacion/respaldo-registrado', { huella })
