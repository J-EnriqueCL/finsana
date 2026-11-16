import { useState, type ReactNode } from 'react'
import { Link, Outlet, useLocation } from 'react-router-dom'
import { IconoCuentas, IconoInicio, IconoMas, IconoMovimientos } from './Iconos'
import { useSesion } from '../auth/AuthContext'
import { CajaError, aApiError, useEnLinea } from './ui'
import { ApiError } from '../api/http'
import { esNativo } from '../api/transporte'
import { AvisoActualizacion } from '../pwa/AvisoActualizacion'

/** Navegación corta: lo de todos los días a la vista y lo ocasional agrupado en «Más». Las rutas de siempre siguen existiendo. */
const ENLACES: Array<{ ruta: string; texto: string; icono: ReactNode; rutasPropias?: string[] }> = [
  { ruta: '/', texto: 'Inicio', icono: <IconoInicio /> },
  { ruta: '/movimientos', texto: 'Movimientos', icono: <IconoMovimientos /> },
  { ruta: '/patrimonio', texto: 'Mis cuentas', icono: <IconoCuentas /> },
  { ruta: '/mas', texto: 'Más', icono: <IconoMas />, rutasPropias: ['/mas', '/periodos', '/analisis', '/respaldo'] },
]

/** Marco de la aplicación autenticada: barra superior en PC, barra inferior en celular. */
export function Layout() {
  const { usuario, cerrarSesion } = useSesion()
  const enLinea = useEnLinea()
  // En la app Android no hay sesión que cerrar (un único usuario local) y funciona sin red: no se muestra «Salir» ni el aviso.
  const nativo = esNativo()
  const ubicacion = useLocation()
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
          {ENLACES.map(({ ruta, texto, icono, rutasPropias }) => {
            const p = ubicacion.pathname
            const activo = rutasPropias ? rutasPropias.some((x) => p.startsWith(x)) : ruta === '/' ? p === '/' : p.startsWith(ruta)
            return (
              <Link key={ruta} to={ruta} className={activo ? 'activo' : undefined} aria-current={activo ? 'page' : undefined}>
                {icono}
                <span>{texto}</span>
              </Link>
            )
          })}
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
