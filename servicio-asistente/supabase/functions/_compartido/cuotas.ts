// Cuotas diarias (decision del usuario, docs/asistente-chat.md §5): 20 consultas al dia, y una cuota APARTE de 5 fallos al dia. Una llamada fallida
// (error del proveedor, tiempo agotado o respuesta invalida) NO gasta la cuota de 20: devuelve su consulta y suma un fallo. Los contadores se guardan
// sin contenido: solo identificador ofuscado, dia y numero.
//
// Estos numeros deben coincidir con CuotasDelAsistente del nucleo (Kotlin) y con los CHECK de la migracion; una prueba de contrato los compara.

export const CONSULTAS_POR_DIA = 20
export const FALLOS_POR_DIA = 5

export type Reserva =
  | { estado: 'RESERVADA'; consultas: number; fallos: number }
  | { estado: 'CONSULTAS_AGOTADAS' }
  | { estado: 'FALLOS_AGOTADOS' }

export interface Cuotas {
  /** Reserva UNA consulta del dia de forma atomica, o dice cual cuota esta agotada (los fallos se miran primero). */
  reservar(idOfuscado: string, dia: string): Promise<Reserva>
  /** Una consulta reservada fallo: se devuelve a la cuota de 20 y se suma un fallo (tope 5). */
  registrarFallo(idOfuscado: string, dia: string): Promise<void>
  /** Una consulta reservada NO se pudo atender por el LIMITE DEL PROVEEDOR (no por culpa de la persona): se devuelve a la cuota de 20 y NO se suma ningun fallo. */
  devolverConsulta(idOfuscado: string, dia: string): Promise<void>
}
