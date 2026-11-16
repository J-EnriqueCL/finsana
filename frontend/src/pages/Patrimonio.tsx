import { useState, type FormEvent } from 'react'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Activo, Deuda, Pasivo, TipoActivo, TipoDeuda } from '../api/tipos'
import { Aviso, Cargando, CajaError, Campo, aApiError, useCarga } from '../components/ui'
import { useCatalogo } from '../hooks'
import { etiqueta, mostrarImporte, normalizarImporte, normalizarTasa } from '../util/formato'

type Pestana = 'deudas' | 'activos' | 'pasivos'

/** Deudas, activos (con la marca de reserva de emergencia) y otros pasivos. Son saldos ACTUALES, sin historial. */
export function Patrimonio() {
  const [pestana, setPestana] = useState<Pestana>('deudas')
  return (
    <section>
      <h1>Mis cuentas</h1>
      <p>Tus activos, deudas y otros pasivos. Los registras tú a mano: FinSana no se conecta con bancos ni con ninguna otra cuenta.</p>
      <Aviso>
        Aquí registras tus saldos <strong>actuales</strong>. Para que un mes cuente en el análisis, declara sus saldos al cierre en{' '}
        <em>Periodos</em>: los saldos actuales nunca se guardan solos como históricos.
      </Aviso>
      <div className="pestanas" role="tablist">
        {(['deudas', 'activos', 'pasivos'] as Pestana[]).map((p) => (
          <button key={p} type="button" role="tab" aria-selected={pestana === p} className={pestana === p ? 'activo' : ''} onClick={() => setPestana(p)}>
            {p === 'deudas' ? 'Deudas' : p === 'activos' ? 'Activos y reserva' : 'Otros pasivos'}
          </button>
        ))}
      </div>
      {pestana === 'deudas' && <PanelDeudas />}
      {pestana === 'activos' && <PanelActivos />}
      {pestana === 'pasivos' && <PanelPasivos />}
    </section>
  )
}

// ------------------------------------------------------------------------------------------------ deudas

function PanelDeudas() {
  const [verInactivas, setVerInactivas] = useState(false)
  const [editando, setEditando] = useState<Deuda | 'nueva' | null>(null)
  const [saldoDe, setSaldoDe] = useState<Deuda | null>(null)
  const catalogo = useCatalogo()
  const lista = useCarga(() => svc.deudas(verInactivas ? undefined : true), [verInactivas])

  return (
    <div>
      <div className="filtros">
        <label className="campo en-linea casilla">
          <input type="checkbox" checked={verInactivas} onChange={(e) => setVerInactivas(e.target.checked)} />
          <span>Mostrar deudas inactivas</span>
        </label>
        <button type="button" onClick={() => setEditando('nueva')}>
          Nueva deuda
        </button>
      </div>
      <p className="nota">
        La cuota mensual es la <strong>prevista</strong> (entra en la carga de deuda del análisis). Registrar un pago no cambia el saldo:
        actualízalo aquí de forma explícita. Las deudas no se borran, se desactivan.
      </p>

      {editando && catalogo.datos && (
        <FormularioDeuda
          deuda={editando === 'nueva' ? null : editando}
          tipos={catalogo.datos.tiposDeuda}
          alCerrar={(recargar) => {
            setEditando(null)
            if (recargar) lista.recargar()
          }}
        />
      )}
      {saldoDe && (
        <FormularioSaldo
          deuda={saldoDe}
          alCerrar={(recargar) => {
            setSaldoDe(null)
            if (recargar) lista.recargar()
          }}
        />
      )}

      {lista.cargando && <Cargando />}
      <CajaError error={lista.error} alReintentar={lista.recargar} />
      <CajaError error={catalogo.error} />
      {lista.datos && lista.datos.length === 0 && <p className="estado">No hay deudas.</p>}
      <ul className="lista">
        {(lista.datos ?? []).map((d) => (
          <li key={d.id} className={`fila ${d.activa ? '' : 'inactiva'}`}>
            <div className="fila-principal">
              <strong>
                {d.nombre} <small>({etiqueta(d.tipo)})</small>
              </strong>
              <span className="importe">{mostrarImporte(d.saldoActual)}</span>
            </div>
            <div className="fila-secundaria">
              <span>
                Cuota prevista {mostrarImporte(d.pagoMensual)}
                {d.tasaInteresAnual !== null ? ` · tasa anual ${mostrarImporte(d.tasaInteresAnual)} %` : ''}
                {d.activa ? '' : ' · inactiva'}
              </span>
              <span className="acciones">
                <button type="button" className="enlace" onClick={() => setSaldoDe(d)}>
                  Actualizar saldo
                </button>
                <button type="button" className="enlace" onClick={() => setEditando(d)}>
                  Editar
                </button>
              </span>
            </div>
          </li>
        ))}
      </ul>
    </div>
  )
}

