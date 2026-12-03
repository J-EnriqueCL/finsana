import type { Decimal, Fecha, Mes } from '../api/tipos'

/**
 * Formatos SOLO PARA MOSTRAR. Los importes viajan como cadenas decimales y nunca se reenvían desde un number:
 * lo que se envía al backend es la cadena que escribió el usuario (normalizada con [normalizarImporte]).
 */

const formatoNumero = new Intl.NumberFormat('es-MX', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

export function mostrarImporte(valor: Decimal | null | undefined): string {
  if (valor === null || valor === undefined) return '—'
  const n = Number(valor)
  return Number.isFinite(n) ? formatoNumero.format(n) : valor
}

export function mostrarPorcentaje(valor: Decimal | null | undefined): string {
  return valor === null || valor === undefined ? '—' : `${mostrarImporte(valor)} %`
}

export function mostrarFecha(fecha: Fecha): string {
  const [a, m, d] = fecha.split('-')
  return `${d}/${m}/${a}`
}

export function mostrarInstante(instante: string): string {
  const d = new Date(instante)
  return Number.isNaN(d.getTime()) ? instante : d.toLocaleString('es-MX', { dateStyle: 'medium', timeStyle: 'short' })
}

/**
 * El texto con un punto final solo si todavía no lo tiene. La hora en español termina en «a.m.» o «p.m.»: poner otro punto detrás daba «a.m..».
 */
export function conPunto(texto: string): string {
  return texto.endsWith('.') ? texto : `${texto}.`
}

const NOMBRES_MES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre']

export function mostrarMes(mes: Mes): string {
  const [a, m] = mes.split('-')
  return `${NOMBRES_MES[Number(m) - 1] ?? m} de ${a}`
}

export function mesDe(fecha: Fecha): Mes {
  return fecha.slice(0, 7)
}

/** El mes anterior a [mes] (YYYY-MM). */
export function mesAnterior(mes: Mes): Mes {
  const [a, m] = mes.split('-').map(Number)
  return m === 1 ? `${a - 1}-12` : `${a}-${String(m - 1).padStart(2, '0')}`
}

/** Nombre del mes sin el año («julio»), para listas como «julio, agosto y septiembre». */
export function nombreDelMes(mes: Mes): string {
  return NOMBRES_MES[Number(mes.split('-')[1]) - 1] ?? mes
}

/** «julio, agosto y septiembre». */
export function listaDeMeses(meses: Mes[]): string {
  const n = meses.map(nombreDelMes)
  return n.length <= 1 ? n.join('') : `${n.slice(0, -1).join(', ')} y ${n[n.length - 1]}`
}

export function ultimoDiaDelMes(mes: Mes): Fecha {
  const [a, m] = mes.split('-').map(Number)
  const dia = new Date(Date.UTC(a, m, 0)).getUTCDate()
  return `${mes}-${String(dia).padStart(2, '0')}`
}

/** Importe escrito por el usuario → cadena aceptada por el backend (hasta 12 enteros y 2 decimales), o null si no es válido. */
export function normalizarImporte(texto: string): Decimal | null {
  const limpio = texto.trim().replace(',', '.')
  return /^\d{1,12}(\.\d{1,2})?$/.test(limpio) ? limpio : null
}

/** Tasa de interés anual: hasta 4 enteros y 2 decimales. */
export function normalizarTasa(texto: string): Decimal | null {
  const limpio = texto.trim().replace(',', '.')
  return /^\d{1,4}(\.\d{1,2})?$/.test(limpio) ? limpio : null
}

export function bytesUtf8(texto: string): number {
  return new TextEncoder().encode(texto).length
}

const ETIQUETAS: Record<string, string> = {
  INGRESO: 'Ingreso',
  GASTO: 'Gasto',
  PAGO_DEUDA: 'Pago de deuda',
  VIVIENDA: 'Vivienda',
  ALIMENTACION: 'Alimentación',
  TRANSPORTE: 'Transporte',
  SERVICIOS: 'Servicios',
  SALUD: 'Salud',
  EDUCACION: 'Educación',
  ENTRETENIMIENTO: 'Entretenimiento',
  OTROS_GASTOS: 'Otros gastos',
  SALARIO: 'Salario',
  NEGOCIO: 'Negocio',
  OTROS_INGRESOS: 'Otros ingresos',
  LIQUIDO: 'Líquido',
  INVERSION: 'Inversión',
  INMUEBLE: 'Inmueble',
  VEHICULO: 'Vehículo',
  OTRO: 'Otro',
  TARJETA_CREDITO: 'Tarjeta de crédito',
  PRESTAMO_PERSONAL: 'Préstamo personal',
  HIPOTECARIA: 'Hipotecaria',
  VEHICULAR: 'Vehicular',
  EDUCATIVA: 'Educativa',
  OTRA: 'Otra',
  ABIERTO: 'Abierto',
  CERRADO: 'Cerrado',
  DECLARADO_USUARIO: 'Declarado por ti',
  CONFIRMADO_USUARIO: 'Confirmado por ti',
  CRITICA: 'Crítica',
  BAJA: 'Baja',
  MEDIA: 'Media',
  BUENA: 'Buena',
  EXCELENTE: 'Excelente',
  BAJO: 'Bajo',
  MEDIO: 'Medio',
  ALTO: 'Alto',
  ALERTA: 'Alerta',
  ACCION: 'Acción sugerida',
  INFORMATIVA: 'Informativa',
  PROMEDIO_TRES_MESES_CERRADOS: 'Promedio de los 3 meses anteriores (cerrados)',
  ESTIMADO_USUARIO: 'Estimado por ti',
}

export function etiqueta(codigo: string | null | undefined): string {
  if (!codigo) return '—'
  return ETIQUETAS[codigo] ?? codigo.replace(/_/g, ' ').toLowerCase()
}
