import { del, get, patch, post, put } from './http'
import type {
  Activo,
  Analisis,
  Catalogo,
  Contexto,
  Deuda,
  DeudaEdicion,
  DeudaNueva,
  Mes,
  Movimiento,
  PerfilConsulta,
  MovimientoSolicitud,
  BorradorPerfil,
  PaginaAnalisis,
  PaginaMovimientos,
  Pasivo,
  Periodo,
  RequisitosAnalisis,
  ResumenPeriodo,
  SaldoPeriodo,
  SaldosSolicitud,
  SaldosSugeridos,
  TipoMovimiento,
  Usuario,
} from './tipos'
import type { ContadoresDeSugerencia, RegistroDeSugerencia } from '../util/usoDeSugerencia'

/** Una función por endpoint REAL del backend (docs/api.md). No hay ninguna otra ruta. */

export const contexto = () => get<Contexto>('/contexto')
export const catalogo = () => get<Catalogo>('/categorias')

// --- autenticación (el manejo del token CSRF y de la sesión está en auth/AuthContext)
export const yo = () => get<Usuario>('/auth/yo')
export const registrar = (email: string, password: string, nombre: string) =>
  post<Usuario>('/auth/registro', { email, password, nombre })
export const iniciarSesion = (email: string, password: string) => post<Usuario>('/auth/login', { email, password })
export const cerrarSesion = () => post('/auth/logout')

// --- movimientos
export interface FiltroMovimientos {
  mes?: Mes
  tipo?: TipoMovimiento | ''
  categoria?: string
  pagina?: number
  tamano?: number
}
export const movimientos = (f: FiltroMovimientos) =>
  get<PaginaMovimientos>('/movimientos', { mes: f.mes, tipo: f.tipo, categoria: f.categoria, pagina: f.pagina ?? 0, tamano: f.tamano ?? 20 })
export const crearMovimiento = (m: MovimientoSolicitud) => post<Movimiento>('/movimientos', m)
export const reemplazarMovimiento = (id: number, m: MovimientoSolicitud) => put<Movimiento>(`/movimientos/${id}`, m)
export const eliminarMovimiento = (id: number) => del(`/movimientos/${id}`)

// --- periodos
export const periodo = (mes: Mes) => get<Periodo>(`/periodos/${mes}`)
export const resumenPeriodo = (mes: Mes) => get<ResumenPeriodo>(`/periodos/${mes}/resumen`)
export const cerrarPeriodo = (mes: Mes) => post<Periodo>(`/periodos/${mes}/cerrar`)
export const reabrirPeriodo = (mes: Mes) => post<Periodo>(`/periodos/${mes}/reabrir`)
/** Qué falta para analizar un mes (solo lectura: no guarda, no cierra ni genera nada). */
export const requisitosAnalisis = (mes: Mes) => get<RequisitosAnalisis>(`/periodos/${mes}/requisitos-analisis`)
export const saldosSugeridos = (mes: Mes) => get<SaldosSugeridos>(`/periodos/${mes}/saldos/sugeridos`)
export const declararSaldos = (mes: Mes, s: SaldosSolicitud) => put<SaldoPeriodo>(`/periodos/${mes}/saldos`, s)

// --- deudas, activos y pasivos
export const deudas = (activa?: boolean) => get<Deuda[]>('/deudas', { activa })
export const crearDeuda = (d: DeudaNueva) => post<Deuda>('/deudas', d)
export const editarDeuda = (id: number, d: DeudaEdicion) => put<Deuda>(`/deudas/${id}`, d)
export const actualizarSaldoDeuda = (id: number, saldo: string) => patch<Deuda>(`/deudas/${id}/saldo`, { saldo })

export const activos = () => get<Activo[]>('/activos')
export const crearActivo = (a: { nombre: string; tipo: string; valor: string }) => post<Activo>('/activos', a)
export const editarActivo = (id: number, a: { nombre: string; valor: string }) => put<Activo>(`/activos/${id}`, a)
export const eliminarActivo = (id: number) => del(`/activos/${id}`)
export const marcarReserva = (id: number, esReserva: boolean) => put<Activo>(`/activos/${id}/reserva-emergencia`, { esReserva })

export const pasivos = () => get<Pasivo[]>('/pasivos')
export const crearPasivo = (p: { nombre: string; monto: string }) => post<Pasivo>('/pasivos', p)
export const editarPasivo = (id: number, p: { nombre: string; monto: string }) => put<Pasivo>(`/pasivos/${id}`, p)
export const eliminarPasivo = (id: number) => del(`/pasivos/${id}`)

// --- análisis
export const calcularAnalisis = (mes: Mes) => post<Analisis>(`/periodos/${mes}/analisis`)
export const analisisDelPeriodo = (mes: Mes, pagina = 0, tamano = 10) =>
  get<PaginaAnalisis>(`/periodos/${mes}/analisis`, { pagina, tamano })
export const analisis = (id: number) => get<Analisis>(`/analisis/${id}`)

// --- contadores de la sugerencia de categoría (alcance D; las rutas solo existen en la variante `prueba`, tras la capacidad `sugerencia`)
export const usoDeSugerencia = () => get<ContadoresDeSugerencia>('/sugerencias/uso')
export const registrarUsoDeSugerencia = (r: RegistroDeSugerencia) => post<void>('/sugerencias/uso', r)

// --- perfil financiero
export const perfil = () => get<PerfilConsulta>('/perfil')
export const guardarPerfil = (p: BorradorPerfil) => put<PerfilConsulta>('/perfil', p)