function FormularioDeuda({ deuda, tipos, alCerrar }: { deuda: Deuda | null; tipos: TipoDeuda[]; alCerrar: (recargar: boolean) => void }) {
  const [nombre, setNombre] = useState(deuda?.nombre ?? '')
  const [tipo, setTipo] = useState<TipoDeuda>(deuda?.tipo ?? 'TARJETA_CREDITO')
  const [saldo, setSaldo] = useState('')
  const [cuota, setCuota] = useState(deuda?.pagoMensual ?? '')
  const [tasa, setTasa] = useState(deuda?.tasaInteresAnual ?? '')
  const [activa, setActiva] = useState(deuda?.activa ?? true)
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    const pagoMensual = normalizarImporte(cuota)
    if (!pagoMensual) return setAviso('La cuota mensual prevista debe ser un importe válido (hasta 2 decimales).')
    const tasaTexto = tasa.trim()
    const tasaInteresAnual = tasaTexto ? (normalizarTasa(tasaTexto) ?? undefined) : undefined
    if (tasaTexto && !tasaInteresAnual) return setAviso('La tasa anual admite hasta 4 enteros y 2 decimales.')
    setEnviando(true)
    try {
      if (deuda) {
        await svc.editarDeuda(deuda.id, { nombre: nombre.trim(), tipo, pagoMensual, tasaInteresAnual, activa })
      } else {
        const saldoActual = normalizarImporte(saldo)
        if (!saldoActual) {
          setEnviando(false)
          return setAviso('El saldo actual debe ser un importe válido (hasta 2 decimales).')
        }
        await svc.crearDeuda({ nombre: nombre.trim(), tipo, saldoActual, pagoMensual, tasaInteresAnual, activa })
      }
      alCerrar(true)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{deuda ? 'Editar deuda' : 'Nueva deuda'}</h2>
      <div className="rejilla-form">
        <Campo etiqueta="Nombre">
          <input value={nombre} onChange={(e) => setNombre(e.target.value)} required maxLength={120} />
        </Campo>
        <Campo etiqueta="Tipo">
          <select value={tipo} onChange={(e) => setTipo(e.target.value as TipoDeuda)}>
            {tipos.map((t) => (
              <option key={t} value={t}>
                {etiqueta(t)}
              </option>
            ))}
          </select>
        </Campo>
        {!deuda && (
          <Campo etiqueta="Saldo actual">
            <input value={saldo} onChange={(e) => setSaldo(e.target.value)} inputMode="decimal" required placeholder="0.00" />
          </Campo>
        )}
        <Campo etiqueta="Cuota mensual prevista">
          <input value={cuota} onChange={(e) => setCuota(e.target.value)} inputMode="decimal" required placeholder="0.00" />
        </Campo>
        <Campo etiqueta="Tasa de interés anual (opcional)" ayuda="En porcentaje.">
          <input value={tasa} onChange={(e) => setTasa(e.target.value)} inputMode="decimal" />
        </Campo>
        <label className="campo casilla">
          <input type="checkbox" checked={activa} onChange={(e) => setActiva(e.target.checked)} />
          <span>Deuda activa (entra en las cuotas previstas)</span>
        </label>
      </div>
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar'}
        </button>
        <button type="button" className="secundario" onClick={() => alCerrar(false)}>
          Cancelar
        </button>
      </p>
    </form>
  )
}

