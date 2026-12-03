package com.finsana.app.cuentas

import com.finsana.app.api.ControlAcceso

/*
 * ETAPA 3: lista de rutas RESTRICTIVA de la variante `prueba` (los controles genéricos están en `ControlPorLista.kt`). Sustituye al control
 * transitorio permisivo de la etapa 1. Es la única autoridad nativa sobre las rutas; lo que la interfaz muestre u oculte es comodidad, no autorización.
 */

/**
 * Lista explícita de las rutas que una cuenta abierta puede usar. Queda DENEGADA a propósito `POST /auth/logout` (no existe «Salir» en la interfaz de la
 * app y cerrar la sesión es un control nativo). Las cinco rutas de `/respaldo` van en su propia lista ([RUTAS_DE_RESPALDO]) y se permiten desde el
 * 2026-12-03 (docs/plan-rediseño-visual.md §13). Una prueba del emulador comprueba que cada ruta del router está en alguna de las listas.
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
    )

    /** Respaldo de la cuenta abierta: exportar a un archivo elegido y restaurar con validación y confirmación explícita. */
    val RUTAS_DE_RESPALDO: List<Pair<String, String>> = listOf(
        "GET" to "/respaldo/estado", "POST" to "/respaldo/exportar", "POST" to "/respaldo/restaurar/seleccionar",
        "POST" to "/respaldo/restaurar/confirmar", "POST" to "/respaldo/restaurar/cancelar",
    )

    /**
     * Rutas del chat (Etapa 4, `docs/asistente-chat-etapa4.md`): solo existen en el router de `prueba`. Van en una lista APARTE para no tocar las 38 de
     * [RUTAS_PERMITIDAS] (sus pruebas fijan ese número). Las dos primeras son el chat con el servicio; las dos últimas, el modo guiado (sin red).
     */
    val RUTAS_DEL_ASISTENTE: List<Pair<String, String>> = listOf(
        "POST" to "/asistente/mensajes",
        "GET" to "/asistente/mensajes/{tarea}",
        "GET" to "/asistente/menu",
        "POST" to "/asistente/guiado",
    )

    /** Contadores de la sugerencia de categoría (alcance D): solo números; solo existen en el router de `prueba`. Lista APARTE, como las del chat. */
    val RUTAS_DE_SUGERENCIA: List<Pair<String, String>> = listOf(
        "GET" to "/sugerencias/uso",
        "POST" to "/sugerencias/uso",
    )

    val control: ControlAcceso = ControlPorLista(RUTAS_PERMITIDAS + RUTAS_DE_RESPALDO + RUTAS_DEL_ASISTENTE + RUTAS_DE_SUGERENCIA)
}
