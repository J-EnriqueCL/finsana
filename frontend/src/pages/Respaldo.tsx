import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError } from '../api/http'
import * as rb from '../api/respaldo'
import type { EstadoRespaldo, ResumenDatos } from '../api/respaldo'
import * as svc from '../api/servicios'
import { Aviso, CajaError, aApiError, useCarga } from '../components/ui'
import { textoAvisoPerfil } from '../util/avisoRespaldo'
import { mostrarInstante } from '../util/formato'
import { leerCapacidades, tieneCapacidad } from '../api/capacidades'
import { useVolver } from '../util/useVolver'
import * as exportacion from '../api/exportacion'
import { ExportacionLegible } from '../components/ExportacionLegible'
import { AVISO_RESTAURAR_OTRA_CUENTA } from '../util/exportacion'

const FILAS: Array<[keyof ResumenDatos, string]> = [
  ['activos', 'Activos'],
  ['deudas', 'Deudas'],
  ['pasivos', 'Otros pasivos'],
  ['movimientos', 'Movimientos'],
  ['periodos', 'Periodos'],
  ['saldosDeclarados', 'Saldos declarados'],
  ['analisis', 'Análisis'],
]

/**
 * Respaldo y restauración (solo en la app Android). Exportar guarda TODOS los datos en un archivo que la persona elige; restaurar
 * valida el archivo a fondo, muestra qué se reemplazaría y exige una confirmación explícita. El archivo NO está cifrado.
 */
