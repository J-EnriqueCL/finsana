import { useState, type FormEvent } from 'react'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Movimiento, MovimientoSolicitud, Perfil, TipoMovimiento } from '../api/tipos'
import { CajaError, Campo, aApiError, useCarga } from './ui'
import { etiqueta, normalizarImporte } from '../util/formato'
import { tiposDeMovimiento } from '../util/modulos'
import { fechaDeAyer } from '../diseno/presentacion'
import { tieneCapacidad } from '../api/capacidades'
import { sugerirCategoria } from '../util/sugerencia'
import { registroDeSugerencia } from '../util/usoDeSugerencia'
import { SugerenciaDeCategoria } from './SugerenciaDeCategoria'

/** Alta y edición de un movimiento. Las validaciones y la API son las de siempre; se comparte entre Movimientos e Inicio. */
export function FormularioMovimiento(props: {
  inicial: Movimiento | null
  fechaNegocio: string
  categorias: Array<{ codigo: string; tipo: TipoMovimiento }>
  alCancelar: () => void
  alGuardar: () => void
  /** Solo con la capacidad de personalización (B4a): con Deudas apagado se retira «Pago de deuda» al crear. Sin perfil, los tres tipos de siempre. */
  perfil?: Perfil | null
}) {
  const { inicial, fechaNegocio, categorias } = props
  const TIPOS = tiposDeMovimiento(props.perfil ?? null, inicial)
  const [tipo, setTipo] = useState<TipoMovimiento>(inicial?.tipo ?? 'GASTO')
  const [monto, setMonto] = useState(inicial?.monto ?? '')
  const [fecha, setFecha] = useState(inicial?.fecha ?? fechaNegocio)
  const [categoria, setCategoria] = useState(inicial?.categoria ?? '')
  const [deudaId, setDeudaId] = useState(inicial?.deudaId ? String(inicial.deudaId) : '')
  const [concepto, setConcepto] = useState(inicial?.concepto ?? '')
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  const deudas = useCarga(() => svc.deudas(), [])
  const categoriasDelTipo = categorias.filter((c) => c.tipo === tipo)
  // Alcance D: solo con la capacidad `sugerencia` (variante `prueba`).
  const sugerida = tieneCapacidad('sugerencia') ? sugerirCategoria(concepto, tipo, categoriasDelTipo.map((c) => c.codigo)) : null

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    const importe = normalizarImporte(monto)
    if (!importe || Number(importe) <= 0) return setAviso('Escribe un monto mayor que cero, con hasta 2 decimales.')
    const solicitud: MovimientoSolicitud = { tipo, monto: importe, fecha }
    if (tipo === 'PAGO_DEUDA') {
      if (!deudaId) return setAviso('Elige la deuda a la que corresponde el pago.')
      solicitud.deudaId = Number(deudaId)
    } else {
      if (!categoria) return setAviso('Elige una categoría.')
      solicitud.categoria = categoria
    }
    if (concepto.trim()) solicitud.concepto = concepto.trim()

    setEnviando(true)
    try {
      if (inicial) await svc.reemplazarMovimiento(inicial.id, solicitud)
      else await svc.crearMovimiento(solicitud)
      // Contadores del teléfono (alcance D, solo con la capacidad). Se envían sin esperar: si fallan, el movimiento ya quedó guardado.
      const registro = registroDeSugerencia({ editando: !!inicial, tipo, concepto, categoria, sugerida })
      if (registro && tieneCapacidad('sugerencia')) void svc.registrarUsoDeSugerencia(registro).catch(() => {})
      props.alGuardar()
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{inicial ? 'Editar movimiento' : 'Nuevo movimiento'}</h2>
      <div className="rejilla-form">
        <Campo etiqueta="Monto" ayuda="Hasta 2 decimales.">
          <input value={monto} onChange={(e) => setMonto(e.target.value)} inputMode="decimal" required placeholder="0.00" />
        </Campo>
        <Campo etiqueta="Tipo">
          <select
            value={tipo}
            onChange={(e) => {
              setTipo(e.target.value as TipoMovimiento)
              setCategoria('')
            }}
          >
            {TIPOS.map((t) => (
              <option key={t} value={t}>
                {etiqueta(t)}
              </option>
            ))}
          </select>
        </Campo>
        {tipo === 'PAGO_DEUDA' ? (
          <Campo etiqueta="Deuda" ayuda="El pago no reduce por sí solo el saldo: actualízalo en Patrimonio.">
            <select value={deudaId} onChange={(e) => setDeudaId(e.target.value)} required>
              <option value="">Elige…</option>
              {(deudas.datos ?? []).map((d) => (
                <option key={d.id} value={d.id}>
                  {d.nombre}
                  {d.activa ? '' : ' (inactiva)'}
                </option>
              ))}
            </select>
          </Campo>
        ) : (
          <Campo etiqueta="Categoría">
            <select value={categoria} onChange={(e) => setCategoria(e.target.value)} required>
              <option value="">Elige…</option>
              {categoriasDelTipo.map((c) => (
                <option key={c.codigo} value={c.codigo}>
                  {etiqueta(c.codigo)}
                </option>
              ))}
            </select>
          </Campo>
        )}
        <Campo
          etiqueta="Fecha"
          ayuda={fecha === fechaNegocio ? "Es la de hoy. Cámbiala para registrar un movimiento anterior (no puede ser futura)." : "Movimiento de otra fecha. No puede ser futura."}
        >
          <input type="date" value={fecha} max={fechaNegocio} onChange={(e) => setFecha(e.target.value)} required />
        </Campo>
        <div className="chips-fecha" role="group" aria-label="Atajos de fecha">
          <button type="button" className={`chip-fecha ${fecha === fechaNegocio ? 'activo' : ''}`} aria-pressed={fecha === fechaNegocio} onClick={() => setFecha(fechaNegocio)}>
            Hoy
          </button>
          <button type="button" className={`chip-fecha ${fecha === fechaDeAyer(fechaNegocio) ? 'activo' : ''}`} aria-pressed={fecha === fechaDeAyer(fechaNegocio)} onClick={() => setFecha(fechaDeAyer(fechaNegocio))}>
            Ayer
          </button>
        </div>
        {fecha !== fechaNegocio && (
          <p className="acciones">
            <button type="button" className="secundario" onClick={() => setFecha(fechaNegocio)}>
              Usar la fecha de hoy
            </button>
          </p>
        )}
        <div>
          <Campo etiqueta="Concepto (opcional)">
            <input value={concepto} onChange={(e) => setConcepto(e.target.value)} maxLength={200} />
          </Campo>
          {sugerida && <SugerenciaDeCategoria sugerida={sugerida} elegida={categoria} alUsar={setCategoria} />}
        </div>
      </div>
      {tipo === 'PAGO_DEUDA' && deudas.datos?.length === 0 && (
        <p className="caja info">Aún no tienes deudas registradas. Créalas primero en Patrimonio.</p>
      )}
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      {error?.codigo === 'PERIODO_CERRADO' && <p className="caja info">Ese mes está cerrado. Reábrelo en Periodos para modificar sus movimientos.</p>}
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar'}
        </button>
        <button type="button" className="secundario" onClick={props.alCancelar}>
          Cancelar
        </button>
      </p>
    </form>
  )
}
