package com.finsana.usuario.infrastructure

import com.finsana.usuario.domain.ParametrosLimite
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

/**
 * Configuración de seguridad (`finsana.seguridad.*`). Los atributos de la cookie de sesión y su inactividad se
 * configuran con las propiedades estándar de Boot `server.servlet.session.*`; ver docs/seguridad.md.
 *
 * - [registroHabilitado]: `false` por defecto; solo el perfil `dev` lo activa. Ver docs/seguridad.md para cerrarlo.
 * - [intentos]: parámetros del MVP, no validados contra ataques reales.
 */
@ConfigurationProperties(prefix = "finsana.seguridad")
data class SeguridadProperties(
    val registroHabilitado: Boolean = false,
    val intentos: Intentos = Intentos(),
) {
    data class Intentos(
        val fallosPorCuenta: Int = 5,
        val fallosPorIp: Int = 30,
        val ventana: Duration = Duration.ofMinutes(15),
        val registrosPorIp: Int = 10,
        val ventanaRegistro: Duration = Duration.ofHours(1),
        val capacidad: Int = 10_000,
    ) {
        fun aParametros() = ParametrosLimite(fallosPorCuenta, fallosPorIp, ventana, registrosPorIp, ventanaRegistro, capacidad)
    }
}
