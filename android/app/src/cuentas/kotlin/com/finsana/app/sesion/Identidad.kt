package com.finsana.app.sesion

import com.finsana.app.cuentas.CuentaId

/*
 * ETAPA 3: identidad verificada que decide qué base por UID se abre. El UID viene del `user.id` de la respuesta autenticada de Supabase y se
 * contrasta con el de `GET /auth/v1/user`. Nada de esto se guarda: vive en memoria mientras dure la sesión.
 */

enum class MotivoIdentidad {
    /** La respuesta de inicio de sesión no trajo un UID. */
    SIN_UID,

    /** El UID no es un UUID canónico en minúsculas. */
    UID_INVALIDO,

    /** `GET /auth/v1/user` respondió un UID distinto del del inicio de sesión. */
    UID_DISTINTO,
}

sealed interface ResultadoIdentidad {
    class Valida(val cuenta: CuentaId) : ResultadoIdentidad
    class Rechazada(val motivo: MotivoIdentidad) : ResultadoIdentidad
}

object ValidadorDeIdentidad {
    /**
     * @param uidDeLogin el UID de la respuesta del inicio de sesión.
     * @param uidConfirmado el UID que devolvió `GET /auth/v1/user`, o `null` si esa consulta falló (red, estado, cuerpo ilegible). Un fallo de red
     * NO bloquea: se continúa con el UID del inicio de sesión. Si la consulta respondió otro UID, se rechaza.
     */
    fun validar(uidDeLogin: String?, uidConfirmado: String?): ResultadoIdentidad {
        if (uidDeLogin.isNullOrEmpty()) return ResultadoIdentidad.Rechazada(MotivoIdentidad.SIN_UID)
        val cuenta = try {
            CuentaId.de(uidDeLogin)
        } catch (e: IllegalArgumentException) {
            return ResultadoIdentidad.Rechazada(MotivoIdentidad.UID_INVALIDO)
        }
        if (uidConfirmado != null && uidConfirmado != uidDeLogin) return ResultadoIdentidad.Rechazada(MotivoIdentidad.UID_DISTINTO)
        return ResultadoIdentidad.Valida(cuenta)
    }
}
