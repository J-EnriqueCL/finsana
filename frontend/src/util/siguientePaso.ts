import type { EstadoPeriodo, Periodo } from '../api/tipos'
import { mostrarMes } from './formato'

/**
 * «Siguiente paso» de Inicio: UNA sola sugerencia según el estado REAL del mes (movimientos, cierre, suficiencia para analizar y si ya hay un análisis
 * guardado). Solo presentación: no decide nada financiero ni inventa recomendaciones; únicamente señala el paso del flujo que ya existe en la app
 * (registrar, cerrar y declarar saldos, analizar, ver el análisis). Los textos son provisionales (aprobados en bloque).
 *
 * Reglas, en este orden:
 * 1. Sin movimientos, o sin saber todavía el estado del periodo: ningún paso (la pantalla vacía ya guía a registrar).
 * 2. Ya hay un análisis guardado del mes: verlo.
 * 3. Mes abierto: si es el mes en curso, seguir registrando; si es un mes pasado, cerrarlo (con la ayuda paso a paso si el análisis está disponible); si es futuro, nada.
 * 4. Mes cerrado: si falta algo para analizar, completarlo (con el mensaje que da la capa de datos); si no falta nada y el análisis está disponible, analizarlo.
 * Con el análisis no disponible (módulo apagado) nunca se sugiere analizar.
 */
export type IdDePaso = 'SEGUIR_REGISTRANDO' | 'CERRAR_MES' | 'COMPLETAR_DATOS' | 'ANALIZAR' | 'VER_ANALISIS'

export interface SiguientePaso {
  id: IdDePaso
  titulo: string
  texto: string
  /** `null`: el paso no lleva a otra pantalla (se hace con el botón de registrar). */
  accion: { texto: string; ruta: string } | null
}

export interface EntradaDelPaso {
  mes: string
  /** AAAA-MM-DD. */
  fechaNegocio: string
  movimientos: number
  estado: EstadoPeriodo
  /** `null` mientras no se sabe. */
  periodo: Pick<Periodo, 'suficiencia'> | null
  /** El último análisis guardado de ese mes, si lo hay. */
  analisisGuardadoId: number | null
  /** Con el módulo de análisis apagado en el perfil es `false`. */
  analisisDisponible: boolean
}

export function siguientePaso(e: EntradaDelPaso): SiguientePaso | null {
  if (e.movimientos <= 0 || e.periodo === null) return null
  const nombre = mostrarMes(e.mes)
  if (e.analisisGuardadoId !== null) {
    return {
      id: 'VER_ANALISIS',
      titulo: `Revisa tu análisis de ${nombre}`,
      texto: 'Ya lo calculaste. Ahí está lo que encontró y por qué, con sus recomendaciones.',
      accion: { texto: 'Ver análisis', ruta: `/analisis/${e.analisisGuardadoId}` },
    }
  }
  if (e.estado === 'ABIERTO') {
    const actual = e.fechaNegocio.slice(0, 7)
    if (e.mes > actual) return null
    if (e.mes === actual) {
      return {
        id: 'SEGUIR_REGISTRANDO',
        titulo: `Sigue registrando lo de ${nombre}`,
        texto: 'Cada ingreso, gasto y pago de deuda que anotes hace más fiel el resumen. Cuando termine el mes podrás cerrarlo y analizarlo.',
        accion: null,
      }
    }
    return {
      id: 'CERRAR_MES',
      titulo: `Cierra ${nombre} para poder analizarlo`,
      texto: 'Confirma que ya registraste todo y declara tus saldos al cierre del mes.',
      accion: e.analisisDisponible ? { texto: 'Hacerlo paso a paso', ruta: `/analizar?mes=${e.mes}` } : { texto: 'Cerrar mes y saldos', ruta: '/periodos' },
    }
  }
  const { suficiente, motivos } = e.periodo.suficiencia
  if (!suficiente) {
    return {
      id: 'COMPLETAR_DATOS',
      titulo: `Falta un dato para analizar ${nombre}`,
      texto: motivos[0]?.mensaje ?? 'Faltan datos del cierre del mes.',
      accion: { texto: 'Completar los datos', ruta: '/periodos' },
    }
  }
  if (!e.analisisDisponible) return null
  return {
    id: 'ANALIZAR',
    titulo: `Analiza ${nombre}`,
    texto: 'El mes está cerrado y tiene lo necesario. El análisis es educativo y no cambia tus datos.',
    accion: { texto: 'Analizar', ruta: `/analizar?mes=${e.mes}` },
  }
}
