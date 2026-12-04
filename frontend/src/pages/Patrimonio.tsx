import { useState, type FormEvent, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import type { Activo, Deuda, Pasivo, Perfil, TipoActivo, TipoDeuda } from '../api/tipos'
import { Aviso, Cargando, CajaError, Campo, aApiError, useCarga } from '../components/ui'
import { useCatalogo, usePerfilPersonalizado } from '../hooks'
import { tieneCapacidad } from '../api/capacidades'
import { Info, TituloConInfo } from '../diseno/componentes'
import { IngresosContraGastos, PanoramaDeCuentas } from '../components/PanoramaDeCuentas'
import { etiqueta, mostrarImporte, normalizarImporte, normalizarTasa } from '../util/formato'
import {
  RUTA_FUNCIONES,
  accionesDeActivo,
  necesitaExistenciaDeDeudas,
  pestanaInicial,
  pestanasVisibles,
  puedeCrearDeuda,
  tiposDeActivoCreables,
  type PestanaCuentas,
} from '../util/modulos'

type Pestana = PestanaCuentas

/**
 * Deudas, activos (con la marca de reserva de emergencia) y otros pasivos. Son saldos ACTUALES, sin historial.
 *
 * Con la capacidad de personalización (B4a) el perfil decide qué accesos de CREACIÓN se ofrecen y cuál es la pestaña inicial (la primera habilitada);
 * sin ella, o con el perfil sin configurar, es la pantalla de siempre. El perfil se consulta solo con la capacidad y las deudas, solo con Deudas apagado.
 */
export function Patrimonio() {
  const { conCapacidad, cargando, perfil } = usePerfilPersonalizado()
  if (cargando) return <Cargando />
  // Solo con Deudas apagado hace falta saber si HAY deudas (para decidir si la pestaña sigue); si no, no se consulta nada de más.
  if (necesitaExistenciaDeDeudas(perfil, conCapacidad)) return <CuentasConExistencia perfil={perfil} />
  return <Cuentas perfil={perfil} hayDeudas={false} conCapacidad={conCapacidad} />
}

function CuentasConExistencia({ perfil }: { perfil: Perfil | null }) {
  const existencia = useCarga(() => svc.deudas(), [])
  if (existencia.cargando) return <Cargando />
  return <Cuentas perfil={perfil} hayDeudas={(existencia.datos?.length ?? 0) > 0} conCapacidad />
}

/** Las pestañas de Mis cuentas con el perfil ya conocido. La pestaña pedida por el atajo del enfoque solo cuenta con la capacidad y si está habilitada. */
export function Cuentas({ perfil, hayDeudas, conCapacidad }: { perfil: Perfil | null; hayDeudas: boolean; conCapacidad: boolean }) {
  const [params] = useSearchParams()
  const visibles = pestanasVisibles(perfil, hayDeudas)
  const pedida = conCapacidad ? (params.get('pestana') as Pestana | null) : null
  const [version, setVersion] = useState(0) // sube cuando se guarda algo en una pestaña: el panorama se vuelve a leer
  const alCambiar = () => setVersion((v) => v + 1)
  const [pestana, setPestana] = useState<Pestana>(() => (pedida && visibles.includes(pedida) ? pedida : pestanaInicial(perfil, hayDeudas)))
  // Rediseño (solo `prueba`): las explicaciones largas pasan a «ⓘ» para que la cifra y la dona suban.
  const nuevo = tieneCapacidad('disenoNuevo')
  const quienRegistra = <p>Tus activos, deudas y otros pasivos. Los registras tú a mano: FinSana no se conecta con bancos ni con ninguna otra cuenta.</p>
  const saldosActuales = (
    <Aviso>
      Aquí registras tus saldos <strong>actuales</strong>. Para que un mes cuente en el análisis, declara sus saldos al cierre en <em>Periodos</em>: los saldos
      actuales nunca se guardan solos como históricos.
    </Aviso>
  )
  return (
    <section>
      {nuevo ? (
        <TituloConInfo titulo="Mis cuentas">
          {quienRegistra}
          {saldosActuales}
        </TituloConInfo>
      ) : (
        <>
          <h1>Mis cuentas</h1>
          {quienRegistra}
          {saldosActuales}
        </>
      )}
      <PanoramaDeCuentas perfil={perfil} version={version} />
      <IngresosContraGastos />
      <div className="pestanas" role="tablist">
        {visibles.map((p) => (
          <button key={p} type="button" role="tab" aria-selected={pestana === p} className={pestana === p ? 'activo' : ''} onClick={() => setPestana(p)}>
            {p === 'deudas' ? 'Deudas' : p === 'activos' ? 'Activos y reserva' : 'Otros pasivos'}
          </button>
        ))}
      </div>
      {pestana === 'deudas' && <PanelDeudas perfil={perfil} alCambiar={alCambiar} />}
      {pestana === 'activos' && <PanelActivos perfil={perfil} alCambiar={alCambiar} />}
      {pestana === 'pasivos' && <PanelPasivos alCambiar={alCambiar} />}
    </section>
  )
}

/** Con el rediseño la explicación queda a un toque; sin él, a la vista como siempre. */
function NotaLarga({ resumen, children }: { resumen: string; children: ReactNode }) {
  if (!tieneCapacidad('disenoNuevo')) return <>{children}</>
  return (
    <Info resumen={resumen}>
      {children}
    </Info>
  )
}

// ------------------------------------------------------------------------------------------------ deudas

export function PanelDeudas({ perfil, alCambiar }: { perfil: Perfil | null; alCambiar?: () => void }) {
  const [verInactivas, setVerInactivas] = useState(false)
  const [editando, setEditando] = useState<Deuda | 'nueva' | null>(null)
  const [saldoDe, setSaldoDe] = useState<Deuda | null>(null)
  const catalogo = useCatalogo()
  const lista = useCarga(() => svc.deudas(verInactivas ? undefined : true), [verInactivas])
  const recargarTodo = () => {
    lista.recargar()
    alCambiar?.() // el panorama de arriba se vuelve a leer
  }

  return (
    <div>
      <div className="filtros">
        <label className="campo en-linea casilla">
          <input type="checkbox" checked={verInactivas} onChange={(e) => setVerInactivas(e.target.checked)} />
          <span>Mostrar deudas inactivas</span>
        </label>
        {puedeCrearDeuda(perfil) && (
          <button type="button" onClick={() => setEditando('nueva')}>
            Nueva deuda
          </button>
        )}
      </div>
      {!puedeCrearDeuda(perfil) && (
        <p className="caja info" data-sin-alta="deudas">
          Deudas está desactivado en tu perfil: aquí sigues viendo, editando y actualizando las deudas que ya tienes. <Link to={RUTA_FUNCIONES}>Reactivar Deudas</Link>
        </p>
      )}
      <NotaLarga resumen="Sobre cuotas y saldos">
        <p className="nota">
          La cuota mensual es la <strong>prevista</strong> (entra en la carga de deuda del análisis). Registrar un pago no cambia el saldo:
          actualízalo aquí de forma explícita. Las deudas no se borran, se desactivan.
        </p>
      </NotaLarga>

      {editando && catalogo.datos && (
        <FormularioDeuda
          deuda={editando === 'nueva' ? null : editando}
          tipos={catalogo.datos.tiposDeuda}
          alCerrar={(recargar) => {
            setEditando(null)
            if (recargar) recargarTodo()
          }}
        />
      )}
      {saldoDe && (
        <FormularioSaldo
          deuda={saldoDe}
          alCerrar={(recargar) => {
            setSaldoDe(null)
            if (recargar) recargarTodo()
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

export function PanelActivos({ perfil, alCambiar }: { perfil: Perfil | null; alCambiar?: () => void }) {
  const [editando, setEditando] = useState<Activo | 'nuevo' | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const catalogo = useCatalogo()
  const lista = useCarga(() => svc.activos(), [])
  const recargarTodo = () => {
    lista.recargar()
    alCambiar?.()
  }

  async function alternarReserva(a: Activo) {
    setError(null)
    try {
      await svc.marcarReserva(a.id, !a.esReservaEmergencia)
      recargarTodo()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  async function borrar(a: Activo) {
    if (!window.confirm(`¿Eliminar el activo «${a.nombre}»?`)) return
    setError(null)
    try {
      await svc.eliminarActivo(a.id)
      recargarTodo()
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
      <NotaLarga resumen="Sobre la reserva de emergencia">
        <p className="nota">
          La reserva de emergencia se marca sobre el <strong>valor completo</strong> de un activo líquido y forma parte de los activos
          totales (no se suma otra vez). Si solo una parte está reservada, registra dos activos distintos. El tipo de un activo no se puede
          cambiar.
        </p>
      </NotaLarga>
      {editando && catalogo.datos && (
        <FormularioActivo
          activo={editando === 'nuevo' ? null : editando}
          tipos={editando === 'nuevo' ? tiposDeActivoCreables(perfil, catalogo.datos.tiposActivo) : catalogo.datos.tiposActivo}
          alCerrar={(recargar) => {
            setEditando(null)
            if (recargar) recargarTodo()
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
                <AccionReserva activo={a} perfil={perfil} alAlternar={() => void alternarReserva(a)} />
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

/** «Marcar como reserva» (creación de la marca) solo con Reserva activa; «Quitar de la reserva» permanece en un activo ya marcado. Sin perfil, como siempre. */
export function AccionReserva({ activo, perfil, alAlternar }: { activo: Activo; perfil: Perfil | null; alAlternar: () => void }) {
  const { marcarReserva, quitarReserva } = accionesDeActivo(perfil, activo)
  if (!marcarReserva && !quitarReserva) return null
  return (
    <button type="button" className="enlace" onClick={alAlternar}>
      {quitarReserva ? 'Quitar de la reserva' : 'Marcar como reserva'}
    </button>
  )
}

export function FormularioActivo({ activo, tipos, alCerrar }: { activo: Activo | null; tipos: TipoActivo[]; alCerrar: (recargar: boolean) => void }) {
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

function PanelPasivos({ alCambiar }: { alCambiar?: () => void }) {
  const [editando, setEditando] = useState<Pasivo | 'nuevo' | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const lista = useCarga(() => svc.pasivos(), [])
  const recargarTodo = () => {
    lista.recargar()
    alCambiar?.()
  }

  async function borrar(p: Pasivo) {
    if (!window.confirm(`¿Eliminar el pasivo «${p.nombre}»?`)) return
    setError(null)
    try {
      await svc.eliminarPasivo(p.id)
      recargarTodo()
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
            if (recargar) recargarTodo()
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
