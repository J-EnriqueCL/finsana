package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso

/*
 * S1 (alcance B): lista de rutas RESTRICTIVA de la variante `comercial`. Arranca como copia de la de `prueba`; S2 rehabilitará las rutas de respaldo y S5
 * añadirá las de derecho. Es la única autoridad nativa sobre las rutas; lo que la interfaz muestre u oculte es comodidad, no autorización.
 */

/**
 * Lista explícita de las rutas que una cuenta abierta puede usar. Quedan DENEGADAS a propósito: todo lo que cuelga de `/respaldo` (el respaldo está
 * deshabilitado en la arquitectura de cuentas) y `POST /auth/logout` (no existe «Salir» en la interfaz de la app y cerrar la sesión es un
 * control nativo). Una prueba del emulador comprueba que cada ruta del router está en una de las dos listas.
 */
object ControlRestrictivoComercial {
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
