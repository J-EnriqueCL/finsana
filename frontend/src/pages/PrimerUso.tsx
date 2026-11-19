import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import * as svc from '../api/servicios'
import { leerCapacidades } from '../api/capacidades'
import { Cargando } from '../components/ui'
import { comprobarPrimerUso, marcarOfertaMostrada, ofertaMostrada } from '../util/cuestionario'

/**
 * Comprobación de primer uso (docs/personalizacion.md §7, paso 2). SOLO con la capacidad de personalización: sin ella no consulta nada y muestra
 * la aplicación al instante, como siempre. Con ella lee `GET /perfil` una vez y, si el perfil sigue sin configurar y la apertura no está
 * pospuesta, lleva al cuestionario. Si la lectura falla, no se ofrece: el cuestionario nunca impide entrar a la aplicación.
 */
export function PrimerUso({ children }: { children: ReactNode }) {
  const capacidades = useMemo(() => leerCapacidades(), [])
  const navegar = useNavigate()
  const aplica = capacidades.personalizacion && !capacidades.personalizacionPospuesta && !ofertaMostrada()
  const [listo, setListo] = useState(!aplica)

  useEffect(() => {
    if (!aplica) return
    let vigente = true
    void comprobarPrimerUso(capacidades, async () => (await svc.perfil()).configurado).then((r) => {
      if (!vigente) return
      if (r === 'OFRECER') {
        marcarOfertaMostrada() // una sola vez en este documento
        navegar('/personalizar', { replace: true })
      }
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
  return <>{children}</>
}
