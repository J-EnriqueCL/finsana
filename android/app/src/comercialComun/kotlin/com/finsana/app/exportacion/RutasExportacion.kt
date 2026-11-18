package com.finsana.app.exportacion

import com.finsana.app.api.LectorCuerpo
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.ValidacionFallida

/*
 * Rutas de la exportación (S2), SOLO en la variante comercial. Los selectores de archivo del sistema son asíncronos: iniciar una operación devuelve 202 y
 * la interfaz consulta `GET /exportacion/estado` hasta que termina. Ninguna ruta consulta el derecho, la red ni Google: exportar siempre es libre.
 *
 *   GET  /exportacion/estado                 fase + recordatorio (última exportación y si toca recordar)
 *   POST /exportacion/legible                {"contrasena": "..."|null}: JSON legible, cifrado si hay contraseña       -> 202
 *   POST /exportacion/descifrar              {"contrasena": "..."}: elige una exportación cifrada y guarda la copia clara -> 202
 *   POST /exportacion/cancelar               abandona lo que esté en curso
 *   POST /exportacion/respaldo-registrado    {"huella": "..."}: anota un respaldo YA exportado (el servicio lo confirma)  -> 204 | 409
 *   POST /exportacion/recordatorio/posponer  «Más tarde»                                                                  -> 204
 */
fun rutasExportacion(servicio: ServicioExportacion): List<Ruta> = listOf(
    Ruta("GET", "/exportacion/estado") { Respuesta.ok(servicio.estado().aJson() + servicio.recordatorio()) },
    Ruta("POST", "/exportacion/legible") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("contrasena"))
        val contrasena = l.texto("contrasena", obligatorio = false, noVacio = false, max = CifradoExportacion.MAX_CONTRASENA)
        l.cerrar()
        Respuesta(202, servicio.exportarLegible(contrasena).aJson())
    },
    Ruta("POST", "/exportacion/descifrar") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("contrasena"))
        val contrasena = l.texto("contrasena", max = CifradoExportacion.MAX_CONTRASENA)
        l.cerrar()
        Respuesta(202, servicio.elegirParaDescifrar(contrasena!!).aJson())
    },
    Ruta("POST", "/exportacion/cancelar") { Respuesta.ok(servicio.cancelar().aJson()) },
    Ruta("POST", "/exportacion/respaldo-registrado") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("huella"))
        val huella = l.texto("huella", max = 64)
        l.cerrar()
        if (!servicio.registrarRespaldo(huella!!)) throw com.finsana.shared.domain.ConflictoException("RESPALDO_NO_EXPORTADO", "No hay un respaldo exportado con esa huella")
        Respuesta.sinContenido()
    },
    Ruta("POST", "/exportacion/recordatorio/posponer") {
        servicio.posponerRecordatorio()
        Respuesta.sinContenido()
    },
)
