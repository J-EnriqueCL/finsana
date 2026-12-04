import { useLayoutEffect, useState, type RefObject } from 'react'

/**
 * V3: la pestaña central de chat solo se muestra si con ella caben los rótulos de la barra inferior (con la letra grande del sistema no se puede saber por
 * CSS: se mide). Si alguna palabra quedaría partida o un rótulo se sale, el chat queda accesible por la tarjeta de Inicio.
 */
export interface MedidaDeRotulo {
  texto: string
  renglones: number
  desborda: boolean
}

export function rotulosCaben(medidas: readonly MedidaDeRotulo[]): boolean {
  return medidas.every((m) => !m.desborda && m.renglones <= m.texto.trim().split(/\s+/).length)
}

function medir(barra: HTMLElement): MedidaDeRotulo[] {
  return [...barra.querySelectorAll<HTMLElement>('a > span')].map((s) => {
    const rango = document.createRange()
    rango.selectNodeContents(s)
    const enlace = s.parentElement as HTMLElement
    const r = rango.getBoundingClientRect()
    const e = enlace.getBoundingClientRect()
    return {
      texto: s.textContent ?? '',
      renglones: new Set([...rango.getClientRects()].map((q) => Math.round(q.top))).size,
      desborda: r.left < e.left - 0.5 || r.right > e.right + 0.5,
    }
  })
}

export function usePestanaQueCabe(barra: RefObject<HTMLElement | null>, hayPestana: boolean): boolean {
  const [cabe, setCabe] = useState(true)
  const [ancho, setAncho] = useState(0)
  useLayoutEffect(() => {
    if (!hayPestana || typeof window === 'undefined') return
    const alCambiar = () => {
      setCabe(true)
      setAncho(window.innerWidth)
    }
    window.addEventListener('resize', alCambiar)
    return () => window.removeEventListener('resize', alCambiar)
  }, [hayPestana])
  useLayoutEffect(() => {
    const el = barra.current
    if (!hayPestana || !cabe || !el) return
    if (!rotulosCaben(medir(el))) setCabe(false)
  }, [barra, hayPestana, cabe, ancho])
  return hayPestana && cabe
}
