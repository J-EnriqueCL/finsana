import { useEffect, type RefObject } from 'react'

/**
 * La leyenda de las donas con letra grande: cuando en la fila de siempre no caben el nombre y el importe, el importe BAJA a un segundo renglón. «No caber» es que
 * una palabra del nombre quede partida o que el importe ocupe más de un renglón; un nombre de varias palabras que pasa entero a otra línea sí cabe. El WebView
 * no deja saberlo por CSS, así que se MIDE cada fila con la disposición normal y solo entonces se le pone la clase. Si cabe, no cambia nada. Solo presentación.
 */
export const CLASE_EN_DOS_RENGLONES = 'en-dos-renglones'

export interface MedidaDeFila {
  palabraPartida: boolean
  renglonesDelImporte: number
}

export const filaNoCabe = (m: MedidaDeFila): boolean => m.palabraPartida || m.renglonesDelImporte > 1

/** Cuántos renglones ocupa un tramo de texto dibujado. */
function renglonesDe(rango: Range): number {
  return new Set(Array.from(rango.getClientRects(), (r) => Math.round(r.top))).size
}

function hayPalabraPartida(caja: Element): boolean {
  const texto = caja.firstChild
  if (!texto || texto.nodeType !== Node.TEXT_NODE) return false
  const rango = document.createRange()
  for (const palabra of (texto.textContent ?? '').matchAll(/\S+/g)) {
    rango.setStart(texto, palabra.index)
    rango.setEnd(texto, palabra.index + palabra[0].length)
    if (renglonesDe(rango) > 1) return true
  }
  return false
}

function medirFila(fila: Element): MedidaDeFila {
  const [, nombre, importe] = Array.from(fila.children)
  const rango = document.createRange()
  rango.selectNodeContents(importe)
  return { palabraPartida: hayPalabraPartida(nombre), renglonesDelImporte: renglonesDe(rango) }
}

export function useLeyendaQueCabe(lista: RefObject<HTMLElement | null>, contenido: string): void {
  useEffect(() => {
    const ul = lista.current
    if (!ul || typeof ResizeObserver === 'undefined') return
    const filas = () => Array.from(ul.querySelectorAll('button'))
    const medir = () => {
      for (const fila of filas()) {
        fila.classList.remove(CLASE_EN_DOS_RENGLONES) // se mide siempre la disposición normal
        if (filaNoCabe(medirFila(fila))) fila.classList.add(CLASE_EN_DOS_RENGLONES)
      }
    }
    medir()
    // solo cambios de ANCHO: poner la clase cambia el alto de la lista y no debe volver a disparar la medición
    let ancho = ul.clientWidth
    const observador = new ResizeObserver(() => {
      if (ul.clientWidth === ancho) return
      ancho = ul.clientWidth
      medir()
    })
    observador.observe(ul)
    return () => {
      observador.disconnect()
      for (const fila of filas()) fila.classList.remove(CLASE_EN_DOS_RENGLONES)
    }
  }, [lista, contenido])
}
