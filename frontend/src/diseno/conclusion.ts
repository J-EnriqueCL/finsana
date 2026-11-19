import type { NivelRiesgo, NivelSalud } from '../api/tipos'
import { etiqueta, mostrarMes } from '../util/formato'
import type { Tono } from './componentes'
import { tonoDeRiesgo, tonoDeSalud } from './presentacion'

/**
 * La conclusión del análisis en lenguaje llano. Es solo PRESENTACIÓN: traduce a una frase los dos niveles que ya decidió el motor y el indicador de alertas
 * que ya trae el análisis. No lee ni calcula ninguna cifra, no cambia ningún nivel y no agrega ningún consejo: las recomendaciones siguen siendo las del motor.
 */
export interface Conclusion {
  tono: Tono
  titulo: string
  texto: string
}

const SALUD: Record<NivelSalud, string> = {
  CRITICA: 'tu situación financiera está en un nivel crítico',
  BAJA: 'tu situación financiera está en un nivel bajo',
  MEDIA: 'tu situación financiera está en un nivel intermedio',
  BUENA: 'tu situación financiera está en un buen nivel',
  EXCELENTE: 'tu situación financiera está en un nivel excelente',
}

const RIESGO: Record<NivelRiesgo, string> = {
  BAJO: 'el riesgo es bajo',
  MEDIO: 'el riesgo es medio',
  ALTO: 'el riesgo es alto',
}

export function conclusionDelAnalisis(a: { resultado: { salud: { nivel: NivelSalud }; riesgo: { nivel: NivelRiesgo } }; hayAlertas: boolean }, mes: string): Conclusion {
  const { salud, riesgo } = a.resultado
  const tonoSalud = tonoDeSalud(salud.nivel)
  const tonoRiesgo = tonoDeRiesgo(riesgo.nivel)
  const tono: Tono = a.hayAlertas || tonoSalud === 'alerta' || tonoRiesgo === 'alerta' ? 'alerta' : tonoSalud === 'ok' && tonoRiesgo === 'ok' ? 'ok' : 'info'
  return {
    tono,
    titulo: `Salud ${etiqueta(salud.nivel).toLowerCase()} y riesgo ${etiqueta(riesgo.nivel).toLowerCase()}`,
    texto: `Según el modelo, en ${mostrarMes(mes)} ${SALUD[salud.nivel]} y ${RIESGO[riesgo.nivel]}.${a.hayAlertas ? ' Hay alertas que conviene revisar.' : ''}`,
  }
}
