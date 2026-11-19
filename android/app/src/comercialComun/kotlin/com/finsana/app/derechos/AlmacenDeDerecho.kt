package com.finsana.app.derechos

import com.finsana.app.cuentas.CuentaId
import com.finsana.app.json.Json
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Base64

/*
 * S4 (alcance B): almacén LOCAL del derecho. Un archivo por cuenta, FUERA de la base financiera (nunca dentro de ella, de los respaldos ni de las
 * exportaciones), firmado con una clave del Android Keystore y con un ancla de tiempo monótona. La app decide con ESTE archivo: el servicio y Google Play
 * solo lo actualizan cuando hay red.
 *
 * Protege contra ediciones casuales del archivo y contra mover el reloj del teléfono hacia atrás para alargar un derecho. NO es una defensa contra un
 * teléfono con root ni contra un APK modificado: el impacto de ese fraude es solo ganar análisis nuevos (docs/suscripcion.md, riesgos).
 *
 * El archivo NO guarda el correo, ni datos financieros, ni el token de compra. La carpeta se excluye de las copias automáticas de Android
 * (`allowBackup=false` y las reglas de extracción excluyen el dominio `file`).
 */

/** Firma y verificación del contenido. En la app es el Keystore ([KeystoreHmac]); en las pruebas, una clave en memoria. */
interface FirmadorDeDerecho {
    fun firmar(bytes: ByteArray): ByteArray

    /** `false` ante una firma distinta o si la clave ya no existe: el archivo se trata como alterado. Nunca lanza. */
    fun verificar(bytes: ByteArray, firma: ByteArray): Boolean
}

/** Tres lecturas del tiempo: la hora de pared (editable por la persona), el reloj de arranque (monótono, no editable) y el identificador de arranque. */
interface FuenteDeTiempo {
    fun ahora(): Instant
    fun relojDeArranqueMs(): Long
    fun idDeArranque(): Long
}

/** Ancla de tiempo guardada con cada escritura. */
data class AnclaDeTiempo(val instante: Instant, val relojDeArranqueMs: Long, val idDeArranque: Long) {
    companion object {
        /** Diferencia tolerada entre relojes (ajustes automáticos de hora, redondeos). */
        val TOLERANCIA: Duration = Duration.ofMinutes(2)

        /**
         * ¿Hay señales de que la hora de pared se movió HACIA ATRÁS? Dos pruebas:
         *  - la hora actual es anterior a la mayor hora ya vista ([maximoVisto]), aunque haya habido un reinicio;
         *  - en el mismo arranque, el reloj monótono dice que ha pasado más tiempo del que muestra la hora de pared.
         * Mover el reloj hacia ADELANTE solo acorta el derecho, así que no es una amenaza y no se marca.
         */
        fun relojAtrasado(ancla: AnclaDeTiempo, maximoVisto: Instant, ahora: Instant, relojDeArranqueAhoraMs: Long, idDeArranqueAhora: Long): Boolean {
            if (ahora.plus(TOLERANCIA).isBefore(maximoVisto)) return true
            if (idDeArranqueAhora == ancla.idDeArranque && idDeArranqueAhora != -1L) {
                val transcurrido = Duration.ofMillis((relojDeArranqueAhoraMs - ancla.relojDeArranqueMs).coerceAtLeast(0))
                val esperado = ancla.instante.plus(transcurrido)
                if (ahora.plus(TOLERANCIA).isBefore(esperado)) return true
            }
            return false
        }
    }
}

/** Resultado de leer el archivo de una cuenta. */
sealed interface LecturaDeDerecho {
    /** No hay archivo (la cuenta nunca tuvo derecho en este teléfono). */
    object Ausente : LecturaDeDerecho

    /** Archivo íntegro. [relojSospechoso]: la hora de pared parece haberse movido hacia atrás (se debe tratar como «sin confirmar»). */
    data class Valida(val datos: DatosDeDerecho, val relojSospechoso: Boolean) : LecturaDeDerecho

    /** Firma incorrecta, archivo de otra cuenta, formato desconocido o contenido ilegible: se trata como «sin confirmar». Nada se borra. */
    data class Alterada(val motivo: String) : LecturaDeDerecho
}

