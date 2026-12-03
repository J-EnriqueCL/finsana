import { leerCapacidades, tieneCapacidad } from '../api/capacidades'
import { esNativo } from '../api/transporte'

/**
 * Dónde se ofrece «Respaldo» (docs/plan-rediseño-visual.md §4.2): solo en la app Android, y solo donde sus rutas están permitidas. La app personal no
 * declara capacidades; la comercial declara `exportacion`; `prueba` declara personalización sin `exportacion` y tiene esas rutas denegadas a propósito.
 * Es comodidad de la interfaz: quien autoriza las rutas sigue siendo el control nativo.
 */
export function respaldoDisponible(): boolean {
  return esNativo() && (!leerCapacidades().personalizacion || tieneCapacidad('exportacion'))
}
