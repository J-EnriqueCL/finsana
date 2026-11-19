import type { NivelRiesgo, NivelSalud, ResumenPeriodo } from '../api/tipos'
import { mesAnterior } from '../util/formato'
import type { Tono } from './componentes'

/**
 * Ayudas de PRESENTACIÓN del rediseño. No calculan nada financiero: eligen un tono visual para un nivel que ya decidió el motor y ordenan
 * cifras que ya entregó la capa de datos. Convertir una cadena decimal a número es solo para dibujar; ese número nunca se muestra.
 */

export function tonoDeSalud(nivel: NivelSalud): Tono {
  return nivel === 'BUENA' || nivel === 'EXCELENTE' ? 'ok' : nivel === 'MEDIA' ? 'info' : 'alerta'
}

export function tonoDeRiesgo(nivel: NivelRiesgo): Tono {
  return nivel === 'BAJO' ? 'ok' : nivel === 'MEDIO' ? 'info' : 'alerta'
}

/** Los `cuantos` meses que terminan en `mes`, del más antiguo al más reciente. */
export function mesesDeLaTendencia(mes: string, cuantos = 6): string[] {
  const meses = [mes]
  while (meses.length < cuantos) meses.unshift(mesAnterior(meses[0]))
  return meses
}

export interface PuntoDeTendencia {
  mes: string
  /** Las cifras tal como las entregó la capa de datos (para la tabla de texto). */
  ingresos: string
  salidas: string
  resultado: string
  /** Solo para dibujar. */
  graficoIngresos: number
  graficoSalidas: number
  graficoResultado: number
  hayDatos: boolean
}

export function puntosDeTendencia(meses: string[], resumenes: Array<ResumenPeriodo | null>): PuntoDeTendencia[] {
  return meses.map((mes, i) => {
    const r = resumenes[i]
    return {
      mes,
      ingresos: r?.ingresosNetos ?? '0.00',
      salidas: r?.egresosTotales ?? '0.00',
      resultado: r?.excedente ?? '0.00',
      graficoIngresos: Number(r?.ingresosNetos ?? 0),
      graficoSalidas: Number(r?.egresosTotales ?? 0),
      graficoResultado: Number(r?.excedente ?? 0),
      hayDatos: !!r && r.cantidadMovimientos > 0,
    }
  })
}

/** La tendencia solo se dibuja si al menos DOS meses tienen movimientos: con uno solo no hay nada que comparar. */
export function hayTendencia(puntos: PuntoDeTendencia[]): boolean {
  return puntos.filter((p) => p.hayDatos).length >= 2
}

/** La fecha anterior a [fecha] (AAAA-MM-DD), para el atajo «Ayer» del registro. Es calendario, no dinero. */
export function fechaDeAyer(fecha: string): string {
  const [a, m, d] = fecha.split('-').map(Number)
  return new Date(Date.UTC(a, m - 1, d - 1)).toISOString().slice(0, 10)
}

/** Las etapas del cuestionario: agrupan sus seis preguntas para que no se sienta como una lista larga. Solo presentación. */
export const ETAPAS_DEL_CUESTIONARIO: ReadonlyArray<{ nombre: string; pasos: readonly string[] }> = [
  { nombre: 'Sobre ti', pasos: ['P1', 'P2', 'P3'] },
  { nombre: 'Qué quieres ver', pasos: ['P4'] },
  { nombre: 'Cómo quieres verlo', pasos: ['P5', 'P6'] },
]

/** El índice (desde 0) de la etapa a la que pertenece una pregunta, o -1 si no es una pregunta. */
export function etapaDe(paso: string): number {
  return ETAPAS_DEL_CUESTIONARIO.findIndex((e) => e.pasos.includes(paso))
}

/** Ancho (0 a 100) de una barra respecto al valor más grande del grupo. Solo para dibujar: el importe que se muestra es la cadena original. */
export function anchoRelativo(valor: string, maximo: number): number {
  const n = Number(valor)
  if (!Number.isFinite(n) || !Number.isFinite(maximo) || maximo <= 0 || n <= 0) return 0
  return Math.min(100, Math.round((n / maximo) * 100))
}

export interface FilaDelPanorama {
  clave: string
  rotulo: string
  /** La cifra tal como la entrega la capa de datos. */
  valor: string
  ancho: number
  tipo: 'activo' | 'pasivo'
  nota?: string
}

export interface Panorama {
  vacio: boolean
  patrimonio: string
  activos: FilaDelPanorama[]
  pasivos: FilaDelPanorama[]
  reservaDentroDelDinero: string | null
}

interface PosicionMinima {
  activosTotales: string
  activosLiquidos: string
  inversiones: string
  reservaEmergencia: string
  saldoDeudas: string
  pasivosRegistrados: string
  pasivosTotales: string
  patrimonio: string
}

const esCero = (v: string) => !/[1-9]/.test(v)

/**
 * El panorama de «Mis cuentas» con la posición que ya entrega la capa de datos: no suma, no resta ni deriva ninguna cifra (por eso no hay una fila de
 * «otros bienes»: no es un dato de la posición). Con un módulo apagado en el perfil, su fila solo se muestra si tiene saldo.
 */
export function panoramaDe(p: PosicionMinima, modulos: { inversiones: boolean; deudas: boolean } = { inversiones: true, deudas: true }): Panorama {
  const numeros = [p.activosTotales, p.pasivosTotales, p.activosLiquidos, p.inversiones, p.saldoDeudas, p.pasivosRegistrados].map(Number).filter((n) => Number.isFinite(n))
  const maximo = Math.max(0, ...numeros)
  const fila = (clave: string, rotulo: string, valor: string, tipo: 'activo' | 'pasivo', nota?: string): FilaDelPanorama => ({ clave, rotulo, valor, ancho: anchoRelativo(valor, maximo), tipo, nota })
  const activos = [fila('activosTotales', 'Todo lo que tienes', p.activosTotales, 'activo'), fila('activosLiquidos', 'Dinero', p.activosLiquidos, 'activo')]
  if (modulos.inversiones || !esCero(p.inversiones)) activos.push(fila('inversiones', 'Inversiones', p.inversiones, 'activo'))
  const pasivos = [fila('pasivosTotales', 'Todo lo que debes', p.pasivosTotales, 'pasivo')]
  if (modulos.deudas || !esCero(p.saldoDeudas)) pasivos.push(fila('saldoDeudas', 'Deudas', p.saldoDeudas, 'pasivo'))
  pasivos.push(fila('pasivosRegistrados', 'Otros pasivos', p.pasivosRegistrados, 'pasivo'))
  return {
    vacio: esCero(p.activosTotales) && esCero(p.pasivosTotales),
    patrimonio: p.patrimonio,
    activos,
    pasivos,
    reservaDentroDelDinero: esCero(p.reservaEmergencia) ? null : p.reservaEmergencia,
  }
}
