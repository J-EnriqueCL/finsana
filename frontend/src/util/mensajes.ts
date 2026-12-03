import { ApiError } from '../api/http'
import type { FuenteReferencia } from '../api/tipos'
import { mostrarMes } from './formato'

/**
 * Mensajes concretos para lo que falta o falla al analizar un mes. Los códigos técnicos (`GASTO_REFERENCIA_CERO`...) se conservan
 * en «Detalles técnicos»; aquí solo se decide cómo explicarlos y qué hacer. Distinguen: dato ausente, cero confirmado, dato inválido,
 * error de guardado o lectura y limitación del modelo.
 */

export type DestinoAccion = 'MOVIMIENTOS' | 'SALDOS' | 'GASTOS' | 'CERRAR' | 'PERIODOS'

export interface ExplicacionMotivo {
  codigo: string
  titulo: string
  detalle: string
  accion?: { texto: string; destino: DestinoAccion }
}

export interface ContextoMotivo {
  mes: string
  fuente?: FuenteReferencia
  /** Meses del historial de referencia, ya escritos («julio, agosto y septiembre»). */
  mesesHistorial?: string
}

export function explicarMotivo(codigo: string, c: ContextoMotivo): ExplicacionMotivo {
  const mes = mostrarMes(c.mes)
  switch (codigo) {
    case 'PERIODO_NO_CERRADO':
      return {
        codigo,
        titulo: `${mes} todavía está abierto`,
        detalle: 'El análisis se hace sobre un mes cerrado: así sabemos que ya registraste todo lo de ese mes.',
        accion: { texto: 'Cerrar el mes', destino: 'CERRAR' },
      }
    case 'SALDOS_NO_DECLARADOS':
      return {
        codigo,
        titulo: 'Faltan tus datos al cierre del mes',
        detalle: `Necesitamos lo que tenías y lo que debías el último día de ${mes}.`,
        accion: { texto: 'Completar los datos al cierre', destino: 'SALDOS' },
      }
    case 'SALDOS_NO_SON_DEL_CIERRE_DEL_MES':
      return {
        codigo,
        titulo: 'Los datos guardados no son del último día del mes',
        detalle: `Para analizar ${mes} deben ser los del último día de ese mes.`,
        accion: { texto: 'Volver a declarar los datos al cierre', destino: 'SALDOS' },
      }
    case 'SALDOS_REQUIEREN_RECONFIRMACION':
      return {
        codigo,
        titulo: 'Reabriste el mes: confirma de nuevo tus datos al cierre',
        detalle: 'Tus datos se conservan, pero después de reabrir hay que revisarlos y confirmarlos otra vez.',
        accion: { texto: 'Revisar y confirmar', destino: 'SALDOS' },
      }
    case 'INGRESOS_NETOS_CERO':
      return {
        codigo,
        titulo: `No hay dinero que entra registrado en ${mes}`,
        detalle:
          'Sin ingresos no se puede calcular qué parte de tu dinero queda cada mes ni cuánto pesan tus deudas. Si sí tuviste ingresos, regístralos (si el mes está cerrado, primero hay que reabrirlo).',
        accion: { texto: 'Ver movimientos', destino: 'MOVIMIENTOS' },
      }
    case 'SIN_REFERENCIA_DE_GASTO':
      return {
        codigo,
        titulo: 'No podemos calcular cuánto dura tu reserva',
        detalle: 'Falta una referencia válida de gastos mensuales: cuánto necesitas al mes para lo básico.',
        accion: { texto: 'Revisar gastos básicos', destino: 'GASTOS' },
      }
    case 'GASTO_REFERENCIA_CERO':
      return c.fuente === 'PROMEDIO_TRES_MESES_CERRADOS'
        ? {
            codigo,
            titulo: 'No podemos calcular cuánto dura tu reserva',
            detalle:
              `Para ${mes} el modelo usa el promedio de ${c.mesesHistorial ?? 'los tres meses anteriores'}, porque los tres están cerrados, ` +
              'y ese promedio de gastos básicos más tus pagos mensuales de deuda es cero. Mientras esos meses sigan cerrados se usa ese ' +
              'promedio aunque escribas un estimado. Para usar tu propia estimación habría que reabrir alguno de esos meses.',
            accion: { texto: 'Ir a Cerrar mes y saldos', destino: 'PERIODOS' },
          }
        : {
            codigo,
            titulo: 'No podemos calcular cuánto dura tu reserva',
            detalle:
              'Tus gastos básicos mensuales y tus pagos mensuales de deuda suman cero. Si de verdad no tienes gastos básicos, el modelo no ' +
              'puede calcular la cobertura; si sí los tienes, corrige tu estimación.',
            accion: { texto: 'Revisar gastos básicos', destino: 'GASTOS' },
          }
    case 'ACTIVOS_TOTALES_CERO':
      return { codigo, titulo: 'No hay activos registrados', detalle: 'Este dato complementario no se pudo calcular; no impide el análisis.' }
    default:
      return { codigo, titulo: 'Falta un dato para analizar', detalle: 'Revisa los detalles técnicos.' }
  }
}

/** Códigos de los motivos que devolvió el servidor en un `DATOS_INSUFICIENTES` (vienen en `detalles[].campo`). */
export function motivosDeError(error: ApiError): string[] {
  return error.codigo === 'DATOS_INSUFICIENTES' ? error.detalles.map((d) => d.campo) : []
}

/** El servidor respondió con un rechazo de datos o de estado (4xx): la operación se rechazó antes de cambiar nada. */
export function fueRechazada(error: ApiError): boolean {
  return error.estado >= 400 && error.estado < 500
}

export type Operacion = 'guardar' | 'cerrar' | 'analizar'

const VERBO: Record<Operacion, { infinitivo: string; pasado: string }> = {
  guardar: { infinitivo: 'guardar los datos', pasado: 'se guardaron' },
  cerrar: { infinitivo: 'cerrar el mes', pasado: 'se cerró el mes' },
  analizar: { infinitivo: 'generar el análisis', pasado: 'se generó el análisis' },
}

/**
 * Qué decirle a la persona cuando una operación de escritura falla. Solo se afirma «no se cambió nada» cuando el servidor rechazó la
 * operación (4xx). Con un error del servidor o sin respuesta no hay garantía de que no haya cambios parciales: se dice y se pide
 * revisar el estado antes de reintentar. Nunca se repite una escritura automáticamente.
 */
export function fraseFallo(error: ApiError, operacion: Operacion): string {
  const v = VERBO[operacion]
  if (fueRechazada(error)) return `No se pudo ${v.infinitivo}. ${error.message} No se hizo ningún cambio con este intento.`
  return (
    `No pudimos confirmar si ${v.pasado}: no recibimos una respuesta clara. ` +
    'Revisamos el estado actual abajo; reintenta solo si todavía falta.'
  )
}
