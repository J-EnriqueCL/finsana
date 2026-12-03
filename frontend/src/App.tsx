import { Suspense, lazy } from 'react'
import { HashRouter, Navigate, Route, Routes } from 'react-router-dom'
import { ProveedorSesion, useSesion } from './auth/AuthContext'
import { Layout } from './components/Layout'
import { Cargando } from './components/ui'
import { Acceso } from './pages/Acceso'
import { Analizar } from './pages/Analizar'
import { AnalisisDetalle } from './pages/AnalisisDetalle'
import { AnalisisLista } from './pages/AnalisisLista'
import { Mas } from './pages/Mas'
import { MiPerfil } from './pages/MiPerfil'
import { Movimientos } from './pages/Movimientos'
import { Patrimonio } from './pages/Patrimonio'
import { Periodos } from './pages/Periodos'
import { Respaldo } from './pages/Respaldo'
import { Resumen } from './pages/Resumen'
import { esNativo } from './api/transporte'
import { leerCapacidades, tieneCapacidad } from './api/capacidades'
import { MiAcceso } from './pages/MiAcceso'
import { Cuestionario } from './pages/Cuestionario'
import { FuncionesDesactivadas } from './pages/FuncionesDesactivadas'
import { PrimerUso } from './pages/PrimerUso'
import { CON_CHAT, chatDisponible } from './util/chatActivo'
import { FuncionNoDisponible, SinDatosNativo } from './components/AvisosNativos'
import { useVolver } from './util/useVolver'
import { respaldoDisponible } from './util/respaldoDisponible'

// Chat financiero (Etapa 4): solo existe en la construcción de la variante `prueba` (`npm run build:prueba`). En la construcción normal `CON_CHAT` es
// falso, esta línea queda en `null` y el código de la pantalla NO entra en el paquete (decisión D2, opción B).
const Chat = CON_CHAT ? lazy(() => import('./pages/Chat').then((m) => ({ default: m.Chat }))) : null

/** En la app Android el acceso es nativo: el acceso web NUNCA se muestra ahí. */
export function PantallaSinSesion() {
  return esNativo() ? <SinDatosNativo alReintentar={() => window.location.reload()} /> : <Acceso />
}

/** `#/respaldo` donde la variante no lo ofrece: aviso con «Volver», sin llamar a ninguna ruta. */
function RespaldoNoDisponible() {
  const volver = useVolver()
  return <FuncionNoDisponible alVolver={volver} />
}

function Rutas() {
  const { iniciando, usuario } = useSesion()
  if (iniciando) return <Cargando texto="Iniciando…" />
  // Sin sesión solo existe la pantalla de acceso. Si la sesión expira a mitad de uso, `usuario` pasa a null y se llega aquí.
  if (!usuario) return <PantallaSinSesion />
  // El cuestionario de personalización solo existe donde el entorno declara la capacidad; en el resto la ruta lleva a Inicio.
  const conPersonalizacion = leerCapacidades().personalizacion
  return (
    <PrimerUso>
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Resumen />} />
        <Route path="movimientos" element={<Movimientos />} />
        <Route path="mas" element={<Mas />} />
        <Route path="mi-perfil" element={<MiPerfil />} />
        <Route path="personalizar" element={conPersonalizacion ? <Cuestionario /> : <Navigate to="/" replace />} />
        <Route path="funciones-desactivadas" element={conPersonalizacion ? <FuncionesDesactivadas /> : <Navigate to="/" replace />} />
        {/* Mi acceso: solo con la capacidad `derechos` (variante comercial); sin ella la ruta lleva a Inicio. */}
        <Route path="mi-acceso" element={tieneCapacidad('derechos') ? <MiAcceso /> : <Navigate to="/" replace />} />
        {/* Chat financiero: la ruta SOLO existe en la construcción de prueba (en la normal ni siquiera está) y, aun ahí, exige la capacidad `asistente`;
            sin ella lleva a Inicio. */}
        {CON_CHAT && (
          <Route
            path="chat"
            element={
              Chat !== null && chatDisponible() ? (
                <Suspense fallback={<Cargando texto="Cargando…" />}>
                  <Chat />
                </Suspense>
              ) : (
                <Navigate to="/" replace />
              )
            }
          />
        )}
        <Route path="analizar" element={<Analizar />} />
        <Route path="patrimonio" element={<Patrimonio />} />
        <Route path="periodos" element={<Periodos />} />
        <Route path="analisis" element={<AnalisisLista />} />
        <Route path="analisis/:id" element={<AnalisisDetalle />} />
        {/* Respaldo: solo existe en la app Android (no hay equivalente en el backend). */}
        <Route path="respaldo" element={!esNativo() ? <Navigate to="/" replace /> : respaldoDisponible() ? <Respaldo /> : <RespaldoNoDisponible />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
    </PrimerUso>
  )
}

// HashRouter: las rutas viven tras el "#", así no hace falta que el servidor devuelva index.html para cada ruta
// (supuesto de la versión inicial; ver docs/frontend.md).
export function App() {
  return (
    <ProveedorSesion>
      <HashRouter>
        <Rutas />
      </HashRouter>
    </ProveedorSesion>
  )
}
