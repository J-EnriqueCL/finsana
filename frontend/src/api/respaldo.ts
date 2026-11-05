import { get, post } from './http'

/**
 * Respaldo y restauración: rutas que existen SOLO en la app Android (no en el backend). Los selectores de archivo del sistema son
 * asíncronos: iniciar una operación devuelve 202 y se consulta `estado` hasta que termina.
 */

export type FaseRespaldo = 'INACTIVO' | 'ESPERANDO_SELECTOR' | 'PROCESANDO' | 'EXPORTADO' | 'VALIDADO' | 'RESTAURADO' | 'CANCELADO' | 'ERROR'

export interface ResumenDatos {
  activos: number
  deudas: number
  pasivos: number
  movimientos: number
  periodos: number
  saldosDeclarados: number
  analisis: number
  recomendaciones: number
}

export interface EstadoRespaldo {
  fase: FaseRespaldo
  mensaje: string | null
  /** Huella (SHA-256) del respaldo validado o exportado. */
  huella: string | null
  detalle: {
    creadoEn?: string
    esquema?: number
    bytes?: number
    /** Lo que trae el respaldo. */
    respaldo?: ResumenDatos
    /** Lo que hay ahora en la app. */
    actual?: ResumenDatos
    /** En una exportación: lo que se guardó. */
    resumen?: ResumenDatos
  } | null
}

/** Mientras la persona elige un archivo o la app procesa, hay que seguir consultando. */
export const esPendiente = (fase: FaseRespaldo) => fase === 'ESPERANDO_SELECTOR' || fase === 'PROCESANDO'

export const estadoRespaldo = () => get<EstadoRespaldo>('/respaldo/estado')
export const exportarRespaldo = () => post<EstadoRespaldo>('/respaldo/exportar')
export const elegirRespaldo = () => post<EstadoRespaldo>('/respaldo/restaurar/seleccionar')
export const cancelarRespaldo = () => post<EstadoRespaldo>('/respaldo/restaurar/cancelar')
/** Reemplaza TODOS los datos. La confirmación es explícita y debe llevar la huella del respaldo que se validó. */
export const confirmarRestauracion = (huella: string) => post<EstadoRespaldo>('/respaldo/restaurar/confirmar', { huella, confirmo: true })
