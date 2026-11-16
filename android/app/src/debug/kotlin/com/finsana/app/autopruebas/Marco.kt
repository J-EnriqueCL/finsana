package com.finsana.app.autopruebas

import android.content.Context
import com.finsana.app.Composicion
import com.finsana.app.Servicios
import com.finsana.app.api.ControlAbierto
import com.finsana.app.datos.Almacen
import com.finsana.app.json.Json
import com.finsana.app.transporte.EjecutorDatos
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException

/**
 * Marco mínimo de autopruebas para el emulador (sin librerías de prueba). Cada caso usa una base TEMPORAL propia, con datos
 * ficticios, y la borra al terminar. Nunca toca `finsana.db`.
 */
class Entorno(val contexto: Context) {

    val reloj: Clock = Clock.fixed(Instant.parse("2026-11-03T19:00:00Z"), ZoneId.of("America/Mazatlan"))

    private val creadas = LinkedHashSet<String>()
    private val abiertas = ArrayList<Almacen>()

    /** El «sistema de archivos» compartido por todos los servicios de este entorno (como el almacenamiento de un mismo teléfono). */
    val archivos = MemoriaArchivos()

    /** Base nueva y vacía (con la migración inicial) y todo el cableado de la app encima. */
    fun nueva(nombre: String): Servicios {
        contexto.deleteDatabase(nombre)
        creadas += nombre
        return abrir(nombre)
    }

    /** Abre (o reabre) la base existente `nombre`: lo que haría la app tras cerrarse y volver a arrancar. */
    fun abrir(nombre: String, version: Int? = null): Servicios {
        creadas += nombre
        val almacen = if (version == null) Almacen(contexto, nombre, verificarHilo = EjecutorDatos::exigirHilo)
        else Almacen(contexto, nombre, version, EjecutorDatos::exigirHilo)
        abiertas += almacen
        return Servicios(almacen, reloj, "token-de-prueba", contexto.assets.open(Composicion.RUTA_FCL).use { it.readBytes() }, contexto, archivos, EjecutorDatos::exigirHilo, ControlAbierto)
    }

    fun limpiar() {
        abiertas.forEach { runCatching { it.close() } }
        abiertas.clear()
        creadas.forEach { contexto.deleteDatabase(it) }
        creadas.clear()
    }
}

class FalloDeAutoprueba(mensaje: String) : AssertionError(mensaje)

fun afirmar(condicion: Boolean, mensaje: () -> String) {
    if (!condicion) throw FalloDeAutoprueba(mensaje())
}

fun <T> igual(esperado: T, obtenido: T, mensaje: String) {
    if (esperado != obtenido) throw FalloDeAutoprueba("$mensaje: esperado <$esperado>, obtenido <$obtenido>")
}

inline fun <reified E : Throwable> lanza(mensaje: String, bloque: () -> Unit): E {
    try {
        bloque()
    } catch (e: Throwable) {
        if (e is E) return e
        throw FalloDeAutoprueba("$mensaje: se esperaba ${E::class.java.simpleName} y se obtuvo ${e.javaClass.name}: ${e.message}")
    }
    throw FalloDeAutoprueba("$mensaje: se esperaba ${E::class.java.simpleName} y no se lanzó nada")
}

/** Un caso. Por omisión corre EN el hilo de datos (como la app); [fueraDelHilo] es para probar justamente el hilo. */
class Caso(val nombre: String, val fueraDelHilo: Boolean, val cuerpo: (Entorno) -> Unit)

class Resultado(val nombre: String, val ok: Boolean, val detalle: String?, val milisegundos: Long)

class Suite(val titulo: String) {
    val casos = ArrayList<Caso>()

    fun caso(nombre: String, cuerpo: (Entorno) -> Unit) {
        casos += Caso(nombre, false, cuerpo)
    }

    fun casoFueraDelHilo(nombre: String, cuerpo: (Entorno) -> Unit) {
        casos += Caso(nombre, true, cuerpo)
    }
}

object Ejecutor {

    /** Ejecuta la suite desde un hilo que NO es el de datos; cada caso cambia al hilo de datos salvo que pida lo contrario. */
    fun ejecutar(contexto: Context, suites: List<Suite>): List<Resultado> {
        val resultados = ArrayList<Resultado>()
        for (suite in suites) for (caso in suite.casos) {
            val entorno = Entorno(contexto)
            val inicio = System.nanoTime()
            val error: Throwable? = try {
                if (caso.fueraDelHilo) {
                    caso.cuerpo(entorno)
                } else {
                    EjecutorDatos.hilo.submit(Callable { caso.cuerpo(entorno) }).get()
                }
                null
            } catch (e: ExecutionException) {
                e.cause ?: e
            } catch (e: Throwable) {
                e
            } finally {
                // La limpieza cierra bases: debe ocurrir en el hilo de datos para respetar el mismo protocolo.
                runCatching { EjecutorDatos.hilo.submit { entorno.limpiar() }.get() }
            }
            val ms = (System.nanoTime() - inicio) / 1_000_000
            val nombre = "${suite.titulo} / ${caso.nombre}"
            resultados += if (error == null) Resultado(nombre, true, null, ms)
            else Resultado(nombre, false, "${error.javaClass.simpleName}: ${error.message}\n" + error.stackTrace.take(6).joinToString("\n") { "    at $it" }, ms)
        }
        return resultados
    }

    fun informe(resultados: List<Resultado>): String = buildString {
        val fallos = resultados.count { !it.ok }
        appendLine("AUTOPRUEBAS: ${if (fallos == 0) "TODAS APROBADAS" else "HAY FALLOS"} (${resultados.size - fallos} de ${resultados.size} aprobadas, $fallos fallidas)")
        appendLine()
        resultados.forEach {
            appendLine("${if (it.ok) "OK   " else "FALLO"} ${it.nombre} (${it.milisegundos} ms)")
            if (!it.ok) appendLine("      ${it.detalle}")
        }
    }

    /** JSON compacto con el desenlace, por si se quiere procesar. */
    fun informeJson(resultados: List<Resultado>): String = Json.escribir(
        mapOf(
            "aprobadas" to resultados.count { it.ok },
            "fallidas" to resultados.count { !it.ok },
            "casos" to resultados.map { mapOf("nombre" to it.nombre, "ok" to it.ok, "detalle" to it.detalle) },
        ),
    )
}
