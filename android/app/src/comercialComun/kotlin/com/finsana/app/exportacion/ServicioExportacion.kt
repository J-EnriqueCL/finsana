package com.finsana.app.exportacion

import android.net.Uri
import com.finsana.app.api.DetalleError
import com.finsana.app.api.ValidacionFallida
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import com.finsana.app.respaldo.EntradaSalidaArchivos
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.Transacciones
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Abre los selectores de archivo del sistema para la exportación (los implementa el enlace con la pantalla de datos). */
interface SelectorExportacion {
    fun guardar(nombreSugerido: String)
    fun abrir()
}

enum class FaseExportacion { INACTIVO, ESPERANDO_SELECTOR, PROCESANDO, EXPORTADO, CANCELADO, ERROR }

class EstadoExportacion(val fase: FaseExportacion, val mensaje: String? = null, val detalle: Map<String, Any?>? = null) {
    fun aJson(): Map<String, Any?> = mapOf("fase" to fase, "mensaje" to mensaje, "detalle" to detalle)
}

/**
 * Exportación legible (S2) y descifrado de una exportación cifrada. Todas las operaciones corren en el hilo de datos (como el respaldo): las peticiones y
 * los resultados de los selectores se encolan allí, así que se serializan con el resto de operaciones sobre los datos.
 *
 * **Exportar:** fotografía consistente (una transacción de lectura) → JSON legible → cifrado opcional con la contraseña de la persona → selector «guardar»
 * → escritura → lectura de vuelta y comparación. **Descifrar:** selector «abrir» → descifrado con la contraseña → selector «guardar» para la copia en claro.
 *
 * Funciona SIN derecho, SIN red y SIN Google: no consulta ninguno de los tres. La contraseña vive solo en memoria mientras dura la operación y se descarta.
 */
