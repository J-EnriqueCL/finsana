import { useState, type FormEvent } from 'react'
import { useSesion } from '../auth/AuthContext'
import { CajaError, Campo, aApiError } from '../components/ui'
import { ApiError } from '../api/http'
import { bytesUtf8 } from '../util/formato'

/** Pantalla de acceso: iniciar sesión o crear cuenta. El registro no inicia sesión por sí solo: aquí se encadena con `login`. */
export function Acceso() {
  const { iniciarSesion, registrarEIniciar } = useSesion()
  const [modo, setModo] = useState<'entrar' | 'registrar'>('entrar')
  const [email, setEmail] = useState('')
  const [nombre, setNombre] = useState('')
  const [password, setPassword] = useState('')
  const [enviando, setEnviando] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)
  const [aviso, setAviso] = useState<string | null>(null)

  const registrando = modo === 'registrar'
  const bytes = bytesUtf8(password)

  async function enviar(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setAviso(null)
    if (registrando) {
      // Validación previa solo de comodidad; la política real la aplica el servidor (422 CONTRASENA_NO_VALIDA).
      if ([...password].length < 10) return setAviso('La contraseña debe tener al menos 10 caracteres.')
      if (bytes > 72) return setAviso('La contraseña no puede exceder 72 bytes en UTF-8 (los acentos y emojis ocupan más de un byte).')
    }
    setEnviando(true)
    try {
      if (registrando) await registrarEIniciar(email, password, nombre)
      else await iniciarSesion(email, password)
    } catch (err) {
      setError(aApiError(err))
    } finally {
      setEnviando(false)
    }
  }

  return (
    <main className="acceso">
      <h1>FinSana</h1>
      <p className="subtitulo">Análisis financiero personal con lógica difusa. Educativo: no es asesoría financiera.</p>

      <form className="tarjeta" onSubmit={enviar}>
        <h2>{registrando ? 'Crear cuenta' : 'Iniciar sesión'}</h2>
        {registrando && (
          <Campo etiqueta="Nombre">
            <input value={nombre} onChange={(e) => setNombre(e.target.value)} required maxLength={120} autoComplete="name" />
          </Campo>
        )}
        <Campo etiqueta="Correo">
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required maxLength={254} autoComplete="email" />
        </Campo>
        <Campo
          etiqueta="Contraseña"
          ayuda={registrando ? `Entre 10 caracteres y 72 bytes (llevas ${bytes}). No se recorta ni se normaliza.` : undefined}
        >
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            maxLength={256}
            autoComplete={registrando ? 'new-password' : 'current-password'}
          />
        </Campo>
        {aviso && <p className="caja alerta">{aviso}</p>}
        <CajaError error={error} />
        {error?.codigo === 'REGISTRO_DESHABILITADO' && (
          <p className="caja info">El registro está cerrado en este servidor. Pide que lo abran temporalmente o usa una cuenta existente.</p>
        )}
        {error?.codigo === 'CORREO_YA_REGISTRADO' && (
          <p className="caja info">Ese correo ya tiene cuenta. Si acabas de crearla y falló el inicio de sesión, usa «Ya tengo cuenta».</p>
        )}
        {error?.codigo === 'DEMASIADOS_INTENTOS' && <p className="caja info">Espera unos minutos antes de volver a intentar.</p>}
        <button type="submit" disabled={enviando}>
          {enviando ? 'Enviando…' : registrando ? 'Crear cuenta y entrar' : 'Entrar'}
        </button>
        <button
          type="button"
          className="enlace"
          onClick={() => {
            setModo(registrando ? 'entrar' : 'registrar')
            setError(null)
            setAviso(null)
          }}
        >
          {registrando ? 'Ya tengo cuenta' : 'Crear una cuenta'}
        </button>
      </form>
    </main>
  )
}
