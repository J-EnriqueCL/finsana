import { useCallback } from 'react'
import { useNavigate } from 'react-router-dom'

/**
 * «Volver»: a la pantalla anterior si la hay; si no (la app arrancó ahí), a Inicio. Se mira `history.length` y no el índice del enrutador, que falta en
 * las entradas creadas cambiando la dirección directamente. Solo lo usan avisos que existen dentro de la app, donde el historial es siempre el suyo.
 */
export function useVolver(): () => void {
  const navegar = useNavigate()
  return useCallback(() => {
    if (window.history.length > 1) navegar(-1)
    else navegar('/', { replace: true })
  }, [navegar])
}
