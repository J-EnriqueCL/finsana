import { useCallback, useEffect, useState } from 'react'

/**
 * Tema de la interfaz: «sistema» (sigue al teléfono), «claro» u «oscuro». Es solo presentación: no toca datos ni rutas.
 *
 * Dónde se recuerda la elección:
 * - En la app Android, por un canal MÍNIMO y aparte del de datos (`window.finsanaApariencia`): la app guarda UNA palabra en sus preferencias. La
 *   WebView tiene el almacenamiento del navegador apagado a propósito, y así sigue. La app deja la palabra vigente en `window.finsanaTemaInicial`
 *   antes de pintar (sin parpadeo); si el WebView no admite ese script, se pide por el canal al arrancar.
 * - En la PWA y el navegador, con `localStorage`.
 */
export type Tema = 'sistema' | 'claro' | 'oscuro'
export const TEMAS: readonly Tema[] = ['sistema', 'claro', 'oscuro']
export const CLAVE_TEMA = 'finsana-tema'
export const EVENTO_TEMA = 'finsana-tema'
export const ETIQUETA_TEMA: Record<Tema, string> = { sistema: 'Igual que el teléfono', claro: 'Claro', oscuro: 'Oscuro' }

/** Colores de la barra del sistema (coinciden con `--superficie` de cada tema). */
const COLOR_BARRA: Record<'claro' | 'oscuro', string> = { claro: '#ffffff', oscuro: '#17211f' }

export interface Almacen {
  getItem(clave: string): string | null
  setItem(clave: string, valor: string): void
}

/** El canal nativo de apariencia: se le manda una palabra («leer», «sistema», «claro» u «oscuro») y responde la palabra guardada. */
export interface PuenteApariencia {
  postMessage(mensaje: string): void
  onmessage: ((evento: { data: unknown }) => void) | null
}

declare global {
  interface Window {
    finsanaApariencia?: PuenteApariencia
    finsanaTemaInicial?: unknown
  }
}

export function normalizarTema(valor: unknown): Tema {
  return valor === 'claro' || valor === 'oscuro' ? valor : 'sistema'
}

const esTema = (v: unknown): v is Tema => v === 'sistema' || v === 'claro' || v === 'oscuro'

/** El canal nativo, si estamos dentro de la app Android. */
export function puenteApariencia(): PuenteApariencia | null {
  try {
    return typeof window !== 'undefined' && window.finsanaApariencia ? window.finsanaApariencia : null
  } catch {
    return null
  }
}

/** La palabra que la app dejó en la página antes de pintar, si la dejó. */
export function temaInicialNativo(): Tema | null {
  try {
    const v = typeof window === 'undefined' ? undefined : window.finsanaTemaInicial
    return esTema(v) ? v : null
  } catch {
    return null
  }
}

function almacenDelNavegador(): Almacen | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage
  } catch {
    return null // acceso bloqueado (WebView sin almacenamiento, modo privado): se sigue sin guardar
  }
}

/** Sin [almacen] explícito: la palabra de la app Android si existe, y si no, el almacenamiento del navegador. */
export function leerTema(almacen?: Almacen | null): Tema {
  if (almacen === undefined) {
    const nativo = temaInicialNativo()
    if (nativo) return nativo
    almacen = almacenDelNavegador()
  }
  try {
    return normalizarTema(almacen?.getItem(CLAVE_TEMA))
  } catch {
    return 'sistema'
  }
}

/** Devuelve `true` si quedó guardado (o se mandó a la app para guardarlo). Un almacén que falla no impide cambiar el tema en pantalla. */
export function guardarTema(tema: Tema, almacen?: Almacen | null): boolean {
  try {
    if (almacen === undefined) {
      const puente = puenteApariencia()
      if (puente) {
        puente.postMessage(tema)
        return true
      }
      almacen = almacenDelNavegador()
    }
    if (!almacen) return false
    almacen.setItem(CLAVE_TEMA, tema)
    return true
  } catch {
    return false
  }
}

export interface RaizDocumento {
  documentElement: { setAttribute(n: string, v: string): void; removeAttribute(n: string): void }
  querySelector?(selector: string): { setAttribute(n: string, v: string): void } | null
}

/** Pone el atributo `data-tema` (sin atributo: sigue al sistema) y el color de la barra del sistema. */
export function aplicarTema(tema: Tema, doc: RaizDocumento | null = typeof document === 'undefined' ? null : document, sistemaOscuro = prefiereOscuro()): void {
  if (!doc) return
  if (tema === 'sistema') doc.documentElement.removeAttribute('data-tema')
  else doc.documentElement.setAttribute('data-tema', tema)
  const efectivo = tema === 'sistema' ? (sistemaOscuro ? 'oscuro' : 'claro') : tema
  doc.querySelector?.('meta[name="theme-color"]')?.setAttribute('content', COLOR_BARRA[efectivo])
}

export function prefiereOscuro(): boolean {
  try {
    return typeof window !== 'undefined' && !!window.matchMedia?.('(prefers-color-scheme: dark)').matches
  } catch {
    return false
  }
}

let temaVigente: Tema = 'sistema'
let elegidoAMano = false
/** `false` si la app respondió con una palabra distinta de la que se le mandó (no pudo guardarla). */
let guardadoPorLaApp = true

function avisar() {
  try {
    window.dispatchEvent(new Event(EVENTO_TEMA))
  } catch {
    /* sin ventana (pruebas) */
  }
}

/** Se llama una vez al arrancar, antes de pintar. */
export function iniciarTema(): Tema {
  const tema = leerTema()
  temaVigente = tema
  aplicarTema(tema)
  try {
    window.matchMedia?.('(prefers-color-scheme: dark)').addEventListener?.('change', () => {
      aplicarTema(temaVigente)
      avisar()
    })
  } catch {
    /* sin matchMedia: no hay cambios del sistema que seguir */
  }
  const puente = puenteApariencia()
  if (puente) {
    puente.onmessage = (e) => {
      const palabra = e.data
      if (!esTema(palabra)) return
      if (!elegidoAMano) {
        // respuesta a «leer» (el WebView no admitió el script inicial): se aplica solo si la persona aún no eligió nada
        if (palabra !== temaVigente) {
          temaVigente = palabra
          aplicarTema(palabra)
          avisar()
        }
      } else {
        guardadoPorLaApp = palabra === temaVigente
        avisar()
      }
    }
    if (!temaInicialNativo()) puente.postMessage('leer')
  }
  return tema
}

export function useTema(): { tema: Tema; elegir: (t: Tema) => void; persistente: boolean } {
  const [tema, setTema] = useState<Tema>(() => (temaVigente !== 'sistema' ? temaVigente : leerTema()))
  const [persistente, setPersistente] = useState(true)
  useEffect(() => {
    const alCambiar = () => {
      setTema(temaVigente)
      setPersistente((p) => (puenteApariencia() ? guardadoPorLaApp : p))
    }
    window.addEventListener(EVENTO_TEMA, alCambiar)
    return () => window.removeEventListener(EVENTO_TEMA, alCambiar)
  }, [])
  const elegir = useCallback((t: Tema) => {
    temaVigente = t
    elegidoAMano = true
    guardadoPorLaApp = true
    setPersistente(guardarTema(t))
    aplicarTema(t)
    setTema(t)
    avisar()
  }, [])
  return { tema, elegir, persistente }
}
