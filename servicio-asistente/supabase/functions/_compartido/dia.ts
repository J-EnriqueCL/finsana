// El dia de las cuotas es el dia calendario de la zona de negocio (America/Mazatlan), de 00:00 a 24:00 de esa zona; no el dia UTC.

export const ZONA_DE_NEGOCIO = 'America/Mazatlan'

/** `AAAA-MM-DD` del instante `ahora` en la zona de negocio. */
export function diaDeNegocio(ahora: Date, zona: string = ZONA_DE_NEGOCIO): string {
  if (!(ahora instanceof Date) || Number.isNaN(ahora.getTime())) throw new Error('fecha no valida')
  const partes = new Intl.DateTimeFormat('en-CA', { timeZone: zona, year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(ahora)
  const valor = (tipo: string) => partes.find((p) => p.type === tipo)!.value
  return `${valor('year')}-${valor('month')}-${valor('day')}`
}
