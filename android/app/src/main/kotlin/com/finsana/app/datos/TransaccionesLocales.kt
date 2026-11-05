package com.finsana.app.datos

import com.finsana.shared.domain.Transacciones

/**
 * Lo mínimo que necesita [TransaccionesLocales] de un motor transaccional. Separarlo permite probar la POLÍTICA (unirse, revertir,
 * marcar rollback-only, modo de solo lectura) en la JVM con un motor falso, y el motor real (SQLite) en el emulador.
 */
interface ConexionTransaccional {
    /** Abre la transacción exterior. En modo de solo lectura, cualquier escritura debe fallar con una excepción no comprobada. */
    fun comenzar(soloLectura: Boolean)

    fun confirmar()

    fun revertir()
}

/** Una operación unida a una transacción se completó, pero otra operación unida falló: la transacción ya no puede confirmarse. */
class TransaccionRevertidaException(operacion: String) :
    RuntimeException("La transacción de '$operacion' se revirtió porque una operación unida a ella falló")

/**
 * Implementación del puerto [Transacciones] para el almacenamiento local, con el contrato documentado en el puerto:
 *
 * - **Sin transacción en curso**: se abre una (en modo de escritura o de solo lectura) y se confirma al terminar el bloque.
 * - **Con transacción en curso**: el bloque se UNE a ella: no abre otra, no confirma por su cuenta y su modo no cambia el de la
 *   transacción en curso (una lectura unida a una escritura puede leer lo escrito; una escritura unida a una lectura NO escribe).
 * - **RuntimeException o Error**: se revierte. Si se estaba unido, la transacción exterior queda marcada para revertirse AUNQUE
 *   quien la abrió capture la excepción: al terminar, se revierte y se lanza [TransaccionRevertidaException]
 *   (equivalente a `UnexpectedRollbackException` de Spring). Nunca se confirma una transacción marcada.
 * - **Excepción comprobada**: se confirma (si la transacción no está marcada) y se relanza la MISMA instancia.
 * - **Escritura dentro de lectura**: falla SIEMPRE y de forma uniforme (la lectura es de solo lectura en el motor), sin modificar
 *   nada. No se replica H5 del backend (un UPDATE de una entidad cargada que se descartaba en silencio).
 * - Sin aislamiento configurable ni tiempo límite: la exclusión entre operaciones la dan el hilo único de datos
 *   ([verificarHilo]) y las transacciones inmediatas del motor, no bloqueos por fila.
 *
 * No es segura entre hilos y no lo necesita: [verificarHilo] falla de inmediato si se usa desde un hilo que no sea el de datos.
 * Si falla al confirmar o al revertir, el estado interno se restablece y la excepción se propaga (una confirmación fallida en
 * SQLite deja la transacción sin efecto; ese fallo es del medio físico y no se oculta).
 */
class TransaccionesLocales(
    private val conexion: ConexionTransaccional,
    private val verificarHilo: () -> Unit = {},
) : Transacciones {

    private var profundidad = 0
    private var soloRevertir = false

    override fun <T> escritura(operacion: String, bloque: () -> T): T = ejecutar(operacion, soloLectura = false, bloque)

    override fun <T> lectura(operacion: String, bloque: () -> T): T = ejecutar(operacion, soloLectura = true, bloque)

    /** `true` si hay una transacción en curso (útil para pruebas y para respaldos que no deben anidarse). */
    val enCurso: Boolean get() = profundidad > 0

    private fun <T> ejecutar(operacion: String, soloLectura: Boolean, bloque: () -> T): T {
        verificarHilo()
        return if (profundidad > 0) unida(bloque) else exterior(operacion, soloLectura, bloque)
    }

    private fun <T> unida(bloque: () -> T): T {
        profundidad++
        try {
            return bloque()
        } catch (e: Throwable) {
            if (esNoComprobada(e)) soloRevertir = true
            throw e
        } finally {
            profundidad--
        }
    }

    private fun <T> exterior(operacion: String, soloLectura: Boolean, bloque: () -> T): T {
        conexion.comenzar(soloLectura)
        profundidad = 1
        soloRevertir = false
        val resultado: T
        try {
            resultado = bloque()
        } catch (e: Throwable) {
            // No comprobada => revertir. Comprobada => confirmar, salvo que una operación unida ya haya marcado la transacción.
            val revertir = esNoComprobada(e) || soloRevertir
            try {
                if (revertir) conexion.revertir() else conexion.confirmar()
            } catch (fallo: Throwable) {
                e.addSuppressed(fallo)
            } finally {
                restablecer()
            }
            throw e
        }
        if (soloRevertir) {
            try {
                conexion.revertir()
            } finally {
                restablecer()
            }
            throw TransaccionRevertidaException(operacion)
        }
        try {
            conexion.confirmar()
        } finally {
            restablecer()
        }
        return resultado
    }

    private fun restablecer() {
        profundidad = 0
        soloRevertir = false
    }

    private fun esNoComprobada(e: Throwable) = e is RuntimeException || e is Error
}