function FormularioSaldo({ deuda, alCerrar }: { deuda: Deuda; alCerrar: (recargar: boolean) => void }) {
  const [saldo, setSaldo] = useState(deuda.saldoActual)
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    const valor = normalizarImporte(saldo)
    if (!valor) return setAviso('Escribe un saldo válido (hasta 2 decimales).')
    setEnviando(true)
    try {
      await svc.actualizarSaldoDeuda(deuda.id, valor)
      alCerrar(true)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>Actualizar saldo de «{deuda.nombre}»</h2>
      <Campo etiqueta="Saldo actual" ayuda="Operación explícita: los pagos registrados no modifican este valor.">
        <input value={saldo} onChange={(e) => setSaldo(e.target.value)} inputMode="decimal" required />
      </Campo>
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          Guardar saldo
        </button>
        <button type="button" className="secundario" onClick={() => alCerrar(false)}>
          Cancelar
        </button>
      </p>
    </form>
  )
}

// ------------------------------------------------------------------------------------------------ activos

function PanelActivos() {
  const [editando, setEditando] = useState<Activo | 'nuevo' | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const catalogo = useCatalogo()
  const lista = useCarga(() => svc.activos(), [])

  async function alternarReserva(a: Activo) {
    setError(null)
    try {
      await svc.marcarReserva(a.id, !a.esReservaEmergencia)
      lista.recargar()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  async function borrar(a: Activo) {
    if (!window.confirm(`¿Eliminar el activo «${a.nombre}»?`)) return
    setError(null)
    try {
      await svc.eliminarActivo(a.id)
      lista.recargar()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  return (
    <div>
      <div className="filtros">
        <button type="button" onClick={() => setEditando('nuevo')}>
          Nuevo activo
        </button>
      </div>
      <p className="nota">
        La reserva de emergencia se marca sobre el <strong>valor completo</strong> de un activo líquido y forma parte de los activos
        totales (no se suma otra vez). Si solo una parte está reservada, registra dos activos distintos. El tipo de un activo no se puede
        cambiar.
      </p>
      {editando && catalogo.datos && (
        <FormularioActivo
          activo={editando === 'nuevo' ? null : editando}
          tipos={catalogo.datos.tiposActivo}
          alCerrar={(recargar) => {
            setEditando(null)
            if (recargar) lista.recargar()
          }}
        />
      )}
      {lista.cargando && <Cargando />}
      <CajaError error={lista.error} alReintentar={lista.recargar} />
      <CajaError error={error} />
      {lista.datos && lista.datos.length === 0 && <p className="estado">No hay activos.</p>}
      <ul className="lista">
        {(lista.datos ?? []).map((a) => (
          <li key={a.id} className="fila">
            <div className="fila-principal">
              <strong>
                {a.nombre} <small>({etiqueta(a.tipo)})</small>
              </strong>
              <span className="importe">{mostrarImporte(a.valor)}</span>
            </div>
            <div className="fila-secundaria">
              <span>{a.esReservaEmergencia ? <span className="chip ok">Reserva de emergencia</span> : ' '}</span>
              <span className="acciones">
                {a.tipo === 'LIQUIDO' && (
                  <button type="button" className="enlace" onClick={() => alternarReserva(a)}>
                    {a.esReservaEmergencia ? 'Quitar de la reserva' : 'Marcar como reserva'}
                  </button>
                )}
                <button type="button" className="enlace" onClick={() => setEditando(a)}>
                  Editar
                </button>
                <button type="button" className="enlace peligro" onClick={() => borrar(a)}>
                  Eliminar
                </button>
              </span>
            </div>
          </li>
        ))}
      </ul>
    </div>
  )
}

function FormularioActivo({ activo, tipos, alCerrar }: { activo: Activo | null; tipos: TipoActivo[]; alCerrar: (recargar: boolean) => void }) {
  const [nombre, setNombre] = useState(activo?.nombre ?? '')
  const [tipo, setTipo] = useState<TipoActivo>(activo?.tipo ?? 'LIQUIDO')
  const [valor, setValor] = useState(activo?.valor ?? '')
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    const importe = normalizarImporte(valor)
    if (!importe) return setAviso('El valor debe ser un importe válido (hasta 2 decimales).')
    setEnviando(true)
    try {
      if (activo) await svc.editarActivo(activo.id, { nombre: nombre.trim(), valor: importe })
      else await svc.crearActivo({ nombre: nombre.trim(), tipo, valor: importe })
      alCerrar(true)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{activo ? 'Editar activo' : 'Nuevo activo'}</h2>
      <div className="rejilla-form">
        <Campo etiqueta="Nombre">
          <input value={nombre} onChange={(e) => setNombre(e.target.value)} required maxLength={120} />
        </Campo>
        <Campo etiqueta="Tipo" ayuda={activo ? 'El tipo no se puede cambiar.' : undefined}>
          <select value={tipo} disabled={!!activo} onChange={(e) => setTipo(e.target.value as TipoActivo)}>
            {tipos.map((t) => (
              <option key={t} value={t}>
                {etiqueta(t)}
              </option>
            ))}
          </select>
        </Campo>
        <Campo etiqueta="Valor">
          <input value={valor} onChange={(e) => setValor(e.target.value)} inputMode="decimal" required placeholder="0.00" />
        </Campo>
      </div>
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar'}
        </button>
        <button type="button" className="secundario" onClick={() => alCerrar(false)}>
          Cancelar
        </button>
      </p>
    </form>
  )
}

// ------------------------------------------------------------------------------------------------ pasivos

function PanelPasivos() {
  const [editando, setEditando] = useState<Pasivo | 'nuevo' | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const lista = useCarga(() => svc.pasivos(), [])

  async function borrar(p: Pasivo) {
    if (!window.confirm(`¿Eliminar el pasivo «${p.nombre}»?`)) return
    setError(null)
    try {
      await svc.eliminarPasivo(p.id)
      lista.recargar()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  return (
    <div>
      <div className="filtros">
        <button type="button" onClick={() => setEditando('nuevo')}>
          Nuevo pasivo
        </button>
      </div>
      <p className="nota">Otros pasivos que no son deudas con cuota (p. ej. un adeudo familiar). Suman a los pasivos totales.</p>
      {editando && (
        <FormularioPasivo
          pasivo={editando === 'nuevo' ? null : editando}
          alCerrar={(recargar) => {
            setEditando(null)
            if (recargar) lista.recargar()
          }}
        />
      )}
      {lista.cargando && <Cargando />}
      <CajaError error={lista.error} alReintentar={lista.recargar} />
      <CajaError error={error} />
      {lista.datos && lista.datos.length === 0 && <p className="estado">No hay otros pasivos.</p>}
      <ul className="lista">
        {(lista.datos ?? []).map((p) => (
          <li key={p.id} className="fila">
            <div className="fila-principal">
              <strong>{p.nombre}</strong>
              <span className="importe">{mostrarImporte(p.monto)}</span>
            </div>
            <div className="fila-secundaria">
              <span>&nbsp;</span>
              <span className="acciones">
                <button type="button" className="enlace" onClick={() => setEditando(p)}>
                  Editar
                </button>
                <button type="button" className="enlace peligro" onClick={() => borrar(p)}>
                  Eliminar
                </button>
              </span>
            </div>
          </li>
        ))}
      </ul>
    </div>
  )
}

function FormularioPasivo({ pasivo, alCerrar }: { pasivo: Pasivo | null; alCerrar: (recargar: boolean) => void }) {
  const [nombre, setNombre] = useState(pasivo?.nombre ?? '')
  const [monto, setMonto] = useState(pasivo?.monto ?? '')
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)
  const [enviando, setEnviando] = useState(false)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    const importe = normalizarImporte(monto)
    if (!importe) return setAviso('El monto debe ser un importe válido (hasta 2 decimales).')
    setEnviando(true)
    try {
      const cuerpo = { nombre: nombre.trim(), monto: importe }
      if (pasivo) await svc.editarPasivo(pasivo.id, cuerpo)
      else await svc.crearPasivo(cuerpo)
      alCerrar(true)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <form className="tarjeta" onSubmit={enviar}>
      <h2>{pasivo ? 'Editar pasivo' : 'Nuevo pasivo'}</h2>
      <div className="rejilla-form">
        <Campo etiqueta="Nombre">
          <input value={nombre} onChange={(e) => setNombre(e.target.value)} required maxLength={120} />
        </Campo>
        <Campo etiqueta="Monto">
          <input value={monto} onChange={(e) => setMonto(e.target.value)} inputMode="decimal" required placeholder="0.00" />
        </Campo>
      </div>
      {aviso && <p className="caja alerta">{aviso}</p>}
      <CajaError error={error} />
      <p className="acciones">
        <button type="submit" disabled={enviando}>
          {enviando ? 'Guardando…' : 'Guardar'}
        </button>
        <button type="button" className="secundario" onClick={() => alCerrar(false)}>
          Cancelar
        </button>
      </p>
    </form>
  )
}
