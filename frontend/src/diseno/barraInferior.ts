import { useEffect, type RefObject } from 'react'

/**
 * El alto REAL de la barra inferior (celular). Con la letra grande del sistema la barra crece (al 150 % mide unos 135px en vez de 72px) y el WebView no deja saberlo
 * por CSS: ni `rem` ni `em` siguen ese aumento. Por eso se MIDE la barra y se publica como `--alto-barra`; el botón flotante, el margen del contenido y el pie usan esa
 * variable y nunca se encima con la barra. En PC la barra no es fija y se quita la variable (vale el 72px de la hoja de estilos). Solo presentación.
 */
export function aplicarAltoDeBarra(raiz: Pick<CSSStyleDeclaration, 'setProperty' | 'removeProperty'>, alto: number, barraFija: boolean): void {
  if (barraFija && alto > 0) raiz.setProperty('--alto-barra', `${Math.ceil(alto)}px`)
  else raiz.removeProperty('--alto-barra')
}

export function useAltoDeBarra(barra: RefObject<HTMLElement | null>): void {
  useEffect(() => {
    const el = barra.current
    if (!el || typeof ResizeObserver === 'undefined' || typeof window.matchMedia === 'undefined') return
    const celular = window.matchMedia('(max-width: 719px)')
    const medir = () => aplicarAltoDeBarra(document.documentElement.style, el.getBoundingClientRect().height, celular.matches)
    medir()
    const observador = new ResizeObserver(medir)
    observador.observe(el)
    celular.addEventListener('change', medir)
    return () => {
      observador.disconnect()
      celular.removeEventListener('change', medir)
      document.documentElement.style.removeProperty('--alto-barra')
    }
  }, [barra])
}
