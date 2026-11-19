import { useCarga } from '../components/ui'
import * as svc from '../api/servicios'
import { mesesDeLaTendencia, puntosDeTendencia, type PuntoDeTendencia } from './presentacion'

/**
 * El resumen de cada uno de los últimos meses (solo lecturas, tal como las entrega la capa de datos) para dibujar ingresos contra salidas. No suma ni
 * promedia nada. Un mes que no se pudo leer cuenta como sin datos y no impide ver los demás.
 */
export function useTendenciaMensual(mes: string | null, cuantos = 6) {
  return useCarga<PuntoDeTendencia[] | null>(async () => {
    if (!mes) return null
    const meses = mesesDeLaTendencia(mes, cuantos)
    const resumenes = await Promise.all(meses.map((m) => svc.resumenPeriodo(m).catch(() => null)))
    return puntosDeTendencia(meses, resumenes)
  }, [mes, cuantos])
}
