import type { MotivoRecordatorio } from '../api/exportacion'

export const MIN_CONTRASENA = 8
export const MAX_CONTRASENA = 128

/** Texto del recordatorio de exportar. Es un aviso: nunca bloquea nada. */
export function textoRecordatorio(motivo: MotivoRecordatorio, dias: number | null): string {
  if (motivo === 'PRIMER_ACCESO') {
    return 'Tus datos viven solo en este teléfono. Haz una copia ahora: si lo pierdes o desinstalas la app, no se pueden recuperar.'
  }
  return dias === null
    ? 'Llevas mucho tiempo sin exportar tus datos. Haz una copia: viven solo en este teléfono.'
    : `Hace ${dias} ${dias === 1 ? 'día' : 'días'} que no exportas tus datos. Haz una copia: viven solo en este teléfono.`
}

/** Línea de «Más» con la última exportación. */
export function textoUltimaExportacion(dias: number | null | undefined, cifrada: boolean | null | undefined): string {
  if (dias === null || dias === undefined) return 'Todavía no has exportado tus datos.'
  const cuando = dias === 0 ? 'hoy' : dias === 1 ? 'hace 1 día' : `hace ${dias} días`
  return `Última exportación: ${cuando}${cifrada ? ' (cifrada)' : ''}.`
}

/** Valida la contraseña de cifrado. Devuelve el mensaje de error, o `null` si es válida (vacía = sin cifrar). */
export function errorDeContrasena(contrasena: string, confirmacion: string): string | null {
  if (contrasena === '') return null
  if (contrasena.length < MIN_CONTRASENA) return `La contraseña debe tener al menos ${MIN_CONTRASENA} caracteres.`
  if (contrasena.length > MAX_CONTRASENA) return `La contraseña no puede pasar de ${MAX_CONTRASENA} caracteres.`
  if (contrasena !== confirmacion) return 'Las dos contraseñas no coinciden.'
  return null
}

export const AVISO_CONTRASENA =
  'La contraseña es solo tuya: la app no la guarda y no hay forma de recuperarla. Si la olvidas, no podrás abrir el archivo cifrado.'

/** Aviso explícito al restaurar un respaldo (puede venir de otra cuenta o de la app personal). */
export const AVISO_RESTAURAR_OTRA_CUENTA =
  'Este respaldo reemplazará TODOS los datos de esta cuenta, aunque venga de otra cuenta o de la app personal. Revisa en la tabla qué cambiaría antes de confirmar.'
