package com.finsana.shared.infrastructure

import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.net.InetAddress

/**
 * Guardia del perfil `dev`. Ese perfil desactiva el atributo `Secure` de las cookies (para probar por HTTP en local)
 * y abre el registro de usuarios, por lo que solo es aceptable si el servidor escucha en la interfaz local. Si
 * `server.address` falta o no es de loopback, la aplicación NO arranca. El perfil `dev` no concede ninguna identidad.
 */
@Component
@Profile("dev")
class DevProfileGuard(private val entorno: Environment) {

    private val log = LoggerFactory.getLogger(javaClass)

    @PostConstruct
    fun verificar() {
        verificarDireccion(entorno.getProperty("server.address"))
        log.warn(
            "PERFIL DEV ACTIVO: cookies sin el atributo Secure y registro de usuarios abierto. " +
                "Solo para uso local en 127.0.0.1; no usar desde el celular ni publicar.",
        )
    }

    companion object {
        /** @throws IllegalStateException si la dirección no es de loopback. */
        fun verificarDireccion(direccion: String?) {
            check(!direccion.isNullOrBlank() && esLoopback(direccion)) {
                "El perfil 'dev' exige server.address con una dirección local (127.0.0.1) pero es '$direccion'. " +
                    "Se aborta el arranque: con cookies sin Secure y registro abierto no debe exponerse en la red."
            }
        }

        private fun esLoopback(direccion: String): Boolean =
            runCatching { InetAddress.getByName(direccion).isLoopbackAddress }.getOrDefault(false)
    }
}
