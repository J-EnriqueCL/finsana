package com.finsana.app.respaldo

import android.content.Context
import android.net.Uri
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.ReglaNegocioException
import com.finsana.shared.domain.Transacciones
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Abre los selectores de archivo del sistema (los implementa la actividad). Los resultados vuelven por `alGuardar` / `alAbrir`. */
interface SelectorArchivos {
    fun guardar(nombreSugerido: String)
    fun abrir()
}

/** Lectura y escritura de los archivos elegidos (en Android, un `ContentResolver`; en las pruebas, memoria). */
interface EntradaSalidaArchivos {
    /** Lee todo el contenido; si supera [maxBytes] lanza [Respaldo.RespaldoInvalido]. */
    fun leer(uri: Uri, maxBytes: Long): ByteArray

    fun escribir(uri: Uri, bytes: ByteArray)
}

enum class Fase { INACTIVO, ESPERANDO_SELECTOR, PROCESANDO, EXPORTADO, VALIDADO, RESTAURADO, CANCELADO, ERROR }

class EstadoRespaldo(val fase: Fase, val mensaje: String? = null, val huella: String? = null, val detalle: Map<String, Any?>? = null) {
    fun aJson(): Map<String, Any?> = mapOf("fase" to fase, "mensaje" to mensaje, "huella" to huella, "detalle" to detalle)
}

/**
 * Respaldo y restauración. **Todas las operaciones corren en el hilo de datos** (las peticiones y los resultados de los selectores se
 * encolan allí): se serializan con el resto de operaciones sobre los datos y, mientras dura la restauración (una sola tarea en ese
 * hilo, una sola transacción), ninguna otra operación toca la base.
 *
 * **Exportar:** fotografía consistente (una transacción de lectura) → selector «guardar» → escritura → lectura de vuelta y comparación.
 * **Restaurar:** selector «abrir» → lectura → validación completa en una base temporal ([Respaldo.validar]) → resumen y espera de
 * confirmación EXPLÍCITA (con la huella de lo validado) → una transacción que reemplaza todo ([Respaldo.aplicar]). Si algo falla, la
 * transacción se revierte y los datos anteriores siguen intactos.
 *
 * El archivo exportado NO está cifrado: contiene los datos financieros en claro (la interfaz lo advierte antes de exportar).
 */
