import { useState } from 'react'
import { NavLink, Outlet } from 'react-router-dom'
import { useSesion } from '../auth/AuthContext'
import { CajaError, aApiError, useEnLinea } from './ui'
import { ApiError } from '../api/http'
import { esNativo } from '../api/transporte'
import { AvisoActualizacion } from '../pwa/AvisoActualizacion'

const ENLACES: Array<[string, string]> = [
  ['/', 'Resumen'],
  ['/movimientos', 'Movimientos'],
  ['/patrimonio', 'Patrimonio'],
  ['/periodos', 'Periodos'],
  ['/analisis', 'Análisis'],
]

/** Marco de la aplicación autenticada: barra superior en PC, barra inferior en celular. */
export function Layout() {
  const { usuario, cerrarSesion } = useSesion()
  const enLinea = useEnLinea()
  // En la app Android no hay sesión que cerrar (un único usuario local) y funciona sin red: no se muestra «Salir» ni el aviso.
  const nativo = esNativo()
  const [error, setError] = useState<ApiError | null>(null)

  async function salir() {
    setError(null)
    try {
      await cerrarSesion()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  return (
    <div className="marco">
      <header className="barra">
        <strong className="marca">FinSana</strong>
        <nav className="menu" aria-label="Principal">
          {(nativo ? [...ENLACES, ['/respaldo', 'Respaldo'] as [string, string]] : ENLACES).map(([ruta, texto]) => (
            <NavLink key={ruta} to={ruta} end={ruta === '/'} className={({ isActive }) => (isActive ? 'activo' : undefined)}>
              {texto}
            </NavLink>
          ))}
        </nav>
        <div className="usuario">
          <span title={usuario?.email}>{usuario?.nombre}</span>
          {!nativo && (
            <button type="button" className="secundario" onClick={salir}>
              Salir
            </button>
          )}
        </div>
      </header>
      {!enLinea && !nativo && (
        <div className="caja alerta" role="status">
          Sin conexión: FinSana necesita red para consultar y guardar datos. No se guarda nada sin conexión.
        </div>
      )}
      <AvisoActualizacion />
      {error && <CajaError error={error} />}
      <main className="contenido">
        <Outlet />
      </main>
      <footer className="pie">
        Herramienta educativa. Los puntajes y recomendaciones son generales y no constituyen asesoría financiera personalizada.
      </footer>
    </div>
  )
}
