/** Cálculo de meses `AAAA-MM` para el selector propio. Solo presentación. */
const aNumero = (mes: string) => {
  const [a, m] = mes.split('-').map(Number)
  return a * 12 + m - 1
}
const aMes = (n: number) => `${Math.floor(n / 12)}-${String((n % 12) + 1).padStart(2, '0')}`

export const mesSiguiente = (mes: string) => aMes(aNumero(mes) + 1)

export function mesDeHoy(ahora: Date = new Date()): string {
  return `${ahora.getFullYear()}-${String(ahora.getMonth() + 1).padStart(2, '0')}`
}

/** Los meses que se ofrecen, del más reciente al más antiguo: tres años hasta hoy, ampliados si el elegido queda fuera. */
export function mesesElegibles(valor: string, hoy: string, atras = 36): string[] {
  const desde = Math.min(aNumero(hoy) - atras, aNumero(valor))
  const hasta = Math.max(aNumero(hoy), aNumero(valor))
  return Array.from({ length: hasta - desde + 1 }, (_, i) => aMes(hasta - i))
}
