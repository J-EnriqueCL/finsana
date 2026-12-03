package com.finsana.app.exportacion

import com.finsana.app.cuentas.CuentaId
import com.finsana.app.json.Json
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Lo que se recuerda de la exportación de UNA cuenta. No es un dato financiero. */
data class EstadoDeExportacion(
    val primerAcceso: Instant,
    val ultimaExportacion: Instant? = null,
    /** `respaldo` o `legible`. */
    val ultimoTipo: String? = null,
    val ultimaCifrada: Boolean? = null,
    val primerAvisoVisto: Boolean = false,
    val avisoPospuestoHasta: Instant? = null,
)

enum class MotivoRecordatorio { PRIMER_ACCESO, PERIODICO }

/**
 * Cuándo recordar que hay que exportar (S2): al primer acceso (una vez, mientras nunca se haya exportado), en Más (siempre se muestra la última
 * exportación) y cada 90 días sin exportar. Función pura. Un recordatorio es un aviso: nunca bloquea nada.
 */
object RecordatorioExportacion {
    const val DIAS = 90L
    val APLAZAMIENTO: Duration = Duration.ofDays(7)

    /** El motivo por el que hoy hay que recordarlo, o `null` si no toca. */
    fun motivo(e: EstadoDeExportacion, ahora: Instant): MotivoRecordatorio? {
        if (e.ultimaExportacion == null && !e.primerAvisoVisto) return MotivoRecordatorio.PRIMER_ACCESO
        val base = e.ultimaExportacion ?: e.primerAcceso
        val pasados = Duration.between(base, ahora)
        if (pasados >= Duration.ofDays(DIAS) && (e.avisoPospuestoHasta == null || !ahora.isBefore(e.avisoPospuestoHasta))) return MotivoRecordatorio.PERIODICO
        return null
    }

    /** Días desde la última exportación (o `null` si nunca). */
    fun diasDesdeUltima(e: EstadoDeExportacion, ahora: Instant): Long? = e.ultimaExportacion?.let { Duration.between(it, ahora).toDays().coerceAtLeast(0) }

    fun exportada(e: EstadoDeExportacion, ahora: Instant, tipo: String, cifrada: Boolean) =
        e.copy(ultimaExportacion = ahora, ultimoTipo = tipo, ultimaCifrada = cifrada, primerAvisoVisto = true, avisoPospuestoHasta = null)

    fun pospuesto(e: EstadoDeExportacion, ahora: Instant) = e.copy(primerAvisoVisto = true, avisoPospuestoHasta = ahora.plus(APLAZAMIENTO))
}

/**
 * Almacén pequeño por cuenta: `exportacion-<huella>.json`, FUERA de la base financiera y de los respaldos (nunca viaja en un respaldo ni en una exportación).
 * Si falta o está dañado se empieza de nuevo (el único costo es un recordatorio de más).
 */
class AlmacenDeExportacion(private val carpeta: File, private val cuenta: CuentaId) {
    private val archivo: File get() = File(carpeta, "exportacion-${cuenta.huella}.json")

    fun leer(ahora: Instant): EstadoDeExportacion {
        val m = try {
            Json.leer(archivo.readText(Charsets.UTF_8)) as? Map<*, *>
        } catch (e: Exception) {
            null
        }
        val estado = m?.let {
            try {
                EstadoDeExportacion(
                    primerAcceso = Instant.parse(it["primerAcceso"] as String),
                    ultimaExportacion = (it["ultimaExportacion"] as? String)?.let(Instant::parse),
                    ultimoTipo = it["ultimoTipo"] as? String,
                    ultimaCifrada = it["ultimaCifrada"] as? Boolean,
                    primerAvisoVisto = it["primerAvisoVisto"] == true,
                    avisoPospuestoHasta = (it["avisoPospuestoHasta"] as? String)?.let(Instant::parse),
                )
            } catch (e: Exception) {
                null
            }
        }
        if (estado != null) return estado
        return EstadoDeExportacion(primerAcceso = ahora).also { guardar(it) }
    }

    fun guardar(e: EstadoDeExportacion) {
        carpeta.mkdirs()
        val texto = Json.escribir(
            linkedMapOf(
                "primerAcceso" to e.primerAcceso.toString(), "ultimaExportacion" to e.ultimaExportacion?.toString(), "ultimoTipo" to e.ultimoTipo,
                "ultimaCifrada" to e.ultimaCifrada, "primerAvisoVisto" to e.primerAvisoVisto, "avisoPospuestoHasta" to e.avisoPospuestoHasta?.toString(),
            ),
        )
        val temporal = File(carpeta, archivo.name + ".tmp")
        temporal.writeText(texto, Charsets.UTF_8)
        if (!temporal.renameTo(archivo)) {
            archivo.delete()
            if (!temporal.renameTo(archivo)) throw IOException("No se pudo guardar el estado de la exportación")
        }
    }
}
