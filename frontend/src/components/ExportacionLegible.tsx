import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError } from '../api/http'
import * as ex from '../api/exportacion'
import type { EstadoExportacion } from '../api/exportacion'
import { Aviso, CajaError, aApiError } from './ui'
import { AVISO_CONTRASENA, MAX_CONTRASENA, errorDeContrasena } from '../util/exportacion'

/**
 * Exportación legible (alcance B, S2): un JSON único con tus deudas, activos, pasivos, movimientos, periodos, saldos y análisis (con sus recomendaciones),
 * para leerlo o guardarlo fuera del teléfono. Opcionalmente cifrado con una contraseña propia, y con la opción de descifrarlo después. Funciona sin
 * derecho, sin red y sin Google. Solo se muestra con la capacidad `exportacion`.
 */
export function ExportacionLegible() {
  const [estado, setEstado] = useState<EstadoExportacion | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const [contrasena, setContrasena] = useState('')
  const [confirmacion, setConfirmacion] = useState('')
  const [contrasenaDescifrar, setContrasenaDescifrar] = useState('')
  const activo = useRef(true)

  const consultar = useCallback(async () => {
    try {
      const e = await ex.estadoExportacion()
      if (activo.current) setEstado(e)
    } catch (err) {
      if (activo.current) setError(aApiError(err))
    }
  }, [])

  useEffect(() => {
    activo.current = true
    void consultar()
    return () => {
      activo.current = false
    }
  }, [consultar])

  useEffect(() => {
    if (!estado || !ex.esPendiente(estado.fase)) return
    const t = setInterval(() => void consultar(), 700)
    return () => clearInterval(t)
  }, [estado, consultar])

  async function ejecutar(accion: () => Promise<EstadoExportacion>) {
    setError(null)
    setOcupado(true)
    try {
      const e = await accion()
      if (activo.current) setEstado(e)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setOcupado(false)
    }
  }

  const errorContrasena = errorDeContrasena(contrasena, confirmacion)
  const pendiente = estado ? ex.esPendiente(estado.fase) : false
  const d = estado?.detalle

  return (
    <div className="tarjeta" data-exportacion-legible>
      <h2>Exportación legible</h2>
      <p>
        Un único archivo JSON, fácil de leer, con tus deudas, activos, pasivos, movimientos, periodos, saldos y análisis (con su resultado y sus recomendaciones). Sirve para
        guardarlo fuera del teléfono o abrirlo en otra herramienta; no sirve para restaurar (para eso está el respaldo de arriba). Siempre puedes exportar, tengas o no
        tengas acceso a los análisis nuevos.
      </p>
      <p className="campo">
        <label>
          Contraseña (opcional, para cifrar el archivo)
          <input type="password" autoComplete="new-password" maxLength={MAX_CONTRASENA} value={contrasena} onChange={(e) => setContrasena(e.target.value)} data-contrasena />
        </label>
      </p>
      {contrasena !== '' && (
        <>
          <p className="campo">
            <label>
              Repite la contraseña
              <input type="password" autoComplete="new-password" maxLength={MAX_CONTRASENA} value={confirmacion} onChange={(e) => setConfirmacion(e.target.value)} data-contrasena-confirmacion />
            </label>
          </p>
          <Aviso tono="alerta">{AVISO_CONTRASENA}</Aviso>
          {errorContrasena && <p className="caja alerta" data-error-contrasena>{errorContrasena}</p>}
        </>
      )}
      {contrasena === '' && <p className="nota">Sin contraseña, el archivo queda <strong>en claro</strong>: guárdalo solo donde tú controles.</p>}
      <CajaError error={error} />
      <p className="acciones">
        <button
          type="button"
          disabled={ocupado || pendiente || errorContrasena !== null}
          data-accion="exportar-legible"
          onClick={() => void ejecutar(() => ex.exportarLegible(contrasena === '' ? null : contrasena)).then(() => { setContrasena(''); setConfirmacion('') })}
        >
          {contrasena === '' ? 'Exportar archivo legible' : 'Exportar cifrado'}
        </button>
      </p>

      <h3>Abrir una exportación cifrada</h3>
      <p>Si exportaste con contraseña y quieres leer el archivo fuera de la app, descífralo aquí: guardarás una copia en claro.</p>
      <p className="campo">
        <label>
          Contraseña de la exportación
          <input type="password" autoComplete="off" maxLength={MAX_CONTRASENA} value={contrasenaDescifrar} onChange={(e) => setContrasenaDescifrar(e.target.value)} data-contrasena-descifrar />
        </label>
      </p>
      <p className="acciones">
        <button
          type="button"
          className="secundario"
          disabled={ocupado || pendiente || contrasenaDescifrar === ''}
          data-accion="descifrar"
          onClick={() => void ejecutar(() => ex.descifrarExportacion(contrasenaDescifrar)).then(() => setContrasenaDescifrar(''))}
        >
          Elegir exportación cifrada…
        </button>
      </p>

      {estado && estado.fase !== 'INACTIVO' && (
        <div aria-live="polite" data-estado-exportacion={estado.fase}>
          {pendiente && <p className="caja info">{estado.mensaje ?? 'Trabajando…'}</p>}
          {estado.fase === 'EXPORTADO' && <p className="caja ok">{estado.mensaje}</p>}
          {estado.fase === 'CANCELADO' && <p className="caja info">{estado.mensaje}</p>}
          {estado.fase === 'ERROR' && <p className="caja alerta">{estado.mensaje}</p>}
          {estado.fase === 'EXPORTADO' && d?.resumen && d.tipo === 'legible' && (
            <p className="nota">
              Guardado: {d.resumen.movimientos} movimientos, {d.resumen.activos} activos, {d.resumen.deudas} deudas, {d.resumen.analisis} análisis.
            </p>
          )}
        </div>
      )}
    </div>
  )
}
