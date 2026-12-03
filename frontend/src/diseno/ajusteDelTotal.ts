import { useEffect, type RefObject } from 'react'

/**
 * El total del centro de la dona no se parte ni se mete en el anillo. Sus tamaños base salen del largo del importe (`tamanoDelTotal`), pero con la letra grande
 * del sistema el texto crece y el hueco no: el WebView no deja saberlo por CSS. Por eso se MIDE el texto y, solo si no cabe en el círculo interior, se achica con
 * una escala. Nunca se agranda y, cuando cabe, no se toca. Solo presentación.
 */

/** Radio interior de la dona como porcentaje del exterior (lo usa el dibujo y este ajuste). */
export const HUECO_PORCENTAJE = 62
/** Margen que Recharts deja a cada lado del dibujo (valor por omisión de `PieChart`). */
const MARGEN_DEL_DIBUJO = 5
/** Separación mínima entre las cifras y el anillo. */
const AIRE = 2
/** Alto de las cifras respecto del tamaño de letra. */
const ALTO_DE_CIFRAS = 0.7

export function radioDelHueco(anchoDelGrafico: number, altoDelGrafico: number): number {
  return (HUECO_PORCENTAJE / 100) * Math.max(0, (Math.min(anchoDelGrafico, altoDelGrafico) - 2 * MARGEN_DEL_DIBUJO) / 2)
}

/**
 * Escala (entre 0 y 1) para que las cuatro esquinas de las cifras queden dentro del hueco. `desplazamiento` es la distancia vertical entre el centro de la dona y
 * el centro del texto (está debajo del rótulo). Si ya cabe, 1. Si no se puede saber o el texto está fuera del hueco aunque se achicara del todo, 1 (no se toca).
 */
export function escalaDelTotal(m: { ancho: number; letra: number; desplazamiento: number; radio: number }): number {
  const a = m.ancho / 2
  const b = (m.letra * ALTO_DE_CIFRAS) / 2
  const d = Math.abs(m.desplazamiento)
  const r = m.radio - AIRE
  if (!(a > 0 && b > 0 && r > 0) || d >= r) return 1
  if (Math.hypot(a, d + b) <= r) return 1
  // (k·a)² + (d + k·b)² = r², la raíz positiva
  const k = (-d * b + Math.sqrt(d * d * b * b - (a * a + b * b) * (d * d - r * r))) / (a * a + b * b)
  return Math.floor(Math.min(1, k) * 1000) / 1000
}

export function useAjusteDelTotal(grafico: RefObject<HTMLElement | null>, total: RefObject<HTMLElement | null>, texto: string): void {
  useEffect(() => {
    const g = grafico.current
    const t = total.current
    const centro = t?.parentElement
    if (!g || !t || !centro || typeof ResizeObserver === 'undefined') return
    const medir = () => {
      const k = escalaDelTotal({
        ancho: t.offsetWidth,
        letra: parseFloat(getComputedStyle(t).fontSize),
        desplazamiento: t.offsetTop + t.offsetHeight / 2 - centro.clientHeight / 2,
        radio: radioDelHueco(g.clientWidth, g.clientHeight),
      })
      t.style.transform = k < 1 ? `scale(${k})` : ''
    }
    medir()
    // la escala no cambia las medidas de la disposición, así que observar no entra en bucle
    const observador = new ResizeObserver(medir)
    for (const el of [g, ...Array.from(centro.children)]) observador.observe(el)
    return () => {
      observador.disconnect()
      t.style.transform = ''
    }
  }, [grafico, total, texto])
}
