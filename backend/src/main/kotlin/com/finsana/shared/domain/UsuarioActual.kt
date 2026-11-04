package com.finsana.shared.domain

/**
 * Usuario que realiza la petición actual. El propietario de todo recurso se obtiene SIEMPRE de aquí y nunca
 * del cuerpo, de los parámetros ni de cabeceras de la petición.
 *
 * La implementación (`UsuarioActualSpring`) lee la identidad de la sesión autenticada por Spring Security.
 */
interface UsuarioActual {
    /** Identificador del usuario autenticado. @throws AutenticacionRequeridaException si no hay identidad válida. */
    fun id(): Long
}
