/**
 * Aviso previo a restaurar un respaldo. Un respaldo de datos anteriores a la v4 no trae perfil: restaurarlo quita el perfil actual.
 * `perfilGuardado`: `null` mientras se consulta (no se muestra nada todavía).
 */
export function textoAvisoPerfil(esquema: number | undefined, perfilGuardado: boolean | null): string | null {
  if (typeof esquema === 'number' && esquema < 4) {
    if (perfilGuardado === null) return null
    return perfilGuardado
      ? 'Este respaldo no incluye tu perfil. Al restaurarlo, se quitará tu perfil actual.'
      : 'Este respaldo reemplazará tus datos actuales.'
  }
  return 'También se reemplazan tus preferencias (perfil).'
}
