import { Link } from 'react-router-dom'
import { tieneCapacidad } from '../api/capacidades'
import * as dr from '../api/derechos'
import type { EstadoDerecho } from '../api/derechos'
import { Aviso, useCarga } from './ui'
import { textoDeEstado } from '../util/derechos'

/**
 * El asistente de «Analizar» consulta el derecho AL ABRIRSE (alcance B, S9) y, si no hay acceso vigente, lo explica antes de que la persona capture nada. No
 * bloquea: la decisión es del lado nativo (que responde `403 DERECHO_REQUERIDO` si no hay derecho). Sin la capacidad `derechos` no se consulta ni se muestra nada.
 */
export function AvisoDeDerecho() {
  const conCapacidad = tieneCapacidad('derechos')
  const estado = useCarga(() => dr.consultarSiHayCapacidad(conCapacidad), [conCapacidad])
  if (!conCapacidad || estado.cargando || estado.error || !estado.datos) return null
  return <AvisoDeDerechoVista estado={estado.datos} />
}

/** Presentación pura (sin red): se prueba con HTML estático. */
export function AvisoDeDerechoVista({ estado }: { estado: Pick<EstadoDerecho, 'vigente' | 'motivo' | 'vigenteHasta' | 'fuente'> }) {
  if (estado.vigente) return null
  const t = textoDeEstado(estado)
  return (
    <div data-sin-derecho={estado.motivo}>
      <Aviso tono="alerta">
        <strong>{t.titulo}.</strong> {t.detalle} Puedes seguir registrando, cerrando el mes y declarando tus saldos: nada de eso depende del acceso.{' '}
        <Link className="boton" to="/mi-acceso">
          Ver mi acceso
        </Link>
      </Aviso>
    </div>
  )
}