class ServicioExportacion(
    private val almacen: Almacen,
    private val transacciones: Transacciones,
    private val reloj: Clock,
    private val archivos: EntradaSalidaArchivos,
    private val memoria: AlmacenDeExportacion,
    private val respaldoActual: () -> com.finsana.app.respaldo.ServicioRespaldo?,
    private val encolar: (() -> Unit) -> Unit = { EjecutorDatos.hilo.execute(it) },
) {
    @Volatile
    var selector: SelectorExportacion? = null

    private enum class Operacion { EXPORTAR, DESCIFRAR_ABRIR, DESCIFRAR_GUARDAR }

    // Estado: solo se toca en el hilo de datos.
    private var estado = EstadoExportacion(FaseExportacion.INACTIVO)
    private var operacion: Operacion? = null
    private var salida: ByteArray? = null
    private var cifrada = false
    private var resumen: Map<String, Int>? = null
    private var contrasena: String? = null

    fun estado(): EstadoExportacion = estado

    private fun exigirLibre() {
        if (estado.fase == FaseExportacion.ESPERANDO_SELECTOR || estado.fase == FaseExportacion.PROCESANDO) {
            throw ConflictoException("OPERACION_EN_CURSO", "Ya hay una exportación en curso; espera a que termine o cancélala")
        }
    }

    private fun exigirSelector(): SelectorExportacion =
        selector ?: throw ConflictoException("SELECTOR_NO_DISPONIBLE", "No se puede abrir el selector de archivos del sistema en este momento")

    private fun limpiar() {
        salida = null
        operacion = null
        contrasena = null
        resumen = null
    }

    private fun hora(): String = ZonedDateTime.now(reloj).format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))

    // ------------------------------------------------------------------------------------------------------ exportar

    /** [contrasena]: `null` o vacía = sin cifrar; si no, de 8 a 128 caracteres. */
    fun exportarLegible(contrasena: String?): EstadoExportacion {
        exigirLibre()
        val clave = contrasena?.takeIf { it.isNotEmpty() }
        if (clave != null && !CifradoExportacion.contrasenaValida(clave)) {
            throw ValidacionFallida(listOf(DetalleError("contrasena", "debe tener entre ${CifradoExportacion.MIN_CONTRASENA} y ${CifradoExportacion.MAX_CONTRASENA} caracteres")))
        }
        val sel = exigirSelector()
        limpiar()
        val ahora = Instant.now(reloj)
        val contenido = transacciones.lectura("ServicioExportacion.exportar") { Respaldo.leer(almacen.bd) }
        val claro = ExportacionLegible.serializar(contenido, Migraciones.VERSION_ACTUAL, ahora)
        salida = if (clave == null) claro else CifradoExportacion.cifrar(claro, clave)
        cifrada = clave != null
        resumen = ExportacionLegible.resumen(contenido)
        operacion = Operacion.EXPORTAR
        estado = EstadoExportacion(FaseExportacion.ESPERANDO_SELECTOR, "Elige dónde guardar la exportación.")
        sel.guardar(if (cifrada) "finsana-exportacion-${hora()}.cifrado.json" else "finsana-exportacion-${hora()}.json")
        return estado
    }

    fun elegirParaDescifrar(contrasena: String): EstadoExportacion {
        exigirLibre()
        if (contrasena.isEmpty() || contrasena.length > CifradoExportacion.MAX_CONTRASENA) {
            throw ValidacionFallida(listOf(DetalleError("contrasena", "es obligatoria")))
        }
        val sel = exigirSelector()
        limpiar()
        this.contrasena = contrasena
        operacion = Operacion.DESCIFRAR_ABRIR
        estado = EstadoExportacion(FaseExportacion.ESPERANDO_SELECTOR, "Elige la exportación cifrada.")
        sel.abrir()
        return estado
    }

    /** Resultado del selector «guardar». */
    fun alGuardar(uri: Uri?) = encolar { procesarGuardado(uri) }

    fun procesarGuardado(uri: Uri?) {
        val op = operacion
        if ((op != Operacion.EXPORTAR && op != Operacion.DESCIFRAR_GUARDAR) || estado.fase != FaseExportacion.ESPERANDO_SELECTOR) return
        val bytes = salida
        if (uri == null || bytes == null) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.CANCELADO, "No se guardó ningún archivo.")
            return
        }
        estado = EstadoExportacion(FaseExportacion.PROCESANDO, "Guardando…")
        val eraExportacion = op == Operacion.EXPORTAR
        val eraCifrada = cifrada
        val cuentas = resumen
        estado = try {
            archivos.escribir(uri, bytes)
            // Se lee de vuelta lo escrito y se compara: no se afirma que está guardado sin comprobarlo.
            if (!archivos.leer(uri, Respaldo.MAX_BYTES).contentEquals(bytes)) throw IllegalStateException("Lo leído no coincide con lo escrito")
            if (eraExportacion) {
                memoria.guardar(RecordatorioExportacion.exportada(memoria.leer(Instant.now(reloj)), Instant.now(reloj), "legible", eraCifrada))
                EstadoExportacion(
                    FaseExportacion.EXPORTADO,
                    if (eraCifrada) "Exportación guardada y verificada, cifrada con tu contraseña. Si la olvidas, no se puede recuperar."
                    else "Exportación guardada y verificada. Recuerda: el archivo NO está cifrado.",
                    mapOf("tipo" to "legible", "cifrada" to eraCifrada, "bytes" to bytes.size, "resumen" to cuentas),
                )
            } else {
                EstadoExportacion(
                    FaseExportacion.EXPORTADO, "Copia descifrada guardada. Ese archivo NO está cifrado.",
                    mapOf("tipo" to "descifrada", "cifrada" to false, "bytes" to bytes.size),
                )
            }
        } catch (e: Exception) {
            EstadoExportacion(FaseExportacion.ERROR, "No se pudo guardar o verificar el archivo. No confíes en el archivo elegido; intenta de nuevo.")
        } finally {
            limpiar()
        }
    }

    /** Resultado del selector «abrir» (para descifrar). */
    fun alAbrir(uri: Uri?) = encolar { procesarAbierto(uri) }

    fun procesarAbierto(uri: Uri?) {
        if (operacion != Operacion.DESCIFRAR_ABRIR || estado.fase != FaseExportacion.ESPERANDO_SELECTOR) return
        val clave = contrasena
        if (uri == null || clave == null) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.CANCELADO, "No se eligió ningún archivo.")
            return
        }
        estado = EstadoExportacion(FaseExportacion.PROCESANDO, "Descifrando…")
        val claro = try {
            CifradoExportacion.descifrar(archivos.leer(uri, Respaldo.MAX_BYTES), clave)
        } catch (e: CifradoExportacion.ContrasenaIncorrecta) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.ERROR, "La contraseña es incorrecta o el archivo está alterado. No se guardó nada.")
            return
        } catch (e: CifradoExportacion.ArchivoNoValido) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.ERROR, "Ese archivo no es una exportación cifrada de FinSana. No se guardó nada.")
            return
        } catch (e: Exception) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.ERROR, "No se pudo leer el archivo elegido. No se guardó nada.")
            return
        }
        contrasena = null // la contraseña ya no hace falta
        val sel = selector
        if (sel == null) {
            limpiar()
            estado = EstadoExportacion(FaseExportacion.ERROR, "No se puede abrir el selector de archivos del sistema en este momento.")
            return
        }
        salida = claro
        cifrada = false
        operacion = Operacion.DESCIFRAR_GUARDAR
        estado = EstadoExportacion(FaseExportacion.ESPERANDO_SELECTOR, "Elige dónde guardar la copia SIN cifrar.")
        sel.guardar("finsana-exportacion-descifrada-${hora()}.json")
    }

    /** Abandona lo que esté en curso (no toca los datos). */
    fun cancelar(): EstadoExportacion {
        limpiar()
        estado = EstadoExportacion(FaseExportacion.INACTIVO)
        return estado
    }

    // ------------------------------------------------------------------------------------------------------ recordatorios

    /** Lo recordado de esta cuenta y si hoy toca recordar (la primera lectura crea el registro del primer acceso). */
    fun recordatorio(): Map<String, Any?> {
        val ahora = Instant.now(reloj)
        val e = memoria.leer(ahora)
        val motivo = RecordatorioExportacion.motivo(e, ahora)
        return mapOf(
            "ultima" to e.ultimaExportacion?.let { mapOf("en" to it.toString(), "tipo" to e.ultimoTipo, "cifrada" to e.ultimaCifrada) },
            "diasDesdeUltima" to RecordatorioExportacion.diasDesdeUltima(e, ahora),
            "recordar" to (motivo != null),
            "motivo" to motivo?.name,
        )
    }

    /** «Más tarde»: el aviso del primer acceso no vuelve y el periódico se pospone una semana. */
    fun posponerRecordatorio() {
        val ahora = Instant.now(reloj)
        memoria.guardar(RecordatorioExportacion.pospuesto(memoria.leer(ahora), ahora))
    }

    /**
     * Anota que el respaldo se exportó, SOLO si el servicio de respaldo confirma esa huella como exportada: la interfaz no puede inventar una exportación
     * para silenciar el recordatorio.
     */
    fun registrarRespaldo(huella: String): Boolean {
        val r = respaldoActual()?.estado() ?: return false
        if (r.fase != com.finsana.app.respaldo.Fase.EXPORTADO || r.huella != huella) return false
        val ahora = Instant.now(reloj)
        memoria.guardar(RecordatorioExportacion.exportada(memoria.leer(ahora), ahora, "respaldo", false))
        return true
    }
}
