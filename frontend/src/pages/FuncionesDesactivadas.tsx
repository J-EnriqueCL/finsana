import { useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { ApiError } from '../api/http'
import { tieneCapacidad } from '../api/capacidades'
import type { Perfil } from '../api/tipos'
import { Cargando, CajaError, aApiError, useCarga } from '../components/ui'
import { funcionesDesactivadas, planDeReactivacion, textoDeLoActivado, textoDelConjunto, type ModuloDesactivable, type PlanDeReactivacion } from '../util/modulos'

const DESCRIPCION: Record<ModuloDesactivable, string> = {
  moduloDeudas: 'Tus deudas, sus saldos y cuotas previstas.',
  moduloReserva: 'Marcar cuánto de tu dinero líquido es tu reserva para emergencias.',
  moduloInversiones: 'Registrar lo que tienes invertido.',
  moduloAnalisis: 'Evaluar un mes cerrado con recomendaciones generales. Necesita Deudas y Reserva activas.',
}

/**
 * Funciones desactivadas (B4a, solo con la capacidad): lo que el perfil tiene apagado, con «Reactivar». Ocultar una función no borra datos ni
 * impide reactivarla; reactivar cambia la configuración del perfil, y por eso pide confirmación y se guarda con UN solo `PUT /perfil`.
 */
export function FuncionesDesactivadas() {
  const consulta = useCarga(svc.perfil, [])
  // Solo la primera carga reemplaza la pantalla: al recargar tras reactivar, el aviso de «Listo» debe seguir a la vista.
  if (consulta.cargando && !consulta.datos) return <Cargando />
  if (!consulta.datos) return <CajaError error={consulta.error} alReintentar={consulta.recargar} />
  return <Contenido perfil={consulta.datos.perfil} alGuardado={consulta.recargar} />
}

function Contenido({ perfil, alGuardado }: { perfil: Perfil | null; alGuardado: () => void }) {
  const [pendiente, setPendiente] = useState<ModuloDesactivable | null>(null)
  const [enCurso, setEnCurso] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const [hecho, setHecho] = useState<string | null>(null)
  const ocupado = useRef(false)

  const plan = perfil && pendiente ? planDeReactivacion(perfil, pendiente) : null

  async function confirmar() {
    if (!plan || ocupado.current) return
    ocupado.current = true
    setEnCurso(true)
    setError(null)
    try {
      await svc.guardarPerfil(plan.borrador)
      setHecho(textoDeLoActivado(plan))
      setPendiente(null)
      alGuardado()
    } catch (e) {
      setError(aApiError(e))
    } finally {
      ocupado.current = false
      setEnCurso(false)
    }
  }

  return (
    <ListaFunciones
      perfil={perfil}
      pendiente={pendiente}
      plan={plan}
      enCurso={enCurso}
      error={error}
      hecho={hecho}
      alElegir={(m) => {
        setHecho(null)
        setError(null)
        setPendiente(m)
      }}
      alConfirmar={() => void confirmar()}
      alCancelar={() => setPendiente(null)}
    />
  )
}

export function ListaFunciones({
  perfil,
  pendiente,
  plan,
  enCurso,
  error,
  hecho,
  alElegir,
  alConfirmar,
  alCancelar,
}: {
  perfil: Perfil | null
  pendiente: ModuloDesactivable | null
  /** Lo que pasaría al confirmar, calculado con las reglas del perfil. */
  plan: PlanDeReactivacion | null
  enCurso: boolean
  error: ApiError | null
  hecho: string | null
  alElegir: (m: ModuloDesactivable) => void
  alConfirmar: () => void
  alCancelar: () => void
}) {
  const lista = funcionesDesactivadas(perfil)
  return (
    <section data-funciones-desactivadas>
      <h1>Funciones desactivadas</h1>
      <p className="nota">Lo que apagaste no se borra: tus datos siguen guardados y cuentan en tus cálculos. Puedes reactivarlo cuando quieras.</p>
      <CajaError error={error} />
      {hecho && (
        <p className="caja ok" role="status">
          {hecho}
        </p>
      )}
      {lista.length === 0 && <p className="estado">No hay funciones desactivadas.</p>}
      <ul className="modulos">
        {lista.map((f) => (
          <li key={f.modulo} data-modulo={f.modulo}>
            <strong>{f.nombre}</strong>
            <small>{DESCRIPCION[f.modulo]}</small>
            {pendiente === f.modulo && plan ? (
              <div className="caja info" data-confirmar={f.modulo}>
                <p>
                  <strong>{textoDelConjunto(plan)}</strong>
                </p>
                <p>Cambia la configuración de tu perfil, no tus datos.</p>
                {plan.aviso && <p>{plan.aviso}</p>}
                <p className="acciones">
                  <button type="button" onClick={alConfirmar} disabled={enCurso}>
                    {enCurso ? 'Guardando…' : 'Confirmar'}
                  </button>
                  <button type="button" className="secundario" onClick={alCancelar} disabled={enCurso}>
                    Cancelar
                  </button>
                </p>
              </div>
            ) : (
              <button type="button" className="secundario" onClick={() => alElegir(f.modulo)} disabled={enCurso}>
                Reactivar
              </button>
            )}
          </li>
        ))}
      </ul>
      {tieneCapacidad('disenoNuevo') && lista.some((f) => f.modulo === 'moduloAnalisis') && (
        <p>
          <Link className="boton secundario" to="/analisis" data-acceso="analisis-guardados">
            Ver análisis guardados
          </Link>
        </p>
      )}
      <p className="acciones">
        <Link className="boton secundario" to="/mas">
          Volver
        </Link>
      </p>
    </section>
  )
}
