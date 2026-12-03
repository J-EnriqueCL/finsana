package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones
import java.time.Clock
import java.time.Instant

/**
 * Perfil financiero de una persona. Sin anotaciones: el límite transaccional lo pone [Transacciones]. Toda operación lleva el
 * propietario, igual que el resto de los recursos; no existe una consulta por identificador a secas.
 */
class PerfilService(
    private val perfiles: PerfilRepositorio,
    private val reloj: Clock,
    private val transacciones: Transacciones,
) {

    /** `null` si no hay perfil: la app se comporta como hasta ahora. */
    fun obtener(usuarioId: Long): PerfilFinanciero? = transacciones.lectura("$OPERACION.obtener") { perfiles.buscar(usuarioId) }

    /** Reemplazo completo del perfil (las reglas de [DatosPerfil] ya se aplicaron al construir los datos). */
    fun reemplazar(usuarioId: Long, datos: DatosPerfil): PerfilFinanciero =
        transacciones.escritura("$OPERACION.reemplazar") { perfiles.guardar(usuarioId, datos, Instant.now(reloj)) }

    private companion object {
        val OPERACION: String = PerfilService::class.java.name
    }
}
