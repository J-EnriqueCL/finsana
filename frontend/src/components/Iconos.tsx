import type { ReactNode } from 'react'

/** Iconos propios (SVG en línea, sin dependencias). Son decorativos: siempre van acompañados de texto. */
function Icono({ children }: { children: ReactNode }) {
  return (
    <svg className="icono" viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
      {children}
    </svg>
  )
}

export const IconoInicio = () => (
  <Icono>
    <path d="M3 11.5 12 4l9 7.5" />
    <path d="M5.5 10v9.5h13V10" />
  </Icono>
)

export const IconoMovimientos = () => (
  <Icono>
    <path d="M8 6h12M8 12h12M8 18h12" />
    <path d="M4 6h.01M4 12h.01M4 18h.01" />
  </Icono>
)

export const IconoCuentas = () => (
  <Icono>
    <rect x="3" y="6" width="18" height="13" rx="3" />
    <path d="M3 10h18" />
    <path d="M16 15h2" />
  </Icono>
)

export const IconoMas = () => (
  <Icono>
    <path d="M5 12h.01M12 12h.01M19 12h.01" strokeWidth="3" />
  </Icono>
)

export const IconoMasMovimiento = () => (
  <Icono>
    <path d="M12 5v14M5 12h14" />
  </Icono>
)

export const IconoIngreso = () => (
  <Icono>
    <path d="M12 19V5M6 11l6-6 6 6" />
  </Icono>
)

export const IconoSalida = () => (
  <Icono>
    <path d="M12 5v14M6 13l6 6 6-6" />
  </Icono>
)

export const IconoAviso = () => (
  <Icono>
    <path d="M12 3 2.5 20h19L12 3Z" />
    <path d="M12 10v4M12 17h.01" />
  </Icono>
)

export const IconoCierre = () => (
  <Icono>
    <rect x="5" y="11" width="14" height="9" rx="2" />
    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
  </Icono>
)

export const IconoAnalisis = () => (
  <Icono>
    <path d="M4 20V10M10 20V4M16 20v-7M22 20H2" />
  </Icono>
)

export const IconoRespaldo = () => (
  <Icono>
    <path d="M12 16V4M7 9l5-5 5 5" />
    <path d="M4 15v4h16v-4" />
  </Icono>
)

export const IconoAtras = () => (
  <Icono>
    <path d="m15 6-6 6 6 6" />
  </Icono>
)

export const IconoCerrar = () => (
  <Icono>
    <path d="M6 6l12 12M18 6 6 18" />
  </Icono>
)

export const IconoEditar = () => (
  <Icono>
    <path d="M4 20h4L19 9l-4-4L4 16v4Z" />
    <path d="m13.5 6.5 4 4" />
  </Icono>
)

export const IconoEnviar = () => (
  <Icono>
    <path d="M4 12 20 4l-5 16-3.5-6.5L4 12Z" />
  </Icono>
)

export const IconoSiguiente = () => (
  <Icono>
    <path d="m9 6 6 6-6 6" />
  </Icono>
)

export const IconoCheck = () => (
  <Icono>
    <path d="m5 12.5 4.5 4.5L19 7.5" />
  </Icono>
)

export const IconoPerfil = () => (
  <Icono>
    <circle cx="12" cy="8" r="4" />
    <path d="M4 20c1-4 4-6 8-6s7 2 8 6" />
  </Icono>
)

export const IconoAcceso = () => (
  <Icono>
    <rect x="5" y="11" width="14" height="9" rx="2" />
    <path d="M8 11V8a4 4 0 0 1 8 0v3" />
  </Icono>
)

export const IconoAsistente = () => (
  <Icono>
    <path d="M4 5h16v11H9l-5 4V5Z" />
    <path d="M8.5 10.5h.01M12 10.5h.01M15.5 10.5h.01" strokeWidth="3" />
  </Icono>
)
