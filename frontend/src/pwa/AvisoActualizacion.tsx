import { useEffect, useState } from 'react'

/** Evento que lanza `registrarServiceWorker` cuando hay una versión nueva esperando. */
export const EVENTO_NUEVA_VERSION = 'finsana:nueva-version'

/** Avisa de una versión nueva; el usuario decide cuándo recargar (no se recarga solo en mitad de un formulario). */
export function AvisoActualizacion() {
  const [registro, setRegistro] = useState<ServiceWorkerRegistration | null>(null)

  useEffect(() => {
    const alAvisar = (e: Event) => setRegistro((e as CustomEvent<ServiceWorkerRegistration>).detail)
    window.addEventListener(EVENTO_NUEVA_VERSION, alAvisar)
    return () => window.removeEventListener(EVENTO_NUEVA_VERSION, alAvisar)
  }, [])

  if (!registro) return null
  return (
    <div className="caja info" role="status">
      Hay una versión nueva de FinSana.{' '}
      <button
        type="button"
        className="enlace"
        onClick={() => {
          navigator.serviceWorker.addEventListener('controllerchange', () => window.location.reload(), { once: true })
          registro.waiting?.postMessage({ tipo: 'ACTIVAR' })
        }}
      >
        Actualizar ahora
      </button>
    </div>
  )
}
