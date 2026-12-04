import { useEffect, useRef, useState, type ReactNode } from 'react'
import { FuncionNoDisponible } from './AvisosNativos'
import { useVolver } from '../util/useVolver'
import { Link, Outlet, useLocation } from 'react-router-dom'
import { IconoAsistente, IconoCuentas, IconoInicio, IconoMas, IconoMovimientos, IconoPerfil } from './Iconos'
import { tieneCapacidad } from '../api/capacidades'
import { chatDisponible } from '../util/chatActivo'
import { usePestanaQueCabe } from '../diseno/navegacionQueCabe'
import { useSesion } from '../auth/AuthContext'
import { CajaError, aApiError, useEnLinea } from './ui'
import { ApiError } from '../api/http'
import { esNativo } from '../api/transporte'
import { AvisoActualizacion } from '../pwa/AvisoActualizacion'
import { useAltoDeBarra } from '../diseno/barraInferior'
import { RUTA_CUESTIONARIO } from '../util/cuestionario'

/** Navegación corta: lo de todos los días a la vista y lo ocasional agrupado en «Más». Las rutas de siempre siguen existiendo. */
const ENLACES: Array<{ ruta: string; texto: string; icono: ReactNode; rutasPropias?: string[] }> = [
  { ruta: '/', texto: 'Inicio', icono: <IconoInicio /> },
  { ruta: '/movimientos', texto: 'Movimientos', icono: <IconoMovimientos /> },
  { ruta: '/patrimonio', texto: 'Mis cuentas', icono: <IconoCuentas /> },
  { ruta: '/mas', texto: 'Más', icono: <IconoMas />, rutasPropias: ['/mas', '/periodos', '/analisis', '/respaldo', '/mi-perfil'] },
]

/** V3: la pestaña central del chat (rediseño). */
const PESTANA_CHAT: (typeof ENLACES)[number] = { ruta: '/chat', texto: 'Chat', icono: <IconoAsistente /> }

export function enlacesDeNavegacion(conChat: boolean): typeof ENLACES {
  return conChat ? [...ENLACES.slice(0, 2), PESTANA_CHAT, ...ENLACES.slice(2)] : ENLACES
}

/** Marco de la aplicación autenticada: barra superior en PC, barra inferior en celular. */
export function Layout() {
  const { usuario, cerrarSesion, funcionNoDisponible, descartarAviso } = useSesion()
  const volver = useVolver()
  const enLinea = useEnLinea()
  // En la app Android no hay sesión que cerrar (un único usuario local) y funciona sin red: no se muestra «Salir» ni el aviso.
  const nativo = esNativo()
  const ubicacion = useLocation()
  const [error, setError] = useState<ApiError | null>(null)
  // El aviso de «no disponible» pertenece a la pantalla que lo provocó: al cambiar de pantalla se retira.
  useEffect(() => {
    descartarAviso()
  }, [ubicacion.pathname, descartarAviso])
  const barraInferior = useRef<HTMLElement>(null)
  useAltoDeBarra(barraInferior) // el botón flotante y el margen siguen el alto real de la barra (letra grande del sistema)
  // Rediseño (solo `prueba`): la cabecera es la nativa, con «Cuenta»; aquí queda solo la navegación.
  const nuevo = tieneCapacidad('disenoNuevo')
  // El cuestionario va a pantalla completa: sin navegación ni pie (la cabecera nativa, con «Cuenta», sigue).
  const completa = nuevo && ubicacion.pathname === RUTA_CUESTIONARIO
  const conChat = usePestanaQueCabe(barraInferior, nuevo && !completa && chatDisponible())

  async function salir() {
    setError(null)
    try {
      await cerrarSesion()
    } catch (e) {
      setError(aApiError(e))
    }
  }

  return (
    <div className={completa ? 'marco completa' : ubicacion.pathname === '/chat' ? 'marco conversacion' : 'marco'}>
      <header className={nuevo ? 'barra solo-navegacion' : 'barra'}>
        {!nuevo && <strong className="marca">FinSana</strong>}
        <nav ref={barraInferior} className="menu" aria-label="Principal">
          {enlacesDeNavegacion(conChat).map(({ ruta, texto, icono, rutasPropias }) => {
            const p = ubicacion.pathname
            const activo = rutasPropias ? rutasPropias.some((x) => p.startsWith(x)) : ruta === '/' ? p === '/' : p.startsWith(ruta)
            return (
              <Link key={ruta} to={ruta} className={[activo ? 'activo' : '', ruta === '/chat' ? 'pestana-chat' : ''].join(' ').trim() || undefined} aria-current={activo ? 'page' : undefined}>
                {icono}
                <span>{texto}</span>
              </Link>
            )
          })}
        </nav>
        {!nuevo && <div className="usuario">
          {nativo ? (
            // En el teléfono no hay otra cuenta: en lugar del nombre local («Yo») se ofrece lo que sí sirve, ir a Mi perfil.
            <Link to="/mi-perfil" className="perfil-enlace">
              <IconoPerfil />
              <span>Mi perfil</span>
            </Link>
          ) : (
            <>
              <span title={usuario?.email}>{usuario?.nombre}</span>
              <button type="button" className="secundario" onClick={salir}>
                Salir
              </button>
            </>
          )}
        </div>}
      </header>
      {!enLinea && !nativo && (
        <div className="caja alerta" role="status">
          Sin conexión: FinSana necesita red para consultar y guardar datos. No se guarda nada sin conexión.
        </div>
      )}
      <AvisoActualizacion />
      {error && <CajaError error={error} />}
      <main className="contenido">
        {funcionNoDisponible ? (
          <FuncionNoDisponible
            alVolver={() => {
              descartarAviso()
              volver()
            }}
          />
        ) : (
          <Outlet />
        )}
      </main>
      <footer className="pie">
        Herramienta educativa. Los puntajes y recomendaciones son generales y no constituyen asesoría financiera personalizada.
      </footer>
    </div>
  )
}
