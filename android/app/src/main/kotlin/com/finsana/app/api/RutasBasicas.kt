package com.finsana.app.api

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.finanzas.domain.TipoMovimiento
import java.time.Clock
import java.time.LocalDate

/**
 * Identidad local de la app: un único usuario, sin contraseña ni sesión. La protección de acceso es el bloqueo del teléfono.
 * Los servicios del núcleo siguen recibiendo un `usuarioId` (aislamiento por propietario intacto); aquí siempre es [ID].
 * Esta identidad solo existe dentro de la app Android: no cambia la autenticación del backend ni de la versión web.
 */
object UsuarioLocal {
    const val ID = 1L
    const val CORREO = "yo@este-telefono.local"
    const val NOMBRE = "Yo"
}

/**
 * Rutas que no tocan datos: contexto, catálogos y la identidad local. `GET /auth/csrf` y `POST /auth/logout` existen solo para
 * que el cliente web se comporte igual; en la app el token no protege nada (no hay navegador de terceros ni cookies).
 * El registro y el inicio de sesión NO existen aquí: devuelven 404 `RUTA_NO_ENCONTRADA`.
 */
fun rutasBasicas(reloj: Clock, tokenCsrf: String): List<Ruta> = listOf(
    Ruta("GET", "/contexto") {
        Respuesta.ok(mapOf("fechaNegocio" to LocalDate.now(reloj).toString(), "zonaHoraria" to reloj.zone.id))
    },
    Ruta("GET", "/categorias") {
        Respuesta.ok(
            mapOf(
                "tiposMovimiento" to TipoMovimiento.entries,
                "categorias" to CategoriaMovimiento.entries.map { mapOf("codigo" to it, "tipo" to it.tipo, "esencial" to it.esencial) },
                "tiposActivo" to TipoActivo.entries,
                "tiposDeuda" to TipoDeuda.entries,
            ),
        )
    },
    Ruta("GET", "/auth/csrf") { Respuesta.ok(mapOf("headerName" to "X-XSRF-TOKEN", "token" to tokenCsrf)) },
    Ruta("GET", "/auth/yo") {
        Respuesta.ok(mapOf("id" to UsuarioLocal.ID, "email" to UsuarioLocal.CORREO, "nombre" to UsuarioLocal.NOMBRE))
    },
    Ruta("POST", "/auth/logout") { Respuesta.sinContenido() },
)
