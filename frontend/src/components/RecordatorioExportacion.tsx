import { useState } from 'react'
import { Link } from 'react-router-dom'
import { tieneCapacidad } from '../api/capacidades'
import * as ex from '../api/exportacion'
import type { EstadoExportacion } from '../api/exportacion'
import { Aviso, useCarga } from './ui'
import { textoRecordatorio, textoUltimaExportacion } from '../util/exportacion'

/**
 * Recordatorio de exportar (alcance B, S2): al primer acceso, en «Más» y cada 90 días sin exportar. Solo existe con la capacidad `exportacion` (variante
 * comercial); sin ella no se pide nada y no se muestra nada. Es un aviso: nunca bloquea ni oculta ninguna función.
 */
export function RecordatorioExportacion({ enMas = false }: { enMas?: boolean }) {
  const conCapacidad = tieneCapacidad('exportacion')
  const [version, setVersion] = useState(0)
  const estado = useCarga(() => (conCapacidad ? ex.estadoExportacion() : Promise.resolve(null)), [conCapacidad, version])
  if (!conCapacidad || estado.cargando || estado.error || !estado.datos) return null
  return <RecordatorioVista estado={estado.datos} enMas={enMas} alPosponer={() => void ex.posponerRecordatorio().finally(() => setVersion((v) => v + 1))} />
}

/** Presentación pura (sin red): se prueba con HTML estático. */
export function RecordatorioVista({ estado, enMas, alPosponer }: { estado: EstadoExportacion; enMas: boolean; alPosponer: () => void }) {
  const dias = estado.diasDesdeUltima ?? null
  return (
    <>
      {estado.recordar && estado.motivo && (
        <div data-recordatorio-exportacion={estado.motivo}>
          <Aviso tono="alerta">
            {textoRecordatorio(estado.motivo, dias)}{' '}
            <Link className="boton" to="/respaldo">
              Exportar ahora
            </Link>{' '}
            <button type="button" className="secundario" data-posponer-recordatorio onClick={alPosponer}>
              Más tarde
            </button>
          </Aviso>
        </div>
      )}
      {enMas && (
        <p className="nota" data-ultima-exportacion>
          {textoUltimaExportacion(dias, estado.ultima?.cifrada)}
        </p>
      )}
    </>
  )
}