class AlmacenDeDerecho(
    private val carpeta: File,
    private val cuenta: CuentaId,
    private val firmador: FirmadorDeDerecho,
    private val tiempo: FuenteDeTiempo,
) {
    private val archivo: File get() = File(carpeta, "derecho-${cuenta.huella}.dat")

    /** Escribe los datos con una ancla nueva. Atómico: se escribe un temporal y se renombra; un corte no deja un archivo a medias. */
    fun guardar(datos: DatosDeDerecho) = escribir(datos, maximoVisto = maxOf(tiempo.ahora(), leerMaximoVisto() ?: Instant.EPOCH))

    fun borrar() {
        archivo.delete()
    }

    fun leer(): LecturaDeDerecho {
        val f = archivo
        if (!f.exists()) return LecturaDeDerecho.Ausente
        val contenido = try {
            f.readBytes()
        } catch (e: IOException) {
            return LecturaDeDerecho.Alterada("ilegible")
        }
        val partido = analizar(contenido) ?: return LecturaDeDerecho.Alterada("formato")
        val (payload, firma) = partido
        if (!firmador.verificar(payload, firma)) return LecturaDeDerecho.Alterada("firma")
        val m = (try { Json.leer(String(payload, Charsets.UTF_8)) } catch (e: Exception) { null }) as? Map<*, *> ?: return LecturaDeDerecho.Alterada("formato")
        if (m["v"] != java.math.BigDecimal.ONE && m["v"] != 1) return LecturaDeDerecho.Alterada("version")
        if (m["cuenta"] != cuenta.huella) return LecturaDeDerecho.Alterada("cuenta")
        return try {
            val datos = DatosDeDerecho(
                compra = (m["compra"] as? Map<*, *>)?.let { CompraInicial(Instant.parse(it["compradaEn"] as String), it["reembolsada"] as Boolean) },
                suscripcion = (m["suscripcion"] as? Map<*, *>)?.let { Suscripcion(EstadoSuscripcion.valueOf(it["estado"] as String), Instant.parse(it["vigenteHasta"] as String)) },
                ultimaConfirmacion = (m["ultimaConfirmacion"] as? String)?.let { Instant.parse(it) },
                sincronizacionPendiente = m["sincronizacionPendiente"] == true,
                // Los archivos escritos antes de los contracargos no traen este campo: faltar es «sin revisión».
                enRevision = m["enRevision"] == true,
            )
            val a = m["ancla"] as Map<*, *>
            val ancla = AnclaDeTiempo(Instant.parse(a["instante"] as String), (a["arranqueMs"] as java.math.BigDecimal).toLong(), (a["idArranque"] as java.math.BigDecimal).toLong())
            val maximo = Instant.parse(m["maximoVisto"] as String)
            val ahora = tiempo.ahora()
            val sospechoso = AnclaDeTiempo.relojAtrasado(ancla, maximo, ahora, tiempo.relojDeArranqueMs(), tiempo.idDeArranque())
            // La mayor hora vista solo avanza: se renueva (con una ancla nueva) como mucho cada hora, y nunca si el reloj parece atrasado.
            if (!sospechoso && ahora.isAfter(maximo.plus(Duration.ofHours(1)))) runCatching { escribir(datos, ahora) }
            LecturaDeDerecho.Valida(datos, sospechoso)
        } catch (e: Exception) {
            LecturaDeDerecho.Alterada("contenido")
        }
    }

    private fun leerMaximoVisto(): Instant? = try {
        val partido = analizar(archivo.readBytes()) ?: return null
        val m = Json.leer(String(partido.first, Charsets.UTF_8)) as? Map<*, *>
        (m?.get("maximoVisto") as? String)?.let { Instant.parse(it) }
    } catch (e: Exception) {
        null
    }

    private fun escribir(datos: DatosDeDerecho, maximoVisto: Instant) {
        carpeta.mkdirs()
        val ahora = tiempo.ahora()
        val mapa = linkedMapOf<String, Any?>(
            "v" to 1,
            "cuenta" to cuenta.huella,
            "compra" to datos.compra?.let { mapOf("compradaEn" to it.compradaEn.toString(), "reembolsada" to it.reembolsada) },
            "suscripcion" to datos.suscripcion?.let { mapOf("estado" to it.estado.name, "vigenteHasta" to it.vigenteHasta.toString()) },
            "ultimaConfirmacion" to datos.ultimaConfirmacion?.toString(),
            "sincronizacionPendiente" to datos.sincronizacionPendiente,
            "enRevision" to datos.enRevision,
            "ancla" to mapOf("instante" to ahora.toString(), "arranqueMs" to tiempo.relojDeArranqueMs(), "idArranque" to tiempo.idDeArranque()),
            "maximoVisto" to maxOf(maximoVisto, ahora).toString(),
        )
        val payload = Json.escribir(mapa).toByteArray(Charsets.UTF_8)
        val firma = firmador.firmar(payload)
        val bytes = Base64.getEncoder().encode(payload) + '.'.code.toByte() + Base64.getEncoder().encode(firma)
        val temporal = File(carpeta, archivo.name + ".tmp")
        temporal.writeBytes(bytes)
        if (!temporal.renameTo(archivo)) {
            archivo.delete()
            if (!temporal.renameTo(archivo)) throw IOException("No se pudo guardar el derecho")
        }
    }

    private fun analizar(contenido: ByteArray): Pair<ByteArray, ByteArray>? = try {
        val texto = String(contenido, Charsets.US_ASCII)
        val partes = texto.split('.')
        if (partes.size != 2) null else Base64.getDecoder().decode(partes[0]) to Base64.getDecoder().decode(partes[1])
    } catch (e: IllegalArgumentException) {
        null
    }
}
