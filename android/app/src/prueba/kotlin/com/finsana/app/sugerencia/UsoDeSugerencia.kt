package com.finsana.app.sugerencia

import com.finsana.app.api.CuerpoInvalido
import com.finsana.app.api.DetalleError
import com.finsana.app.api.LectorCuerpo
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.datos.Almacen

/*
 * Alcance D (docs/propuesta-alcance-d.md, P3 opción A), SOLO variante `prueba`: contadores en el teléfono de cuántos movimientos nuevos con concepto hubo,
 * en cuántos se mostró una sugerencia de categoría y cuántas veces se guardó el movimiento con esa categoría. Solo números: aquí no entra ningún texto.
 */

data class Contadores(val conConcepto: Long, val mostradas: Long, val aceptadas: Long) {
    companion object {
        val CERO = Contadores(0, 0, 0)
    }
}

interface UsoDeSugerenciaRepositorio {
    fun leer(usuarioId: Long): Contadores

    /** Suma UN movimiento nuevo con concepto. [aceptada] exige [mostrada]. */
    fun sumar(usuarioId: Long, mostrada: Boolean, aceptada: Boolean)
}

class UsoDeSugerenciaSqlite(private val almacen: Almacen) : UsoDeSugerenciaRepositorio {

    override fun leer(usuarioId: Long): Contadores =
        almacen.consultar("SELECT con_concepto, mostradas, aceptadas FROM uso_sugerencia WHERE usuario_id = ?", usuarioId.toString()) {
            Contadores(it.getLong(0), it.getLong(1), it.getLong(2))
        }.firstOrNull() ?: Contadores.CERO

    override fun sumar(usuarioId: Long, mostrada: Boolean, aceptada: Boolean) {
        val m = if (mostrada) 1L else 0L
        val a = if (aceptada) 1L else 0L
        val bd = almacen.bd
        bd.beginTransactionNonExclusive()
        try {
            bd.execSQL("INSERT OR IGNORE INTO uso_sugerencia (usuario_id, con_concepto, mostradas, aceptadas) VALUES (?, 0, 0, 0)", arrayOf<Any?>(usuarioId))
            bd.execSQL(
                "UPDATE uso_sugerencia SET con_concepto = con_concepto + 1, mostradas = mostradas + ?, aceptadas = aceptadas + ? WHERE usuario_id = ?",
                arrayOf<Any?>(m, a, usuarioId),
            )
            bd.setTransactionSuccessful()
        } finally {
            bd.endTransaction()
        }
    }
}

private fun json(c: Contadores): Map<String, Any?> = mapOf("conConcepto" to c.conConcepto, "mostradas" to c.mostradas, "aceptadas" to c.aceptadas)

/** Las rutas del puente (bajo `/api/v1`), en el mismo orden que `ControlRestrictivoPrueba.RUTAS_DE_SUGERENCIA`. El propietario sale de `UsuarioLocal`. */
fun rutasDeSugerencia(repositorio: UsoDeSugerenciaRepositorio): List<Ruta> = listOf(
    Ruta("GET", "/sugerencias/uso") { Respuesta.ok(json(repositorio.leer(UsuarioLocal.ID))) },
    Ruta("POST", "/sugerencias/uso") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("mostrada", "aceptada"))
        val mostrada = l.booleano("mostrada")
        val aceptada = l.booleano("aceptada")
        l.cerrar()
        if (aceptada!! && !mostrada!!) {
            throw CuerpoInvalido("El cuerpo de la solicitud no es válido", listOf(DetalleError("aceptada", "no puede aceptarse una sugerencia que no se mostró")))
        }
        repositorio.sumar(UsuarioLocal.ID, mostrada!!, aceptada)
        Respuesta.sinContenido()
    },
)
