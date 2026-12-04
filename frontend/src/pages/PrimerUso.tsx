import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import * as svc from '../api/servicios'
import { leerCapacidades, tieneCapacidad } from '../api/capacidades'
import { Cargando } from '../components/ui'
import { RUTA_CUESTIONARIO, comprobarPrimerUso, marcarOfertaMostrada, ofertaMostrada } from '../util/cuestionario'
import { Cuestionario } from './Cuestionario'

/**
 * Comprobación de primer uso (docs/personalizacion.md §7, paso 2). SOLO con la capacidad de personalización: sin ella no consulta nada y muestra
 * la aplicación al instante, como siempre. Con ella lee `GET /perfil` una vez y, si el perfil sigue sin configurar y la apertura no está
 * pospuesta, lleva al cuestionario. Si la lectura falla, no se ofrece: un fallo de lectura nunca impide entrar a la aplicación.
 *
 * Rediseño (V8, capacidad `disenoNuevo`): una cuenta sin perfil guardado ve SOLO el cuestionario, a pantalla completa, hasta confirmarlo. «Cerrar
 * sesión» sigue en la cabecera nativa.
 */
export function PrimerUso({ children }: { children: ReactNode }) {
  const capacidades = useMemo(() => leerCapacidades(), [])
  const navegar = useNavigate()
  const obligatorio = useMemo(() => tieneCapacidad('disenoNuevo'), [])
  const aplica = capacidades.personalizacion && (obligatorio || (!capacidades.personalizacionPospuesta && !ofertaMostrada()))
  const [listo, setListo] = useState(!aplica)
  const [exigido, setExigido] = useState(false)
  const [guardado, setGuardado] = useState(false)
  const { pathname } = useLocation()
  // Guardado el perfil, el cuestionario limpia su historial y sale; solo entonces se muestra la aplicación.
  const terminado = guardado && pathname !== RUTA_CUESTIONARIO

  useEffect(() => {
    if (terminado) setExigido(false)
  }, [terminado])

  useEffect(() => {
    if (!aplica) return
    let vigente = true
    void comprobarPrimerUso(capacidades, async () => (await svc.perfil()).configurado, obligatorio).then((r) => {
      if (!vigente) return
      if (r === 'OFRECER') {
        marcarOfertaMostrada() // una sola vez en este documento
        navegar(RUTA_CUESTIONARIO, { replace: true })
      }
      if (r === 'EXIGIR') setExigido(true)
      setListo(true)
    })
    return () => {
      vigente = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  if (!listo) {
    return (
      <div className="arranque">
        <strong className="arranque-marca">FinSana</strong>
        <Cargando texto="Iniciando…" />
      </div>
    )
  }
  if (exigido && !terminado) {
    if (pathname !== RUTA_CUESTIONARIO) return <Navigate to={RUTA_CUESTIONARIO} replace />
    return (
      <div className="marco completa">
        <main className="contenido">
          <Cuestionario alGuardar={() => setGuardado(true)} />
        </main>
      </div>
    )
  }
  return <>{children}</>
}
