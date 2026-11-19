package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso

/*
 * Lista de rutas RESTRICTIVA de la variante `comercial` (alcance B). Parte de la de `prueba` y añade: el respaldo (S2, con archivos reales), la
 * exportación legible y sus recordatorios (S2) y `GET /derecho` (S5). Es la única autoridad nativa sobre las rutas; lo que la interfaz muestre u oculte
 * es comodidad, no autorización. El DERECHO no se decide aquí: esta lista dice qué rutas existen; la puerta de S5 solo cierra la creación de análisis.
 */

/**
 * Lista explícita de las rutas que una cuenta abierta puede usar. Queda DENEGADA a propósito solo `POST /auth/logout` (no existe «Salir» en la
 * interfaz de la app y cerrar la sesión es un control nativo). Una prueba comprueba que cada ruta del router está en una de las dos listas.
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
        // S2: respaldo con archivos reales (exportar, restaurar con confirmación explícita).
        "GET" to "/respaldo/estado", "POST" to "/respaldo/exportar", "POST" to "/respaldo/restaurar/seleccionar",
        "POST" to "/respaldo/restaurar/confirmar", "POST" to "/respaldo/restaurar/cancelar",
        // S2: exportación legible, cifrado opcional y recordatorios.
        "GET" to "/exportacion/estado", "POST" to "/exportacion/legible", "POST" to "/exportacion/descifrar", "POST" to "/exportacion/cancelar",
        "POST" to "/exportacion/respaldo-registrado", "POST" to "/exportacion/recordatorio/posponer",
        // S5: estado del derecho (consultar siempre es libre; solo crear análisis nuevos exige derecho vigente).
        "GET" to "/derecho",
        // S8: comprar y restaurar con Google Play; la oferta tras el cuestionario se pospone sin perder nada.
        "POST" to "/derecho/comprar", "POST" to "/derecho/restaurar", "POST" to "/derecho/oferta/posponer",
        // Criterio 20: borrado de la cuenta (la confirmación explícita y la elección sobre los datos locales las exige la propia ruta).
        "POST" to "/cuenta/borrar",
    )

    /** Rutas del router que NO se permiten a propósito. */
    val RUTAS_DENEGADAS_A_PROPOSITO: List<Pair<String, String>> = listOf(
        "POST" to "/auth/logout",
    )

    val control: ControlAcceso = ControlPorLista(RUTAS_PERMITIDAS)
}