export function Respaldo() {
  const [estado, setEstado] = useState<EstadoRespaldo | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const activo = useRef(true)
  // Variante comercial: exportación legible con cifrado opcional y recordatorios.
  const conExportacion = tieneCapacidad('exportacion')
  // Variantes con cuentas (`prueba` y comercial): se avisa de que restaurar puede traer los datos de otra cuenta o de la app personal.
  const conCuentas = leerCapacidades().personalizacion
  const volver = useVolver()
  const registrado = useRef<string | null>(null)
  // Solo para el aviso de la restauración: si no se puede leer el perfil, se avisa con la versión más cautelosa (que se quitará).
  const perfil = useCarga(svc.perfil, [estado?.fase === 'VALIDADO'])
  const perfilGuardado: boolean | null = perfil.cargando ? null : perfil.error ? true : (perfil.datos?.configurado ?? true)

  const consultar = useCallback(async () => {
    try {
      const e = await rb.estadoRespaldo()
      if (activo.current) setEstado(e)
      return e
    } catch (err) {
      if (activo.current) setError(aApiError(err))
      return null
    }
  }, [])

  useEffect(() => {
    activo.current = true
    void consultar()
    return () => {
      activo.current = false
    }
  }, [consultar])

  // Mientras se elige el archivo o se procesa, se consulta el estado cada poco.
  useEffect(() => {
    if (!estado || !rb.esPendiente(estado.fase)) return
    const t = setInterval(() => void consultar(), 700)
    return () => clearInterval(t)
  }, [estado, consultar])

  // Un respaldo exportado cuenta como exportación para el recordatorio (el lado nativo lo confirma con la huella: no se puede inventar).
  useEffect(() => {
    if (!conExportacion || estado?.fase !== 'EXPORTADO' || !estado.huella || registrado.current === estado.huella) return
    registrado.current = estado.huella
    void exportacion.registrarRespaldoHecho(estado.huella).catch(() => undefined)
  }, [conExportacion, estado])

  async function ejecutar(accion: () => Promise<EstadoRespaldo>) {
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

  async function reemplazar() {
    if (!estado?.huella) return
    const huella = estado.huella
    const ok = window.confirm(
      '¿Reemplazar TODOS tus datos actuales por los de este respaldo? Esto no se puede deshacer: se borrará lo que hay ahora en la app. ' +
        'Si algo falla durante el proceso, tus datos actuales no cambian.' +
        (conCuentas ? ' ' + AVISO_RESTAURAR_OTRA_CUENTA : ''),
    )
    if (!ok) return
    await ejecutar(() => rb.confirmarRestauracion(huella))
  }

  /** Deja el estado del respaldo en blanco (para no repetir el aviso) y recarga la pantalla con los datos restaurados. */
  async function recargar() {
    try {
      await rb.cancelarRespaldo()
    } catch {
      /* si falla, recargar igual: el estado solo es informativo */
    }
    window.location.reload()
  }

  const pendiente = estado ? rb.esPendiente(estado.fase) : false
  const d = estado?.detalle

  return (
    <section>
      <p className="acciones volver-arriba">
        <button type="button" className="secundario" onClick={volver}>
          Volver
        </button>
      </p>
      <h1>Respaldo y restauración</h1>
      <Aviso tono="alerta">
        El archivo de respaldo <strong>NO está cifrado</strong>: contiene tu información financiera y tus preferencias (tu perfil) en claro. Guárdalo solo en un lugar que
        controles y no lo compartas.
      </Aviso>
      <CajaError error={error} />

      <div className="tarjeta">
        <h2>Exportar</h2>
        <p>
          Guarda una copia completa de tus datos (patrimonio, movimientos, periodos, saldos, análisis, recomendaciones) y de tus preferencias (perfil) en un archivo que tú
          eliges. La app comprueba que el archivo quedó bien guardado. Se recomienda respaldar con frecuencia y guardar una copia fuera del
          teléfono.
        </p>
        <p className="acciones">
          <button type="button" disabled={ocupado || pendiente} onClick={() => void ejecutar(rb.exportarRespaldo)}>
            Exportar respaldo
          </button>
        </p>
      </div>

      {conExportacion && <ExportacionLegible />}

      <div className="tarjeta tarjeta-cuidado">
        <h2>Restaurar</h2>
        <p>
          Reemplaza <strong>todos</strong> tus datos actuales por los de un archivo de respaldo. No se mezclan. El archivo se valida por
          completo antes de tocar nada, y verás qué se reemplazaría antes de confirmar. Si algo falla, tus datos actuales quedan como estaban.
        </p>
        {conCuentas && <Aviso tono="alerta">{AVISO_RESTAURAR_OTRA_CUENTA}</Aviso>}
        <p className="acciones">
          <button type="button" className="secundario" disabled={ocupado || pendiente} onClick={() => void ejecutar(rb.elegirRespaldo)}>
            Elegir archivo de respaldo…
          </button>
        </p>
      </div>

      {estado && estado.fase !== 'INACTIVO' && (
        <div className="tarjeta" aria-live="polite">
          <h2>Estado</h2>
          {pendiente && <p className="caja info">{estado.mensaje ?? 'Trabajando…'}</p>}
          {estado.fase === 'EXPORTADO' && <p className="caja ok">{estado.mensaje}</p>}
          {estado.fase === 'RESTAURADO' && (
            <>
              <p className="caja ok">{estado.mensaje} Recarga la pantalla para ver los datos restaurados.</p>
              <p className="acciones">
                <button type="button" onClick={() => void recargar()}>
                  Recargar
                </button>
              </p>
            </>
          )}
          {estado.fase === 'CANCELADO' && <p className="caja info">{estado.mensaje}</p>}
          {estado.fase === 'ERROR' && <p className="caja alerta">{estado.mensaje}</p>}

          {estado.fase === 'VALIDADO' && d?.respaldo && (
            <>
              <p className="caja ok">{estado.mensaje}</p>
              <p className="nota">
                Respaldo creado el {d.creadoEn ? mostrarInstante(d.creadoEn) : '—'} (datos v{d.esquema}).
              </p>
              <p className="nota" data-aviso-perfil>
                {textoAvisoPerfil(d.esquema, perfilGuardado)}
              </p>
              <table className="tabla">
                <thead>
                  <tr>
                    <th>Datos</th>
                    <th>Ahora en la app</th>
                    <th>En el respaldo</th>
                  </tr>
                </thead>
                <tbody>
                  {FILAS.map(([k, etiqueta]) => (
                    <tr key={k}>
                      <td>{etiqueta}</td>
                      <td>{d.actual?.[k] ?? '—'}</td>
                      <td>{d.respaldo?.[k]}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="acciones">
                <button type="button" className="peligro" disabled={ocupado} onClick={() => void reemplazar()}>
                  Reemplazar mis datos con este respaldo
                </button>
                <button type="button" className="secundario" disabled={ocupado} onClick={() => void ejecutar(rb.cancelarRespaldo)}>
                  Cancelar
                </button>
              </p>
            </>
          )}
          {estado.fase === 'EXPORTADO' && d?.resumen && (
            <p className="nota">
              Guardado: {d.resumen.movimientos} movimientos, {d.resumen.activos} activos, {d.resumen.deudas} deudas, {d.resumen.analisis} análisis.
            </p>
          )}
        </div>
      )}
    </section>
  )
}
