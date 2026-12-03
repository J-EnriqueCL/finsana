import { useEffect, type RefObject } from 'react'

/**
 * El texto del centro de la dona (el total y su rótulo) no se mete en el anillo; el total, además, no se parte. Sus tamaños base salen del largo del importe (`tamanoDelTotal`), pero con la letra grande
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

/** Un renglón de texto del centro: la mitad de su ancho y la distancia desde el centro de su caja hasta el borde exterior de las letras (positiva = hacia el anillo). */
export interface Renglon {
  medioAncho: number
  borde: number
}

/**
 * Escala (entre 0 y 1) para que todos los renglones de una caja de texto queden dentro del hueco al achicarla desde su propio centro. `desplazamiento` es la
 * distancia vertical entre el centro de la dona y el centro de la caja. Si ya cabe, 1. Si no se puede saber o la caja está fuera del hueco aunque se achicara del
 * todo, 1 (no se toca).
 */
export function escalaDeRenglones(renglones: Renglon[], desplazamiento: number, radio: number): number {
  const d = Math.abs(desplazamiento)
  const r = radio - AIRE
  if (!(r > 0) || !(d < r)) return 1
  let escala = 1
  for (const { medioAncho: a, borde: b } of renglones) {
    if (!(a > 0) || !Number.isFinite(b) || Math.hypot(a, d + b) <= r) continue
    // (k·a)² + (d + k·b)² = r², la raíz positiva
    const k = (-d * b + Math.sqrt(d * d * b * b - (a * a + b * b) * (d * d - r * r))) / (a * a + b * b)
    escala = Math.min(escala, k)
  }
  return Math.floor(escala * 1000) / 1000
}

/** El total es un solo renglón: sus esquinas quedan a medio alto de cifras del centro de su caja. */
export function escalaDelTotal(m: { ancho: number; letra: number; desplazamiento: number; radio: number }): number {
  const borde = (m.letra * ALTO_DE_CIFRAS) / 2
  return borde > 0 ? escalaDeRenglones([{ medioAncho: m.ancho / 2, borde }], m.desplazamiento, m.radio) : 1
}

/** Los renglones del rótulo tal como están dibujados (sin escala aplicada). */
function renglonesDe(caja: HTMLElement, desplazamiento: number): Renglon[] {
  const rango = document.createRange()
  rango.selectNodeContents(caja)
  const marco = caja.getBoundingClientRect()
  const cx = marco.left + marco.width / 2
  const cy = marco.top + marco.height / 2
  const medioAlto = (parseFloat(getComputedStyle(caja).fontSize) * ALTO_DE_CIFRAS) / 2
  const haciaFuera = desplazamiento < 0 ? -1 : 1
  return Array.from(rango.getClientRects(), (x) => ({
    medioAncho: Math.max(Math.abs(x.left - cx), Math.abs(x.right - cx)),
    borde: haciaFuera * (x.top + x.height / 2 - cy) + medioAlto,
  }))
}

export function useAjusteDelTotal(grafico: RefObject<HTMLElement | null>, total: RefObject<HTMLElement | null>, texto: string): void {
  useEffect(() => {
    const g = grafico.current
    const t = total.current
    const centro = t?.parentElement
    if (!g || !t || !centro || typeof ResizeObserver === 'undefined') return
    const rotulo = t.previousElementSibling as HTMLElement | null
    const desde = (el: HTMLElement) => el.offsetTop + el.offsetHeight / 2 - centro.clientHeight / 2
    const aplicar = (el: HTMLElement, k: number) => {
      el.style.transform = k < 1 ? `scale(${k})` : ''
    }
    const medir = () => {
      const radio = radioDelHueco(g.clientWidth, g.clientHeight)
      aplicar(t, escalaDelTotal({ ancho: t.offsetWidth, letra: parseFloat(getComputedStyle(t).fontSize), desplazamiento: desde(t), radio }))
      if (rotulo) {
        aplicar(rotulo, 1) // los renglones se miden sin la escala anterior
        aplicar(rotulo, escalaDeRenglones(renglonesDe(rotulo, desde(rotulo)), desde(rotulo), radio))
      }
    }
    medir()
    // la escala no cambia las medidas de la disposición, así que observar no entra en bucle
    const observador = new ResizeObserver(medir)
    for (const el of [g, ...Array.from(centro.children)]) observador.observe(el)
    return () => {
      observador.disconnect()
      t.style.transform = ''
      if (rotulo) rotulo.style.transform = ''
    }
  }, [grafico, total, texto])
}
