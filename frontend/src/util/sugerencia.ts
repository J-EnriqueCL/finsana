import type { TipoMovimiento } from '../api/tipos'

/**
 * Alcance D, línea base (docs/propuesta-alcance-d.md, P1 opción A): sugiere la categoría de un movimiento a partir de su concepto con una lista fija de palabras.
 * NO es una red neuronal ni reconoce patrones: solo compara palabras completas, sin mayúsculas ni acentos. No sale nada del teléfono.
 *
 * Reglas aprobadas: si coinciden dos categorías, no se sugiere nada; nunca «Otros gastos» ni «Otros ingresos»; nada en pagos de deuda; solo categorías del tipo
 * elegido.
 */
export const PALABRAS_POR_CATEGORIA: Readonly<Record<string, { tipo: TipoMovimiento; palabras: readonly string[] }>> = {
  VIVIENDA: { tipo: 'GASTO', palabras: ['renta', 'alquiler', 'hipoteca', 'predial', 'condominio'] },
  ALIMENTACION: { tipo: 'GASTO', palabras: ['super', 'supermercado', 'despensa', 'mercado', 'tortillas', 'comida', 'restaurante', 'café'] },
  TRANSPORTE: { tipo: 'GASTO', palabras: ['gasolina', 'camión', 'metro', 'taxi', 'estacionamiento', 'peaje', 'refacciones'] },
  SERVICIOS: { tipo: 'GASTO', palabras: ['luz', 'agua', 'gas', 'internet', 'teléfono', 'celular', 'recarga'] },
  SALUD: { tipo: 'GASTO', palabras: ['farmacia', 'medicina', 'doctor', 'dentista', 'consulta', 'hospital', 'seguro médico'] },
  EDUCACION: { tipo: 'GASTO', palabras: ['colegiatura', 'inscripción', 'curso', 'libros', 'útiles', 'universidad'] },
  ENTRETENIMIENTO: { tipo: 'GASTO', palabras: ['cine', 'concierto', 'streaming', 'juego', 'boletos', 'salida'] },
  SALARIO: { tipo: 'INGRESO', palabras: ['nómina', 'sueldo', 'quincena', 'aguinaldo'] },
  NEGOCIO: { tipo: 'INGRESO', palabras: ['venta', 'cliente', 'factura', 'honorarios', 'comisión'] },
}

/** Sin mayúsculas ni acentos, y solo letras y cifras separadas por un espacio, con espacio al principio y al final. */
export function normalizar(texto: string): string {
  const limpio = texto
    .normalize('NFD')
    .replace(/\p{M}+/gu, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim()
  return ` ${limpio} `
}

const COMPARABLES = Object.entries(PALABRAS_POR_CATEGORIA).map(([codigo, c]) => ({ codigo, tipo: c.tipo, palabras: c.palabras.map(normalizar) }))

/**
 * La categoría sugerida, o `null` si no hay ninguna clara. `disponibles` son los códigos que se pueden elegir en el formulario: nunca se sugiere otro.
 */
export function sugerirCategoria(concepto: string, tipo: TipoMovimiento, disponibles: readonly string[]): string | null {
  if (tipo === 'PAGO_DEUDA') return null
  const texto = normalizar(concepto)
  const halladas = COMPARABLES.filter((c) => c.tipo === tipo && c.palabras.some((p) => texto.includes(p)))
  if (halladas.length !== 1) return null
  return disponibles.includes(halladas[0].codigo) ? halladas[0].codigo : null
}
