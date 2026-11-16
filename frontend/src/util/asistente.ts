import type { Decimal, Posicion, RequisitosAnalisis, SaldosSolicitud } from '../api/tipos'
import { activosTotales, aCentavos, deCentavos, esCero, esMayor, esPositivo, otrosBienesDe, sonIguales } from './importes'
import { normalizarImporte } from './formato'

/**
 * Lógica pura del asistente «Analizar mes»: el borrador que se va llenando, sus validaciones y las diferencias con lo ya guardado.
 * No calcula nada financiero (eso lo hace el núcleo): solo arma lo que se enviará y comprueba lo que la persona escribió.
 */

/** Un monto que la persona debe declarar de forma explícita: lo escribe, o marca «No tengo» (declara cero a propósito). */
export interface CampoOpc {
  valor: string
  no: boolean
}

export interface ValoresSaldos {
  liquidos: Decimal
  reserva: Decimal
  inversiones: Decimal
  otros: Decimal
  deudas: Decimal
  pasivos: Decimal
  cuotas: Decimal
}

export type OrigenValores = 'ESCRITO' | 'GUARDADO' | 'HOY'

export interface Borrador {
  liquido: string
  reserva: CampoOpc
  inversiones: CampoOpc
  otros: CampoOpc
  deudas: CampoOpc
  pasivos: CampoOpc
  cuotas: CampoOpc
  /** Texto del gasto básico mensual habitual (solo se usa si el modelo necesita el estimado). */
  estimado: string
  /** La persona ya eligió o escribió una cifra de gastos básicos. */
  estimadoDecidido: boolean
  ceroConfirmado: boolean
  soloDeudaAceptado: boolean
  /** Ids de movimientos que la persona quitó de la sugerencia. Solo afecta a la sugerencia: no toca los movimientos. */
  excluidos: number[]
  origen: OrigenValores
  /** Valores contra los que se compara para saber si son los guardados o los que se ofrecieron (procedencia CONFIRMADO). */
  base: ValoresSaldos | null
  /** Fecha de HOY si los valores se cargaron de lo registrado actualmente. */
  fechaOfrecidos: string | null
}

export const ETIQUETAS: Record<keyof ValoresSaldos, string> = {
  liquidos: 'Dinero disponible',
  reserva: 'Reserva para emergencias',
  inversiones: 'Inversiones',
  otros: 'Otros bienes',
  deudas: 'Lo que debías',
  pasivos: 'Otras deudas',
  cuotas: 'Pago mensual de deudas',
}

const campo = (valor = ''): CampoOpc => ({ valor, no: false })

export function borradorVacio(): Borrador {
  return {
    liquido: '', reserva: campo(), inversiones: campo(), otros: campo(), deudas: campo(), pasivos: campo(), cuotas: campo(),
    estimado: '', estimadoDecidido: false, ceroConfirmado: false, soloDeudaAceptado: false, excluidos: [],
    origen: 'ESCRITO', base: null, fechaOfrecidos: null,
  }
}

export function valoresDePosicion(p: Posicion): ValoresSaldos | null {
  const otros = otrosBienesDe(p.activosTotales, p.activosLiquidos, p.inversiones)
  if (otros === null) return null
  return {
    liquidos: p.activosLiquidos, reserva: p.reservaEmergencia, inversiones: p.inversiones, otros,
    deudas: p.saldoDeudas, pasivos: p.pasivosRegistrados, cuotas: p.cuotasPrevistas,
  }
}

export function borradorDeValores(v: ValoresSaldos, origen: OrigenValores, fechaOfrecidos: string | null, estimado: string | null): Borrador {
  return {
    ...borradorVacio(),
    liquido: v.liquidos, reserva: campo(v.reserva), inversiones: campo(v.inversiones), otros: campo(v.otros),
    deudas: campo(v.deudas), pasivos: campo(v.pasivos), cuotas: campo(v.cuotas),
    estimado: estimado ?? '', estimadoDecidido: estimado !== null, origen, base: v, fechaOfrecidos,
  }
}

