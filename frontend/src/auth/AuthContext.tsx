import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { obtenerCsrf, olvidarCsrf, registrarAlPerderSesion } from '../api/http'
import * as svc from '../api/servicios'
import type { Usuario } from '../api/tipos'

/**
 * Sesión del usuario. La identidad vive en la cookie HttpOnly del servidor; aquí solo se guarda en MEMORIA quién es
 * (id, correo, nombre) para pintar la interfaz. Nada se escribe en localStorage/sessionStorage/IndexedDB.
 *
 * Ciclo del token CSRF (docs/seguridad.md §5): se pide al iniciar, y de nuevo después de un login y de un logout correctos,
 * porque ambos lo cambian.
 */
interface Sesion {
  /** `true` mientras se comprueba si ya hay una sesión (al abrir la aplicación). */
  iniciando: boolean
  usuario: Usuario | null
  /** Registra la cuenta e inicia sesión con ella (el registro por sí solo no inicia sesión). */
  registrarEIniciar: (email: string, password: string, nombre: string) => Promise<void>
  iniciarSesion: (email: string, password: string) => Promise<void>
  cerrarSesion: () => Promise<void>
}

const Contexto = createContext<Sesion | null>(null)

export function ProveedorSesion({ children }: { children: ReactNode }) {
  const [iniciando, setIniciando] = useState(true)
  const [usuario, setUsuario] = useState<Usuario | null>(null)

  useEffect(() => {
    registrarAlPerderSesion(() => setUsuario(null))
    let vigente = true
    ;(async () => {
      try {
        await obtenerCsrf()
        const u = await svc.yo()
        if (vigente) setUsuario(u)
      } catch {
        // 401 = sin sesión (caso normal). Un fallo de red también deja al usuario en la pantalla de acceso.
        if (vigente) setUsuario(null)
      } finally {
        if (vigente) setIniciando(false)
      }
    })()
    return () => {
      vigente = false
      registrarAlPerderSesion(null)
    }
  }, [])

  const iniciarSesion = useCallback(async (email: string, password: string) => {
    const u = await svc.iniciarSesion(email, password)
    await obtenerCsrf() // el login renovó el token: el que había en memoria ya no sirve
    setUsuario(u)
  }, [])

  const registrarEIniciar = useCallback(
    async (email: string, password: string, nombre: string) => {
      await svc.registrar(email, password, nombre)
      await iniciarSesion(email, password)
    },
    [iniciarSesion],
  )

  const cerrarSesion = useCallback(async () => {
    try {
      await svc.cerrarSesion()
    } finally {
      // Se descarta el estado en memoria aunque falle la red; si el servidor aún tiene la sesión, la pantalla de acceso lo mostrará.
      setUsuario(null)
      olvidarCsrf()
    }
    await obtenerCsrf() // el logout expiró la cookie CSRF: hay que pedir un token nuevo
  }, [])

  const valor = useMemo(
    () => ({ iniciando, usuario, registrarEIniciar, iniciarSesion, cerrarSesion }),
    [iniciando, usuario, registrarEIniciar, iniciarSesion, cerrarSesion],
  )
  return <Contexto.Provider value={valor}>{children}</Contexto.Provider>
}

export function useSesion(): Sesion {
  const s = useContext(Contexto)
  if (!s) throw new Error('useSesion debe usarse dentro de ProveedorSesion')
  return s
}
