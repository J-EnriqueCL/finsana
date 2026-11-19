import type { NivelRiesgo, NivelSalud, ResumenPeriodo } from '../api/tipos'
import { mesAnterior } from '../util/formato'
import type { Tono } from './componentes'

/**
 * Ayudas de PRESENTACIÓN del rediseño. No calculan nada financiero: eligen un tono visual para un nivel que ya decidió el motor y ordenan
 * cifras que ya entregó la capa de datos. Convertir una cadena decimal a número es solo para dibujar; ese número nunca se muestra.
 */

export function tonoDeSalud(nivel: NivelSalud): Tono {
  return nivel === 'BUENA' || nivel === 'EXCELENTE' ? 'ok' : nivel === 'MEDIA' ? 'info' : 'alerta'
}

export function tonoDeRiesgo(nivel: NivelRiesgo): Tono {
  return nivel === 'BAJO' ? 'ok' : nivel === 'MEDIO' ? 'info' : 'alerta'
}

/** Los `cuantos` meses que terminan en `mes`, del más antiguo al más reciente. */
export function mesesDeLaTendencia(mes: string, cuantos = 6): string[] {
  const meses = [mes]
  while (meses.length < cuantos) meses.unshift(mesAnterior(meses[0]))
  return meses
}

export interface PuntoDeTendencia {
  mes: string
  /** Las cifras tal como las entregó la capa de datos (para la tabla de texto). */
  ingresos: string
  salidas: string
  resultado: string
  /** Solo para dibujar. */
  graficoIngresos: number
  graficoSalidas: number
  graficoResultado: number
  hayDatos: boolean
}

export function puntosDeTendencia(meses: string[], resumenes: Array<ResumenPeriodo | null>): PuntoDeTendencia[] {
  return meses.map((mes, i) => {
    const r = resumenes[i]
    return {
      mes,
      ingresos: r?.ingresosNetos ?? '0.00',
      salidas: r?.egresosTotales ?? '0.00',
      resultado: r?.excedente ?? '0.00',
      graficoIngresos: Number(r?.ingresosNetos ?? 0),
      graficoSalidas: Number(r?.egresosTotales ?? 0),
      graficoResultado: Number(r?.excedente ?? 0),
      hayDatos: !!r && r.cantidadMovimientos > 0,
    }
  })
}

/** La tendencia solo se dibuja si al menos DOS meses tienen movimientos: con uno solo no hay nada que comparar. */
export function hayTendencia(puntos: PuntoDeTendencia[]): boolean {
  return puntos.filter((p) => p.hayDatos).length >= 2
}
