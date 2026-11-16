import { useEffect, useRef, type ReactNode } from 'react'

/**
 * Hoja que sube desde abajo (registro rápido). Detalles pensados para el celular:
 * - ocupa como máximo el alto VISIBLE (`dvh`) y se desplaza por dentro, así el teclado no tapa los campos ni los botones;
 * - al enfocar un campo lo centra en la vista;
 * - el botón «Atrás» de Android la cierra (en vez de salir de la app) y Escape también;
 * - bloquea el desplazamiento de la página de fondo mientras está abierta.
 */
export function Hoja({ titulo, alCerrar, children }: { titulo: string; alCerrar: () => void; children: ReactNode }) {
  const cuerpo = useRef<HTMLDivElement>(null)
  const cerrar = useRef(alCerrar)
  cerrar.current = alCerrar

  useEffect(() => {
    const anterior = document.body.style.overflow
    document.body.style.overflow = 'hidden'

    window.history.pushState({ hojaFinSana: true }, '')
    let cerradaPorAtras = false
    const alAtras = () => {
      cerradaPorAtras = true
      cerrar.current()
    }
    const alTeclear = (e: KeyboardEvent) => {
      if (e.key === 'Escape') cerrar.current()
    }
    window.addEventListener('popstate', alAtras)
    window.addEventListener('keydown', alTeclear)
    return () => {
      document.body.style.overflow = anterior
      window.removeEventListener('popstate', alAtras)
      window.removeEventListener('keydown', alTeclear)
      // Cerrada con un botón (no con «Atrás»): se retira la entrada de historial que se agregó al abrir.
      if (!cerradaPorAtras && window.history.state?.hojaFinSana) window.history.back()
    }
  }, [])

  useEffect(() => {
    const el = cuerpo.current
    if (!el) return
    const alEnfocar = (e: FocusEvent) => {
      const campo = e.target as HTMLElement
      if (!campo?.scrollIntoView) return
      // El teclado tarda un momento en aparecer y en reducir la vista.
      window.setTimeout(() => campo.scrollIntoView({ block: 'center', behavior: 'smooth' }), 300)
    }
    el.addEventListener('focusin', alEnfocar)
    return () => el.removeEventListener('focusin', alEnfocar)
  }, [])

  return (
    <div className="hoja-fondo" onClick={(e) => e.target === e.currentTarget && alCerrar()}>
      <div className="hoja" role="dialog" aria-modal="true" aria-label={titulo} ref={cuerpo}>
        <div className="hoja-asa" aria-hidden="true" />
        {children}
      </div>
    </div>
  )
}
