import type { TipoMovimiento } from '../api/tipos'

/**
 * Alcance D, medición sin registrar uso (docs/propuesta-alcance-d.md, P3 opción B): conceptos FICTICIOS con la categoría que una persona elegiría.
 *
 * Límite declarado: los escribió quien escribió la lista de palabras, así que pueden favorecerla. No miden lo que aceptan las personas (eso lo hacen los
 * contadores del teléfono). Incluyen a propósito conceptos sin ninguna palabra de la lista y conceptos ambiguos.
 */
export interface Ejemplo {
  concepto: string
  tipo: Exclude<TipoMovimiento, 'PAGO_DEUDA'>
  categoria: string
}

const gasto = (categoria: string, ...conceptos: string[]): Ejemplo[] => conceptos.map((concepto) => ({ concepto, tipo: 'GASTO', categoria }))
const ingreso = (categoria: string, ...conceptos: string[]): Ejemplo[] => conceptos.map((concepto) => ({ concepto, tipo: 'INGRESO', categoria }))

export const EJEMPLOS: readonly Ejemplo[] = [
  ...gasto('VIVIENDA', 'Renta de diciembre', 'Pago del alquiler', 'Predial anual', 'Cuota de condominio', 'Mensualidad de la hipoteca', 'Plomero para el baño', 'Pintura de la sala'),
  ...gasto('ALIMENTACION', 'Súper de la semana', 'Despensa', 'Mercado del domingo', 'Tortillas', 'Comida con la familia', 'Café de la mañana', 'Restaurante italiano', 'Pan dulce', 'Fruta'),
  ...gasto('TRANSPORTE', 'Gasolina', 'Taxi al aeropuerto', 'Recarga del metro', 'Peaje de la autopista', 'Estacionamiento centro', 'Pasaje del camión', 'Cambio de llantas', 'Uber'),
  ...gasto('SERVICIOS', 'Recibo de luz', 'Pago del agua', 'Gas estacionario', 'Internet de casa', 'Recarga de celular', 'Plan de teléfono', 'Basura'),
  ...gasto('SALUD', 'Farmacia', 'Consulta con el doctor', 'Dentista', 'Medicina para la gripe', 'Seguro médico', 'Análisis de sangre', 'Lentes'),
  ...gasto('EDUCACION', 'Colegiatura', 'Inscripción al curso', 'Libros del semestre', 'Útiles escolares', 'Universidad', 'Clases de inglés', 'Uniforme'),
  ...gasto('ENTRETENIMIENTO', 'Cine', 'Boletos del concierto', 'Streaming mensual', 'Juego nuevo', 'Salida con amigos', 'Boliche', 'Café en el cine'),
  ...gasto('OTROS_GASTOS', 'Regalo de cumpleaños', 'Donativo', 'Corte de cabello'),
  ...ingreso('SALARIO', 'Nómina quincenal', 'Sueldo de noviembre', 'Quincena', 'Aguinaldo', 'Pago de la empresa'),
  ...ingreso('NEGOCIO', 'Venta de pasteles', 'Pago de un cliente', 'Factura 14', 'Honorarios', 'Comisión por referido', 'Anticipo de un pedido'),
  ...ingreso('OTROS_INGRESOS', 'Reembolso', 'Regalo de mi tía'),
]
