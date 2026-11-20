/**
 * Explicaciones en lenguaje sencillo de lo que la app muestra. Son DEFINICIONES de lo que mide cada cosa, tomadas de cómo la calcula el núcleo (por ejemplo, la
 * tasa de excedente es excedente ÷ ingresos netos × 100); no son consejos ni recomendaciones nuevas, y no cambian ningún resultado. Textos provisionales.
 */

export interface Definicion {
  titulo: string
  /** Qué mide, en una o dos frases. */
  quees: string
  /** Cómo leerlo, sin decir qué hacer. */
  comoLeerlo: string
}

export const INDICADORES: Record<string, Definicion> = {
  tasaExcedente: {
    titulo: 'Tasa de excedente',
    quees: 'Es el porcentaje de tus ingresos registrados que queda después de las salidas del mes (gastos y pagos de deuda).',
    comoLeerlo: 'Más alto significa que te queda una parte mayor de lo que ganaste. Si es negativo, tus salidas superaron tus ingresos registrados.',
  },
  cargaDeuda: {
    titulo: 'Carga de deuda',
    quees: 'Es el porcentaje de tus ingresos que se compromete cada mes en las cuotas de tus deudas.',
    comoLeerlo: 'Más bajo significa que las deudas pesan menos sobre tus ingresos.',
  },
  coberturaEmergencia: {
    titulo: 'Cobertura de emergencia',
    quees: 'Son los meses de tus gastos de referencia que cubre el dinero que apartaste como reserva de emergencia.',
    comoLeerlo: 'Más meses significa que tu reserva alcanzaría para más tiempo.',
  },
  deudaActivos: {
    titulo: 'Deuda sobre activos',
    quees: 'Es el porcentaje que representan tus deudas frente a todo lo que tienes. Es un dato complementario: no entra al motor.',
    comoLeerlo: 'Más bajo significa que lo que debes es una parte menor de lo que tienes.',
  },
  salud: {
    titulo: 'Salud financiera',
    quees: 'Es un puntaje de 0 a 100 que resume qué tan sólida se ve tu situación con lo que registraste.',
    comoLeerlo: 'Más alto es mejor. El nivel (por ejemplo, «Media») sale del puntaje con cortes fijos del proyecto, no de una escala validada.',
  },
  riesgo: {
    titulo: 'Riesgo financiero',
    quees: 'Es un puntaje de 0 a 100 que resume qué tan expuesta se ve tu situación con lo que registraste.',
    comoLeerlo: 'Más bajo es mejor. No es una probabilidad de impago ni una calificación crediticia.',
  },
}

/** Nombres sencillos de los datos que aparecen como «evidencia» de una recomendación. Si no se conoce la clave se muestra tal cual. */
const DATOS: Record<string, string> = {
  ingresosNetos: 'Ingresos netos del mes',
  egresosTotales: 'Salidas totales del mes',
  excedente: 'Lo que quedó del mes',
  tasaExcedente: 'Tasa de excedente (%)',
  cargaDeuda: 'Carga de deuda (%)',
  coberturaEmergencia: 'Cobertura de emergencia (meses)',
  reservaEmergencia: 'Reserva de emergencia',
  cuotasPrevistas: 'Cuotas de deuda previstas',
  activosTotales: 'Todo lo que tienes',
  activosLiquidos: 'Dinero disponible',
  inversiones: 'Inversiones',
  saldoDeudas: 'Saldo de tus deudas',
  pasivosRegistrados: 'Otros pasivos',
  pasivosTotales: 'Todo lo que debes',
  patrimonio: 'Patrimonio',
  gastoEsencialMensual: 'Gasto esencial mensual',
  gastoReferenciaMensual: 'Gasto de referencia mensual',
  metodo: 'Cómo se obtuvo el gasto de referencia',
  nivelSalud: 'Nivel de salud',
  nivelRiesgo: 'Nivel de riesgo',
  condicion: 'Condición que se cumplió',
}

export function nombreDelDato(clave: string): string {
  return DATOS[clave] ?? clave
}

/** El FCL conserva los nombres originales de sus variables; esta es la definición que le toca a cada una (ver `RangosDifusos` del núcleo). */
export const CLAVE_POR_VARIABLE_FCL: Record<string, string> = {
  tasa_ahorro: 'tasaExcedente',
  deuda_ingreso: 'cargaDeuda',
  meses_emergencia: 'coberturaEmergencia',
}