/** Borrador inicial: lo ya guardado para el mes (si existe) o uno vacío. Nunca toma datos de otro mes. */
export function borradorInicial(req: RequisitosAnalisis): Borrador {
  const v = req.saldos ? valoresDePosicion(req.saldos.posicion) : null
  return v ? borradorDeValores(v, 'GUARDADO', null, req.saldos?.gastoEsencialEstimado ?? null) : borradorVacio()
}

const importeOpc = (c: CampoOpc): Decimal | null => (c.no ? '0.00' : normalizarImporte(c.valor))

export function valoresDe(b: Borrador): { valores: ValoresSaldos | null; problemas: string[] } {
  const problemas: string[] = []
  const liquidos = normalizarImporte(b.liquido)
  if (liquidos === null) problemas.push('Escribe cuánto dinero tenías disponible (puede ser 0).')
  const pedido: Array<[keyof ValoresSaldos, CampoOpc]> = [
    ['reserva', b.reserva], ['inversiones', b.inversiones], ['otros', b.otros], ['deudas', b.deudas], ['pasivos', b.pasivos], ['cuotas', b.cuotas],
  ]
  const resto: Partial<ValoresSaldos> = {}
  for (const [k, c] of pedido) {
    const v = importeOpc(c)
    if (v === null) problemas.push(`${ETIQUETAS[k]}: escribe el monto o marca «No tengo».`)
    else resto[k] = v
  }
  if (liquidos !== null && resto.reserva !== undefined && esMayor(resto.reserva, liquidos)) {
    problemas.push('La reserva es una parte del dinero disponible: no puede ser mayor que él.')
  }
  if (problemas.length > 0 || liquidos === null) return { valores: null, problemas }
  return { valores: { liquidos, ...(resto as Omit<ValoresSaldos, 'liquidos'>) }, problemas }
}

/** Activos totales que se declararían: dinero + inversiones + otros bienes (la reserva ya está dentro del dinero). */
export function totalBienes(v: ValoresSaldos): Decimal | null {
  return activosTotales(v.liquidos, v.inversiones, v.otros)
}

export function estimadoValido(b: Borrador): Decimal | null {
  return normalizarImporte(b.estimado)
}

export interface EstadoEstimado {
  /** La cifra está completa y puede continuar. */
  puedeContinuar: boolean
  /** Qué falta para poder continuar (confirmaciones, cifra). */
  falta: string | null
  /** Avisos que no impiden guardar pero que la persona debe ver. */
  avisos: string[]
}

/**
 * Estado de la cifra de gastos básicos. Un cero es válido SOLO si la persona lo confirma; con cuotas positivas la referencia queda
 * formada solo por deuda y hay que aceptarlo; con cuotas en cero el modelo no podrá calcular la cobertura (se avisa, pero la
 * validación del análisis sigue siendo la que bloquea).
 */
export function estadoEstimado(b: Borrador, cuotas: Decimal | null): EstadoEstimado {
  const e = estimadoValido(b)
  if (!b.estimadoDecidido || e === null) {
    return { puedeContinuar: false, falta: 'Elige «Sí, usar esta cifra» o escribe cuánto necesitas al mes para lo básico.', avisos: [] }
  }
  if (!esCero(e)) return { puedeContinuar: true, falta: null, avisos: [] }
  if (!b.ceroConfirmado) {
    return { puedeContinuar: false, falta: 'Confirma que de verdad no tienes gastos básicos mensuales, o escribe otra cifra.', avisos: [] }
  }
  if (cuotas !== null && esPositivo(cuotas)) {
    return b.soloDeudaAceptado
      ? { puedeContinuar: true, falta: null, avisos: ['Tu referencia de gasto quedará formada solo por tus pagos mensuales de deuda.'] }
      : { puedeContinuar: false, falta: 'Acepta que tu referencia quedará formada solo por tus pagos mensuales de deuda, o escribe otra cifra.', avisos: [] }
  }
  return {
    puedeContinuar: true,
    falta: null,
    avisos: ['Con gastos básicos y pagos de deuda en cero, el modelo no puede calcular cuánto dura tu reserva: el análisis seguirá bloqueado.'],
  }
}

/** La fuente es el promedio de tres meses cerrados: el modelo ignora cualquier estimado, así que no se pide. */
export const usaPromedio = (req: RequisitosAnalisis) => req.referencia.fuente === 'PROMEDIO_TRES_MESES_CERRADOS'