class ServicioRespaldo(
    private val contexto: Context,
    private val almacen: Almacen,
    private val transacciones: Transacciones,
    private val reloj: Clock,
    private val archivos: EntradaSalidaArchivos,
    private val encolar: (() -> Unit) -> Unit = { EjecutorDatos.hilo.execute(it) },
) {

    @Volatile
    var selector: SelectorArchivos? = null

    private enum class Operacion { EXPORTAR, RESTAURAR }

    private class Pendiente(val huella: String, val contenido: Respaldo.Contenido)

    // Estado: solo se toca en el hilo de datos.
    private var estado = EstadoRespaldo(Fase.INACTIVO)
    private var operacion: Operacion? = null
    private var salida: ByteArray? = null
    private var pendiente: Pendiente? = null

    fun estado(): EstadoRespaldo = estado

    private fun exigirLibre() {
        if (estado.fase == Fase.ESPERANDO_SELECTOR || estado.fase == Fase.PROCESANDO) {
            throw ConflictoException("OPERACION_EN_CURSO", "Ya hay una operación de respaldo en curso; espera a que termine o cancélala")
        }
    }

    private fun exigirSelector(): SelectorArchivos =
        selector ?: throw ConflictoException("SELECTOR_NO_DISPONIBLE", "No se puede abrir el selector de archivos del sistema en este momento")

    private fun limpiar() {
        salida = null
        pendiente = null
        operacion = null
    }

    // ------------------------------------------------------------------------------------------------------ exportar

    fun exportar(): EstadoRespaldo {
        exigirLibre()
        val sel = exigirSelector()
        limpiar()
        // La fotografía se toma AHORA, en una sola transacción de lectura: es consistente aunque luego la persona tarde en elegir.
        val contenido = transacciones.lectura("ServicioRespaldo.exportar") { Respaldo.leer(almacen.bd) }
        salida = Respaldo.serializar(contenido, Migraciones.VERSION_ACTUAL, Instant.now(reloj))
        operacion = Operacion.EXPORTAR
        estado = EstadoRespaldo(Fase.ESPERANDO_SELECTOR, "Elige dónde guardar el respaldo.")
        val hora = ZonedDateTime.now(reloj).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        sel.guardar("finsana-respaldo-$hora.finsana")
        return estado
    }

    /** Resultado del selector «guardar» (desde la interfaz de la actividad). */
    fun alGuardar(uri: Uri?) = encolar { procesarGuardado(uri) }

    /** Núcleo de [alGuardar]; público para que las pruebas lo ejecuten ya en el hilo de datos. */
    fun procesarGuardado(uri: Uri?) {
        if (operacion != Operacion.EXPORTAR || estado.fase != Fase.ESPERANDO_SELECTOR) return
        val bytes = salida
        if (uri == null || bytes == null) {
            limpiar()
            estado = EstadoRespaldo(Fase.CANCELADO, "No se guardó ningún archivo.")
            return
        }
        estado = EstadoRespaldo(Fase.PROCESANDO, "Guardando el respaldo…")
        estado = try {
            archivos.escribir(uri, bytes)
            // Se lee de vuelta lo escrito y se compara: no se afirma que está guardado sin comprobarlo.
            val leido = archivos.leer(uri, Respaldo.MAX_BYTES)
            if (!leido.contentEquals(bytes)) throw IllegalStateException("Lo leído no coincide con lo escrito")
            val resumen = Respaldo.interpretar(leido).let { Respaldo.resumen(it.contenido) }
            EstadoRespaldo(
                Fase.EXPORTADO, "Respaldo guardado y verificado. Recuerda: el archivo NO está cifrado.", Respaldo.sha256(bytes),
                mapOf("bytes" to bytes.size, "resumen" to resumen),
            )
        } catch (e: Exception) {
            EstadoRespaldo(Fase.ERROR, "No se pudo guardar o verificar el respaldo. No confíes en el archivo elegido; intenta de nuevo.")
        } finally {
            limpiar()
        }
    }

    // ------------------------------------------------------------------------------------------------------ restaurar

    fun seleccionarRestauracion(): EstadoRespaldo {
        exigirLibre()
        val sel = exigirSelector()
        limpiar()
        operacion = Operacion.RESTAURAR
        estado = EstadoRespaldo(Fase.ESPERANDO_SELECTOR, "Elige el archivo de respaldo.")
        sel.abrir()
        return estado
    }

    /** Resultado del selector «abrir» (desde la interfaz de la actividad). */
    fun alAbrir(uri: Uri?) = encolar { procesarAbierto(uri) }

    fun procesarAbierto(uri: Uri?) {
        if (operacion != Operacion.RESTAURAR || estado.fase != Fase.ESPERANDO_SELECTOR) return
        if (uri == null) {
            limpiar()
            estado = EstadoRespaldo(Fase.CANCELADO, "No se eligió ningún archivo. No se cambió nada.")
            return
        }
        estado = EstadoRespaldo(Fase.PROCESANDO, "Validando el respaldo…")
        estado = try {
            val bytes = archivos.leer(uri, Respaldo.MAX_BYTES)
            val (archivo, contenido) = Respaldo.validar(contexto, bytes)
            val actual = transacciones.lectura("ServicioRespaldo.resumenActual") { Respaldo.resumen(Respaldo.leer(almacen.bd)) }
            pendiente = Pendiente(archivo.huella, contenido)
            EstadoRespaldo(
                Fase.VALIDADO, "El respaldo es válido. Falta tu confirmación para reemplazar los datos actuales.", archivo.huella,
                mapOf(
                    "creadoEn" to archivo.creadoEn.toString(),
                    "esquema" to archivo.esquema,
                    "bytes" to bytes.size,
                    "respaldo" to Respaldo.resumen(contenido),
                    "actual" to actual,
                ),
            )
        } catch (e: Respaldo.RespaldoInvalido) {
            pendiente = null
            EstadoRespaldo(Fase.ERROR, "${e.message} No se cambió nada.")
        } catch (e: Exception) {
            pendiente = null
            EstadoRespaldo(Fase.ERROR, "No se pudo leer el archivo elegido. No se cambió nada.")
        }
        operacion = null
    }

    /**
     * Reemplaza TODOS los datos por los del respaldo validado. Exige la huella exacta de lo validado (no se restaura otra cosa que
     * la que se mostró). Una sola transacción: si falla, todo se revierte y los datos anteriores quedan intactos.
     */
    fun confirmarRestauracion(huella: String): EstadoRespaldo {
        val p = pendiente
        if (estado.fase != Fase.VALIDADO || p == null) {
            throw ConflictoException("SIN_RESPALDO_VALIDADO", "No hay un respaldo validado pendiente de confirmar")
        }
        if (p.huella != huella) throw ConflictoException("RESPALDO_NO_COINCIDE", "El respaldo confirmado no es el que se validó")
        try {
            transacciones.escritura("ServicioRespaldo.restaurar") { Respaldo.aplicar(almacen.bd, p.contenido) }
        } catch (e: Throwable) {
            // La transacción ya se revirtió: los datos anteriores siguen intactos.
            val mensaje = if (e is Respaldo.RespaldoInvalido) "${e.message} No se cambió nada." else "La restauración falló y no se cambió nada."
            estado = EstadoRespaldo(Fase.ERROR, mensaje)
            limpiar()
            throw ReglaNegocioException("RESTAURACION_FALLIDA", mensaje)
        }
        val resumen = Respaldo.resumen(p.contenido)
        limpiar()
        estado = EstadoRespaldo(Fase.RESTAURADO, "Datos restaurados.", huella, mapOf("respaldo" to resumen))
        return estado
    }

    /** Abandona lo que esté en curso o pendiente (no toca los datos). */
    fun cancelar(): EstadoRespaldo {
        limpiar()
        estado = EstadoRespaldo(Fase.INACTIVO)
        return estado
    }
}
