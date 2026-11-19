import { useEffect, useState } from 'react'
import { EVENTO_TEMA } from './tema'

/** Colores de las gráficas. Salen de los tokens de `styles.css` (`--g-*`) para adaptarse al tema; estos son el respaldo (tema claro). */
export interface ColoresDeGrafica {
  ingreso: string
  salida: string
  resultado: string
  rejilla: string
  eje: string
  superficie: string
  texto: string
}

export const COLORES_CLAROS: ColoresDeGrafica = {
  ingreso: '#047857',
  salida: '#b45309',
  resultado: '#1d4ed8',
  rejilla: '#d5dedb',
  eje: '#5b6b68',
  superficie: '#ffffff',
  texto: '#14201e',
}

export function leerColoresDeGrafica(): ColoresDeGrafica {
  if (typeof document === 'undefined' || typeof getComputedStyle === 'undefined') return COLORES_CLAROS
  const estilo = getComputedStyle(document.documentElement)
  const v = (token: string, respaldo: string) => estilo.getPropertyValue(token).trim() || respaldo
  return {
    ingreso: v('--g-ingreso', COLORES_CLAROS.ingreso),
    salida: v('--g-salida', COLORES_CLAROS.salida),
    resultado: v('--g-resultado', COLORES_CLAROS.resultado),
    rejilla: v('--g-rejilla', COLORES_CLAROS.rejilla),
    eje: v('--g-eje', COLORES_CLAROS.eje),
    superficie: v('--superficie', COLORES_CLAROS.superficie),
    texto: v('--texto', COLORES_CLAROS.texto),
  }
}

/** Los colores vigentes; se vuelven a leer cuando cambia el tema (manual o del sistema). */
export function useColoresDeGrafica(): ColoresDeGrafica {
  const [colores, setColores] = useState<ColoresDeGrafica>(leerColoresDeGrafica)
  useEffect(() => {
    const releer = () => setColores(leerColoresDeGrafica())
    releer()
    window.addEventListener(EVENTO_TEMA, releer)
    return () => window.removeEventListener(EVENTO_TEMA, releer)
  }, [])
  return colores
}
