package com.finsana.app.compras

import android.app.Activity
import com.finsana.app.api.LectorCuerpo
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.ValidacionFallida
import com.finsana.app.api.DetalleError
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.json.Json
import com.finsana.shared.domain.ConflictoException
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant

/*
 * Rutas de la compra (S8), SOLO en la variante comercial. Comprar y restaurar son asíncronos (Google Play abre su propia pantalla): devuelven 202 y la interfaz
 * consulta `GET /derecho`, que trae el estado de la compra. Ninguna ruta toca lo ya creado ni la exportación.
 *
 *   POST /derecho/comprar            {"tipo": "COMPRA_INICIAL"|"SUSCRIPCION"}   abre el pago de Google Play                       -> 202 | 409
 *   POST /derecho/restaurar          restaura lo que Play y el servicio saben de esta cuenta                                       -> 202 | 409
 *   POST /derecho/oferta/posponer    «Más tarde» de la oferta: no vuelve en una semana                                             -> 204
 */
fun rutasDeCompras(servicio: ServicioDeCompras, oferta: AlmacenDeOferta, actividad: () -> Activity?): List<Ruta> = listOf(
    Ruta("POST", "/derecho/comprar") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("tipo"))
        val tipo = l.enumeracion("tipo", TipoDeCompra.values().toList())
        l.cerrar()
        val pantalla = actividad() ?: throw ConflictoException("PANTALLA_NO_DISPONIBLE", "No se puede abrir el pago de Google Play en este momento")
        if (!servicio.comprar(tipo!!, pantalla)) throw ConflictoException("COMPRA_EN_CURSO", "Ya hay una compra en curso")
        Respuesta(202, mapOf("compra" to estadoJson(servicio.estado)))
    },
    Ruta("POST", "/derecho/restaurar") {
        if (!servicio.restaurar()) throw ConflictoException("COMPRA_EN_CURSO", "Ya hay una compra o una restauración en curso")
        Respuesta(202, mapOf("compra" to estadoJson(servicio.estado)))
    },
    Ruta("POST", "/derecho/oferta/posponer") {
        oferta.posponer()
        Respuesta.sinContenido()
    },
)

fun estadoJson(e: EstadoDeCompra): Map<String, Any?> = mapOf("fase" to e.fase, "codigo" to e.codigo)

/** Lo que `GET /derecho` añade: el estado de la compra, los productos con su precio localizado y si toca mostrar la oferta. */
fun extrasDeDerecho(servicio: ServicioDeCompras, oferta: AlmacenDeOferta, vigente: () -> Boolean): Map<String, Any?> = mapOf(
    "compra" to estadoJson(servicio.estado),
    "productos" to servicio.productos().map { mapOf("tipo" to it.tipo, "precio" to it.precio) },
    "ofertaPendiente" to oferta.debeMostrar(vigente()),
)

/**
 * La oferta de compra tras el cuestionario (S9): se muestra mientras la cuenta no tenga derecho, y «Más tarde» la oculta una semana SIN perder nada. Un archivo
 * pequeño por cuenta (fuera de la base y de los respaldos), como el de los recordatorios de exportación.
 */
class AlmacenDeOferta(private val carpeta: File, private val cuenta: CuentaId, private val reloj: Clock) {
    private val archivo: File get() = File(carpeta, "oferta-${cuenta.huella}.json")

    private fun pospuestoHasta(): Instant? = try {
        ((Json.leer(archivo.readText(Charsets.UTF_8)) as? Map<*, *>)?.get("pospuestoHasta") as? String)?.let { Instant.parse(it) }
    } catch (e: Exception) {
        null
    }

    /** Sin derecho vigente y sin «Más tarde» vigente. */
    fun debeMostrar(tieneDerecho: Boolean): Boolean {
        if (tieneDerecho) return false
        val hasta = pospuestoHasta() ?: return true
        return !Instant.now(reloj).isBefore(hasta)
    }

    fun posponer() {
        carpeta.mkdirs()
        val temporal = File(carpeta, archivo.name + ".tmp")
        temporal.writeText(Json.escribir(mapOf("pospuestoHasta" to Instant.now(reloj).plus(APLAZAMIENTO).toString())), Charsets.UTF_8)
        if (!temporal.renameTo(archivo)) {
            archivo.delete()
            if (!temporal.renameTo(archivo)) throw IOException("No se pudo guardar la oferta")
        }
    }

    companion object {
        val APLAZAMIENTO: Duration = Duration.ofDays(7)
    }
}
