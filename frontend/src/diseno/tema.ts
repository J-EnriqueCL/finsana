import { useCallback, useEffect, useState } from 'react'

/**
 * Tema de la interfaz: «sistema» (sigue al teléfono), «claro» u «oscuro». Es solo presentación: no toca datos ni rutas.
 * La elección se guarda con `localStorage` donde exista (la PWA). Las WebView de la app Android tienen el almacenamiento del navegador
 * apagado a propósito (docs/rediseno.md §5), así que allí la elección vale mientras la app está abierta hasta que se decida cómo persistirla.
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

export function normalizarTema(valor: unknown): Tema {
  return valor === 'claro' || valor === 'oscuro' ? valor : 'sistema'
}

function almacenDelNavegador(): Almacen | null {
  try {
    return typeof localStorage === 'undefined' ? null : localStorage
  } catch {
    return null // acceso bloqueado (WebView sin almacenamiento, modo privado): se sigue sin guardar
  }
}

export function leerTema(almacen: Almacen | null = almacenDelNavegador()): Tema {
  try {
    return normalizarTema(almacen?.getItem(CLAVE_TEMA))
  } catch {
    return 'sistema'
  }
}

/** Devuelve `true` si quedó guardado. Un almacén que falla no impide cambiar el tema en pantalla. */
export function guardarTema(tema: Tema, almacen: Almacen | null = almacenDelNavegador()): boolean {
  try {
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

/** Se llama una vez al arrancar, antes de pintar. */
export function iniciarTema(): Tema {
  const tema = leerTema()
  aplicarTema(tema)
  try {
    window.matchMedia?.('(prefers-color-scheme: dark)').addEventListener?.('change', () => {
      aplicarTema(temaVigente)
      window.dispatchEvent(new Event(EVENTO_TEMA))
    })
  } catch {
    /* sin matchMedia: no hay cambios del sistema que seguir */
  }
  temaVigente = tema
  return tema
}

let temaVigente: Tema = 'sistema'

export function useTema(): { tema: Tema; elegir: (t: Tema) => void; persistente: boolean } {
  const [tema, setTema] = useState<Tema>(() => (temaVigente !== 'sistema' ? temaVigente : leerTema()))
  const [persistente, setPersistente] = useState(true)
  useEffect(() => {
    const alCambiar = () => setTema(temaVigente)
    window.addEventListener(EVENTO_TEMA, alCambiar)
    return () => window.removeEventListener(EVENTO_TEMA, alCambiar)
  }, [])
  const elegir = useCallback((t: Tema) => {
    temaVigente = t
    setPersistente(guardarTema(t))
    aplicarTema(t)
    setTema(t)
    window.dispatchEvent(new Event(EVENTO_TEMA))
  }, [])
  return { tema, elegir, persistente }
}