/** Solicitud para guardar los datos al cierre del mes; `null` si el borrador está incompleto. */
export function solicitudDe(b: Borrador, req: RequisitosAnalisis): SaldosSolicitud | null {
  const { valores } = valoresDe(b)
  if (!valores) return null
  const totales = totalBienes(valores)
  if (totales === null) return null
  let estimado: Decimal | undefined
  if (usaPromedio(req)) {
    // El estimado no se pide ni se usa; si ya había uno guardado se conserva tal cual, sin borrarlo en silencio.
    estimado = req.saldos?.gastoEsencialEstimado ?? undefined
  } else {
    const e = estimadoValido(b)
    if (e === null || !b.estimadoDecidido) return null
    estimado = e
  }
  const confirmado = b.base !== null && (Object.keys(valores) as Array<keyof ValoresSaldos>).every((k) => sonIguales(valores[k], b.base![k]))
  const solicitud: SaldosSolicitud = {
    fechaSaldo: req.fechaSaldoEsperada,
    procedencia: confirmado ? 'CONFIRMADO_USUARIO' : 'DECLARADO_USUARIO',
    activosTotales: totales,
    activosLiquidos: valores.liquidos,
    inversiones: valores.inversiones,
    reservaEmergencia: valores.reserva,
    saldoDeudas: valores.deudas,
    pasivosRegistrados: valores.pasivos,
    cuotasPrevistas: valores.cuotas,
  }
  if (estimado !== undefined) solicitud.gastoEsencialEstimado = estimado
  return solicitud
}

export interface Cambio {
  campo: string
  antes: string | null
  despues: string
}

/** Diferencias con lo ya guardado (vacío si no hay saldos guardados o no cambió nada). Sirve para no sobrescribir en silencio. */
export function cambiosFrente(b: Borrador, req: RequisitosAnalisis): Cambio[] {
  if (!req.saldos) return []
  const guardados = valoresDePosicion(req.saldos.posicion)
  const { valores } = valoresDe(b)
  if (!guardados || !valores) return []
  const lista: Cambio[] = (Object.keys(valores) as Array<keyof ValoresSaldos>)
    .filter((k) => !sonIguales(valores[k], guardados[k]))
    .map((k) => ({ campo: ETIQUETAS[k], antes: guardados[k], despues: valores[k] }))
  if (!usaPromedio(req)) {
    const e = estimadoValido(b)
    const antes = req.saldos.gastoEsencialEstimado
    if (e !== null && (antes === null || !sonIguales(antes, e))) lista.push({ campo: 'Gasto básico mensual', antes, despues: e })
  }
  return lista
}

/** ¿Hay algo que guardar? Sí si el mes no tiene saldos, o si el borrador difiere de lo guardado. */
export function hayQueGuardar(b: Borrador, req: RequisitosAnalisis): boolean {
  if (!req.saldos) return true
  return cambiosFrente(b, req).length > 0
}

/** Suma de los movimientos NO excluidos (la sugerencia de gasto básico). Aritmética exacta; no modifica ningún movimiento. */
export function sugerenciaDeSeleccion(movimientos: Array<{ id: number; monto: Decimal }>, excluidos: number[]): Decimal {
  let total = 0n
  for (const m of movimientos) {
    if (excluidos.includes(m.id)) continue
    const c = aCentavos(m.monto)
    if (c !== null) total += c
  }
  return deCentavos(total)
}

/**
 * Aplica valores ofrecidos (lo registrado HOY) al borrador sin perder el resto de lo que la persona ya decidió
 * (gastos básicos, exclusiones). Se marca el origen para poder advertir que NO son los del cierre del mes.
 */
export function conValores(b: Borrador, v: ValoresSaldos, origen: OrigenValores, fechaOfrecidos: string | null): Borrador {
  return {
    ...b,
    liquido: v.liquidos, reserva: campo(v.reserva), inversiones: campo(v.inversiones), otros: campo(v.otros),
    deudas: campo(v.deudas), pasivos: campo(v.pasivos), cuotas: campo(v.cuotas),
    origen, base: v, fechaOfrecidos,
  }
}
