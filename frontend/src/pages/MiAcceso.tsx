import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import * as dr from '../api/derechos'
import type { EstadoDerecho, TipoCompra } from '../api/derechos'
import { ApiError } from '../api/http'
import { Aviso, CajaError, Cargando, aApiError } from '../components/ui'
import {
  BORRAR_CUENTA_ADVERTENCIA_DATOS, BORRAR_CUENTA_QUE_HACE, BORRAR_CUENTA_RESTAURAR, BORRAR_CUENTA_TUS_DATOS, CUENTA_BORRADA, GARANTIA_DE_DATOS, NOTA_DE_PRECIO, NOTA_DE_RESTAURAR, PROMESA_DE_RENOVACION, QUE_INCLUYE_LA_COMPRA,
  avisoDeCaducidad, mensajeDeCompra, precioDe, textoDeEstado,
} from '../util/derechos'

/**
 * «Mi acceso» (alcance B, S9): el estado del acceso para crear análisis nuevos, la compra, la renovación y la restauración. Solo existe con la capacidad
 * `derechos` (variante comercial). Lo ya creado no depende de nada de esto.
 */
export function MiAcceso() {
  const [estado, setEstado] = useState<EstadoDerecho | null>(null)
  const [error, setError] = useState<ApiError | null>(null)
  const [ocupado, setOcupado] = useState(false)
  const [borrada, setBorrada] = useState(false)
  const activo = useRef(true)

  const consultar = useCallback(async () => {
    try {
      const e = await dr.estadoDerecho()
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

  // Mientras Google Play o el servicio trabajan, se consulta el estado cada poco.
  const enCurso = estado ? dr.compraEnCurso(estado.compra.fase) : false
  useEffect(() => {
    if (!enCurso) return
    const t = setInterval(() => void consultar(), 800)
    return () => clearInterval(t)
  }, [enCurso, consultar])

  async function accion(f: () => Promise<unknown>) {
    setError(null)
    setOcupado(true)
    try {
      await f()
      await consultar()
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setOcupado(false)
    }
  }

  /** Borrar la cuenta no vuelve a consultar el estado: la sesión se cierra y la pantalla se retira. */
  async function borrarCuenta(borrarDatos: boolean) {
    setError(null)
    setOcupado(true)
    try {
      await dr.borrarCuenta(borrarDatos)
      if (activo.current) setBorrada(true)
    } catch (err) {
      if (activo.current) setError(aApiError(err))
    } finally {
      if (activo.current) setOcupado(false)
    }
  }

  if (!estado) return error ? <CajaError error={error} alReintentar={() => void consultar()} /> : <Cargando />
  return (
    <>
      <CajaError error={error} />
      <MiAccesoVista
        estado={estado}
        ahora={new Date()}
        ocupado={ocupado}
        alComprar={(t) => void accion(() => dr.comprar(t))}
        alRestaurar={() => void accion(dr.restaurar)}
        borrada={borrada}
        alBorrarCuenta={(d) => void borrarCuenta(d)}
      />
    </>
  )
}

/** Presentación pura (sin red): se prueba con HTML estático. */
export function MiAccesoVista({
  estado, ahora, ocupado, alComprar, alRestaurar, borrada = false, alBorrarCuenta,
}: {
  estado: EstadoDerecho
  ahora: Date
  ocupado: boolean
  alComprar: (t: TipoCompra) => void
  alRestaurar: () => void
  borrada?: boolean
  alBorrarCuenta: (borrarDatosLocales: boolean) => void
}) {
  const texto = textoDeEstado(estado)
  const caducidad = avisoDeCaducidad(estado, ahora)
  const mensaje = mensajeDeCompra(estado.compra.fase, estado.compra.codigo)
  const bloqueado = ocupado || dr.compraEnCurso(estado.compra.fase)
  const precioCompra = precioDe(estado, 'COMPRA_INICIAL')
  const precioRenovacion = precioDe(estado, 'SUSCRIPCION')

  return (
    <section data-mi-acceso>
      <h1>Mi acceso</h1>
      <Aviso tono="info">{GARANTIA_DE_DATOS}</Aviso>

      <div className="tarjeta tarjeta-estado" data-estado-acceso={estado.vigente ? 'vigente' : estado.motivo}>
        <h2>{texto.titulo}</h2>
        <p className={`caja ${texto.tono}`}>{texto.detalle}</p>
        {caducidad && (
          <p className="caja alerta" data-caducidad={caducidad.nivel}>
            {caducidad.texto}
          </p>
        )}
      </div>

      {mensaje && (
        <p className={`caja ${mensaje.tono}`} aria-live="polite" data-compra={estado.compra.fase}>
          {mensaje.texto}
        </p>
      )}

      <div className="tarjeta">
        <h2>Compra inicial</h2>
        <p>{QUE_INCLUYE_LA_COMPRA}</p>
        <p className="nota" data-precio="compra">
          {precioCompra ? `Precio: ${precioCompra}.` : NOTA_DE_PRECIO}
        </p>
        <p className="acciones">
          <button type="button" disabled={bloqueado || estado.vigente} data-accion="comprar" onClick={() => alComprar('COMPRA_INICIAL')}>
            Comprar
          </button>
        </p>
        {estado.vigente && <p className="nota">Ya tienes acceso vigente: no hace falta comprar otra vez.</p>}
      </div>

      <div className="tarjeta">
        <h2>Renovación anual (opcional)</h2>
        <p>{PROMESA_DE_RENOVACION}</p>
        <p className="nota" data-precio="renovacion">
          {precioRenovacion ? `Precio: ${precioRenovacion} al año.` : NOTA_DE_PRECIO}
        </p>
        <p className="acciones">
          <button type="button" className="secundario" disabled={bloqueado} data-accion="renovar" onClick={() => alComprar('SUSCRIPCION')}>
            Renovar
          </button>
        </p>
        <p className="nota">Puedes cancelar la renovación cuando quieras desde Google Play; conservas el acceso hasta el final del periodo ya pagado.</p>
      </div>

      <div className="tarjeta">
        <h2>Restaurar mis compras</h2>
        <p>{NOTA_DE_RESTAURAR}</p>
        <p className="acciones">
          <button type="button" className="secundario" disabled={bloqueado} data-accion="restaurar" onClick={alRestaurar}>
            Restaurar mis compras
          </button>
        </p>
      </div>

      <BorrarCuenta ocupado={ocupado || bloqueado} borrada={borrada} alBorrar={alBorrarCuenta} />

      <p className="nota">
        Tus datos se exportan desde <Link to="/respaldo">Respaldo</Link>, siempre y sin costo.
      </p>
    </section>
  )
}

/** «Borrar mi cuenta»: confirmación explícita en dos pasos y elección expresa sobre los datos de este teléfono (por omisión se conservan). */
export function BorrarCuenta({ ocupado, borrada, alBorrar }: { ocupado: boolean; borrada: boolean; alBorrar: (borrarDatosLocales: boolean) => void }) {
  const [confirmando, setConfirmando] = useState(false)
  const [borrarDatos, setBorrarDatos] = useState(false)
  return (
    <BorrarCuentaVista
      confirmando={confirmando}
      borrarDatos={borrarDatos}
      ocupado={ocupado}
      borrada={borrada}
      alPedir={() => setConfirmando(true)}
      alCancelar={() => setConfirmando(false)}
      alElegir={setBorrarDatos}
      alConfirmar={() => alBorrar(borrarDatos)}
    />
  )
}

/** Presentación pura (sin estado): se prueba con HTML estático. */
export function BorrarCuentaVista({
  confirmando, borrarDatos, ocupado, borrada, alPedir, alCancelar, alElegir, alConfirmar,
}: {
  confirmando: boolean
  borrarDatos: boolean
  ocupado: boolean
  borrada: boolean
  alPedir: () => void
  alCancelar: () => void
  alElegir: (borrarDatosLocales: boolean) => void
  alConfirmar: () => void
}) {
  return (
    <div className="tarjeta" data-borrar-cuenta>
      <h2>Borrar mi cuenta</h2>
      <p>{BORRAR_CUENTA_QUE_HACE}</p>
      <p>{BORRAR_CUENTA_RESTAURAR}</p>
      {borrada ? (
        <p className="caja ok" aria-live="polite" data-cuenta-borrada>
          {CUENTA_BORRADA}
        </p>
      ) : !confirmando ? (
        <p className="acciones">
          <button type="button" className="secundario" disabled={ocupado} data-accion="borrar-cuenta" onClick={alPedir}>
            Borrar mi cuenta…
          </button>
        </p>
      ) : (
        <fieldset data-confirmar-borrado disabled={ocupado}>
          <legend>¿Qué pasa con tus datos de este teléfono?</legend>
          <p className="nota">{BORRAR_CUENTA_TUS_DATOS}</p>
          <label>
            <input type="radio" name="datos-locales" checked={!borrarDatos} data-datos="conservar" onChange={() => alElegir(false)} /> Conservar mis datos en este teléfono
          </label>
          <br />
          <label>
            <input type="radio" name="datos-locales" checked={borrarDatos} data-datos="borrar" onChange={() => alElegir(true)} /> Borrar también mis datos de este teléfono
          </label>
          {borrarDatos && (
            <p className="caja alerta" data-advertencia-datos>
              {BORRAR_CUENTA_ADVERTENCIA_DATOS}
            </p>
          )}
          <p className="acciones">
            <button type="button" className="peligro" data-accion="confirmar-borrado" onClick={alConfirmar}>
              Sí, borrar mi cuenta
            </button>{' '}
            <button type="button" className="secundario" data-accion="cancelar-borrado" onClick={alCancelar}>
              Cancelar
            </button>
          </p>
        </fieldset>
      )}
    </div>
  )
}
