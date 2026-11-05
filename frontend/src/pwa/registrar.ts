import { esNativo } from '../api/transporte'
import { EVENTO_NUEVA_VERSION } from './AvisoActualizacion'

/**
 * Registra el service worker SOLO en la build de producción (en desarrollo se evita para no mezclar cachés viejas).
 * El service worker (public/sw.js) cachea únicamente código estático; `/api/**` va siempre por red.
 * En la app Android no se registra: los archivos ya viajan dentro del APK y la API no es de red.
 */
export function registrarServiceWorker() {
  if (!import.meta.env.PROD || !('serviceWorker' in navigator) || esNativo()) return
  window.addEventListener('load', () => {
    navigator.serviceWorker
      .register('/sw.js')
      .then((registro) => {
        const avisar = () => window.dispatchEvent(new CustomEvent(EVENTO_NUEVA_VERSION, { detail: registro }))
        if (registro.waiting && navigator.serviceWorker.controller) avisar()
        registro.addEventListener('updatefound', () => {
          const nuevo = registro.installing
          nuevo?.addEventListener('statechange', () => {
            if (nuevo.state === 'installed' && navigator.serviceWorker.controller) avisar()
          })
        })
      })
      .catch(() => {
        // Sin service worker la aplicación funciona igual (solo pierde la instalación y el arranque rápido).
      })
  })
}
