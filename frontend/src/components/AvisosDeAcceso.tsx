import { useState } from 'react'
import { Link } from 'react-router-dom'
import { tieneCapacidad } from '../api/capacidades'
import * as dr from '../api/derechos'
import type { EstadoDerecho } from '../api/derechos'
import { Aviso, useCarga } from './ui'
import { avisoDeCaducidad } from '../util/derechos'

/**
 * Avisos de acceso en Inicio (alcance B, S9): la OFERTA de compra tras el cuestionario (posponible sin perder nada) y el aviso previo a la caducidad (30, 7 y 1 día).
 * Solo con la capacidad `derechos` (variante comercial): sin ella no se pide nada ni se muestra nada. Son avisos: nunca bloquean ni ocultan ninguna función.
 */
export function AvisosDeAcceso() {
  const conCapacidad = tieneCapacidad('derechos')
  const [version, setVersion] = useState(0)
  const estado = useCarga(() => dr.consultarSiHayCapacidad(conCapacidad), [conCapacidad, version])
  if (!conCapacidad || estado.cargando || estado.error || !estado.datos) return null
  return <AvisosDeAccesoVista estado={estado.datos} ahora={new Date()} alPosponer={() => void dr.posponerOferta().finally(() => setVersion((v) => v + 1))} />
}

/** Presentación pura (sin red): se prueba con HTML estático. */
export function AvisosDeAccesoVista({ estado, ahora, alPosponer }: { estado: EstadoDerecho; ahora: Date; alPosponer: () => void }) {
  const caducidad = avisoDeCaducidad(estado, ahora)
  return (
    <>
      {estado.ofertaPendiente && (
        <div data-oferta-acceso>
          <Aviso tono="info">
            <strong>Análisis nuevos.</strong> Registrar, consultar, editar y exportar tus datos es gratis y siempre lo será. Para crear análisis nuevos con el motor necesitas acceso:
            la compra inicial incluye 12 meses.{' '}
            <Link className="boton" to="/mi-acceso">
              Ver opciones
            </Link>{' '}
            <button type="button" className="secundario" data-posponer-oferta onClick={alPosponer}>
              Ahora no
            </button>
          </Aviso>
        </div>
      )}
      {caducidad && (
        <div data-caducidad-acceso={caducidad.nivel}>
          <Aviso tono="alerta">
            {caducidad.texto}{' '}
            <Link className="boton" to="/mi-acceso">
              Ver mi acceso
            </Link>
          </Aviso>
        </div>
      )}
    </>
  )
}
