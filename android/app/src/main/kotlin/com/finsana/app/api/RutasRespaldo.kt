package com.finsana.app.api

import com.finsana.app.respaldo.ServicioRespaldo

/*
 * Respaldo y restauración. Estas rutas SOLO existen en la app (no hay equivalente en el backend). Los selectores de archivo del
 * sistema son asíncronos: iniciar una operación devuelve 202 y la interfaz consulta `GET /respaldo/estado` hasta que termina.
 *
 *   GET  /respaldo/estado                    fase actual (INACTIVO, ESPERANDO_SELECTOR, PROCESANDO, EXPORTADO, VALIDADO, RESTAURADO, CANCELADO, ERROR)
 *   POST /respaldo/exportar                  toma la fotografía y abre el selector «guardar»          -> 202
 *   POST /respaldo/restaurar/seleccionar     abre el selector «abrir»; al elegir, valida a fondo       -> 202
 *   POST /respaldo/restaurar/confirmar       {"huella": "...", "confirmo": true}: reemplaza TODO       -> 200 | 409 | 422
 *   POST /respaldo/restaurar/cancelar        abandona lo pendiente (no toca los datos)                 -> 200
 */
fun rutasRespaldo(servicio: ServicioRespaldo): List<Ruta> = listOf(
    Ruta("GET", "/respaldo/estado") { Respuesta.ok(servicio.estado().aJson()) },
    Ruta("POST", "/respaldo/exportar") { Respuesta(202, servicio.exportar().aJson()) },
    Ruta("POST", "/respaldo/restaurar/seleccionar") { Respuesta(202, servicio.seleccionarRestauracion().aJson()) },
    Ruta("POST", "/respaldo/restaurar/confirmar") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("huella", "confirmo"))
        val huella = l.texto("huella", max = 64)
        val confirmo = l.booleano("confirmo")
        l.cerrar()
        // La confirmación debe ser explícita: `confirmo: true`.
        if (confirmo != true) throw ValidacionFallida(listOf(DetalleError("confirmo", "debe confirmarse de forma explícita")))
        Respuesta.ok(servicio.confirmarRestauracion(huella!!).aJson())
    },
    Ruta("POST", "/respaldo/restaurar/cancelar") { Respuesta.ok(servicio.cancelar().aJson()) },
)
