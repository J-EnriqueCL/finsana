package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.Solicitud

/*
 * ETAPA 3: controles de acceso RESTRICTIVOS de la variante `prueba`. Sustituyen al control transitorio permisivo de la etapa 1.
 * Son la única autoridad nativa sobre las rutas; lo que la interfaz muestre u oculte es comodidad, no autorización.
 */

/** Deniega TODO. Es el control del singleton `Composicion.servicios` (el de `finsana.db`) en esta variante: esa base no se sirve nunca. */
object ControlDenegarTodo : ControlAcceso {
    override fun permite(solicitud: Solicitud): Boolean = false
}

/**
 * Permite una solicitud solo si su método y su ruta coinciden EXACTAMENTE con una plantilla de la lista (los segmentos `{nombre}` admiten
 * cualquier texto sin `/`, igual que el router). Sin prefijos ni comodines: lo que no está en la lista se deniega. Cualquier excepción la trata
 * `ApiLocal` como denegación.
 */
class ControlPorLista(permitidas: List<Pair<String, String>>) : ControlAcceso {
    private val patrones: List<Pair<String, Regex>> = permitidas.map { (metodo, plantilla) -> metodo to patronDe(plantilla) }

    override fun permite(solicitud: Solicitud): Boolean = patrones.any { (metodo, patron) -> metodo == solicitud.metodo && patron.matches(solicitud.ruta) }

    companion object {
        /** El mismo patrón que construye `Ruta` (llaves siempre escapadas por ICU). */
        fun patronDe(plantilla: String): Regex = Regex("^" + plantilla.replace(Regex("\\{\\w+\\}"), "([^/]+)") + "$")
    }
}

/**
 * Lista explícita de las rutas que una cuenta abierta puede usar. Quedan DENEGADAS a propósito: todo lo que cuelga de `/respaldo` (el respaldo está
 * deshabilitado en la arquitectura de cuentas) y `POST /auth/logout` (no existe «Salir» en la interfaz de la app y cerrar la sesión es un
 * control nativo). Una prueba del emulador comprueba que cada ruta del router está en una de las dos listas.
 */
object ControlRestrictivoPrueba {
    val RUTAS_PERMITIDAS: List<Pair<String, String>> = listOf(
        "GET" to "/contexto",
        "GET" to "/categorias",
        "GET" to "/auth/csrf",
        "GET" to "/auth/yo",
        "GET" to "/deudas", "POST" to "/deudas", "GET" to "/deudas/{id}", "PUT" to "/deudas/{id}", "PATCH" to "/deudas/{id}/saldo",
        "GET" to "/activos", "POST" to "/activos", "GET" to "/activos/{id}", "PUT" to "/activos/{id}", "DELETE" to "/activos/{id}",
        "PUT" to "/activos/{id}/reserva-emergencia",
        "GET" to "/pasivos", "POST" to "/pasivos", "GET" to "/pasivos/{id}", "PUT" to "/pasivos/{id}", "DELETE" to "/pasivos/{id}",
        "GET" to "/perfil", "PUT" to "/perfil",
        "PUT" to RUTA_POSPUESTO, // B2: «Configurar después» (ruta 38); solo existe en el router de las cuentas de esta variante
        "GET" to "/movimientos", "POST" to "/movimientos", "GET" to "/movimientos/{id}", "PUT" to "/movimientos/{id}", "DELETE" to "/movimientos/{id}",
        "GET" to "/periodos/{mes}", "GET" to "/periodos/{mes}/resumen", "POST" to "/periodos/{mes}/cerrar", "POST" to "/periodos/{mes}/reabrir",
        "GET" to "/periodos/{mes}/saldos/sugeridos", "PUT" to "/periodos/{mes}/saldos",
        "GET" to "/periodos/{mes}/requisitos-analisis",
        "POST" to "/periodos/{mes}/analisis", "GET" to "/periodos/{mes}/analisis", "GET" to "/analisis/{id}",
    )

    /** Rutas del router que NO se permiten a propósito. */
    val RUTAS_DENEGADAS_A_PROPOSITO: List<Pair<String, String>> = listOf(
        "POST" to "/auth/logout",
        "GET" to "/respaldo/estado", "POST" to "/respaldo/exportar", "POST" to "/respaldo/restaurar/seleccionar",
        "POST" to "/respaldo/restaurar/confirmar", "POST" to "/respaldo/restaurar/cancelar",
    )

    val control: ControlAcceso = ControlPorLista(RUTAS_PERMITIDAS)
}
