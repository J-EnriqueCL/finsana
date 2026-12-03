package com.finsana.shared.infrastructure

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.springframework.aop.framework.ProxyFactory
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionManager
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.UnexpectedRollbackException
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.SimpleTransactionStatus
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Pruebas unitarias (sin Spring ni base de datos) de [TransaccionesSpring].
 *
 * Cada escenario se ejecuta DOS veces con un gestor falso que registra las llamadas y simula fallos: una con el
 * `TransactionInterceptor` real de spring-tx (la versión del proyecto) sobre un método `@Transactional`, que actúa de ORÁCULO,
 * y otra con [TransaccionesSpring]. Se exige el mismo registro de llamadas (incluida la ejecución del bloque), la misma
 * definición de transacción y el mismo desenlace (valor devuelto, o excepción lanzada y su relación con la original y con el
 * fallo del gestor). Además se comprueban explícitamente las propiedades clave.
 */
class TransaccionesSpringTest {

    // ------------------------------------------------------------------ gestor falso

    private class GestorFalso : PlatformTransactionManager {
        val llamadas = mutableListOf<String>()
        var definicion: TransactionDefinition? = null
        var falloAlIniciar: Throwable? = null
        var falloAlConfirmar: Throwable? = null
        var falloAlRevertir: Throwable? = null

        override fun getTransaction(definition: TransactionDefinition?): TransactionStatus {
            llamadas += "getTransaction"
            definicion = definition
            falloAlIniciar?.let { throw it }
            return SimpleTransactionStatus(true)
        }

        override fun commit(status: TransactionStatus) {
            llamadas += "commit"
            falloAlConfirmar?.let { throw it }
        }

        override fun rollback(status: TransactionStatus) {
            llamadas += "rollback"
            falloAlRevertir?.let { throw it }
        }
    }

    // ------------------------------------------------------------------ oráculo: @Transactional real

    interface Operaciones {
        @Throws(Throwable::class)
        fun escribir(bloque: () -> Any?): Any?

        @Throws(Throwable::class)
        fun leer(bloque: () -> Any?): Any?
    }

    class OperacionesAnotadas : Operaciones {
        @Transactional
        override fun escribir(bloque: () -> Any?): Any? = bloque()

        @Transactional(readOnly = true)
        override fun leer(bloque: () -> Any?): Any? = bloque()
    }

    private fun oraculo(gestor: PlatformTransactionManager): Operaciones {
        val fabrica = ProxyFactory(OperacionesAnotadas())
        fabrica.addAdvice(TransactionInterceptor(gestor as TransactionManager, AnnotationTransactionAttributeSource()))
        return fabrica.proxy as Operaciones
    }

    private val nombreEscritura = "${OperacionesAnotadas::class.java.name}.escribir"
    private val nombreLectura = "${OperacionesAnotadas::class.java.name}.leer"

    // ------------------------------------------------------------------ escenarios

    private class Escenario(
        val nombre: String,
        val soloLectura: Boolean,
        /** Fallo dentro del bloque (creado en cada ejecución); null = el bloque devuelve "ok". */
        val falloDelBloque: (() -> Throwable)?,
        val configurar: (GestorFalso) -> Unit = {},
    )

    private data class Desenlace(
        val llamadas: List<String>,
        val nombre: String?,
        val soloLectura: Boolean?,
        val propagacion: Int?,
        val aislamiento: Int?,
        val timeout: Int?,
        val valor: Any?,
        val claseLanzada: String?,
        val lanzadaEsLaOriginal: Boolean,
        val lanzadaEsElFalloDelGestor: Boolean,
        val excepcionDeAplicacionEsLaOriginal: Boolean?,
    )

    private fun ejecutar(e: Escenario, conOraculo: Boolean): Pair<Desenlace, Throwable?> {
        val gestor = GestorFalso().also(e.configurar)
        var original: Throwable? = null
        val bloque: () -> Any? = {
            gestor.llamadas += "bloque"
            e.falloDelBloque?.let { crear -> throw crear().also { original = it } }
            "ok"
        }
        val r = runCatching {
            if (conOraculo) {
                val o = oraculo(gestor)
                if (e.soloLectura) o.leer(bloque) else o.escribir(bloque)
            } else {
                val t = TransaccionesSpring(gestor)
                if (e.soloLectura) t.lectura(nombreLectura, bloque) else t.escritura(nombreEscritura, bloque)
            }
        }
        val lanzada = r.exceptionOrNull()
        val falloDelGestor = listOfNotNull(gestor.falloAlIniciar, gestor.falloAlConfirmar, gestor.falloAlRevertir)
        val d = gestor.definicion
        return Desenlace(
            llamadas = gestor.llamadas.toList(),
            nombre = d?.name,
            soloLectura = d?.isReadOnly,
            propagacion = d?.propagationBehavior,
            aislamiento = d?.isolationLevel,
            timeout = d?.timeout,
            valor = r.getOrNull(),
            claseLanzada = lanzada?.javaClass?.name,
            lanzadaEsLaOriginal = lanzada != null && lanzada === original,
            lanzadaEsElFalloDelGestor = lanzada != null && falloDelGestor.any { it === lanzada },
            excepcionDeAplicacionEsLaOriginal = (lanzada as? TransactionSystemException)?.let { it.applicationException != null && it.applicationException === original },
        ) to original
    }

    private fun tse() = TransactionSystemException("fallo del gestor simulado")

    private val escenarios = listOf(
        Escenario("retorno normal, escritura", false, null),
        Escenario("retorno normal, lectura", true, null),
        Escenario("RuntimeException en el bloque", false, { IllegalStateException("negocio") }),
        Escenario("Error en el bloque", false, { AssertionError("error") }),
        Escenario("IOException en el bloque, escritura", false, { IOException("comprobada") }),
        Escenario("IOException en el bloque, lectura", true, { IOException("comprobada") }),
        Escenario("fallo al iniciar la transacción", false, null) { it.falloAlIniciar = CannotCreateTransactionException("sin conexión") },
        Escenario("commit falla con TransactionSystemException tras retorno normal", false, null) { it.falloAlConfirmar = tse() },
        Escenario("commit falla con UnexpectedRollbackException tras retorno normal", false, null) { it.falloAlConfirmar = UnexpectedRollbackException("rollback-only") },
        Escenario("commit falla con Error tras retorno normal", false, null) { it.falloAlConfirmar = OutOfMemoryError("simulado") },
        Escenario("RuntimeException y el rollback falla con TransactionSystemException", false, { IllegalStateException("negocio") }) { it.falloAlRevertir = tse() },
        Escenario("RuntimeException y el rollback falla con otra RuntimeException", false, { IllegalStateException("negocio") }) { it.falloAlRevertir = IllegalArgumentException("rollback") },
        Escenario("Error y el rollback falla con TransactionSystemException", false, { AssertionError("error") }) { it.falloAlRevertir = tse() },
        Escenario("Error y el rollback falla con Error", false, { AssertionError("error") }) { it.falloAlRevertir = OutOfMemoryError("simulado") },
        Escenario("IOException y el commit falla con TransactionSystemException", false, { IOException("comprobada") }) { it.falloAlConfirmar = tse() },
        Escenario("IOException y el commit falla con UnexpectedRollbackException", false, { IOException("comprobada") }) { it.falloAlConfirmar = UnexpectedRollbackException("rollback-only") },
        Escenario("IOException y el commit falla con otra RuntimeException", false, { IOException("comprobada") }) { it.falloAlConfirmar = IllegalArgumentException("commit") },
    )

    @TestFactory
    fun `el adaptador se comporta igual que TransactionInterceptor en cada escenario`() = escenarios.map { e ->
        DynamicTest.dynamicTest(e.nombre) {
            val (esperado, _) = ejecutar(e, conOraculo = true)
            val (obtenido, _) = ejecutar(e, conOraculo = false)
            assertEquals(esperado, obtenido, "mismo registro de llamadas, definición y desenlace que @Transactional")
        }
    }

    // ------------------------------------------------------------------ propiedades explícitas

    @Test
    fun `definicion nueva por llamada con REQUIRED, aislamiento y timeout por defecto, nombre y readOnly`() {
        val g = GestorFalso()
        TransaccionesSpring(g).lectura("com.ejemplo.Servicio.leer") { "x" }
        val d = g.definicion!!
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRED, d.propagationBehavior)
        assertEquals(TransactionDefinition.ISOLATION_DEFAULT, d.isolationLevel)
        assertEquals(TransactionDefinition.TIMEOUT_DEFAULT, d.timeout)
        assertEquals("com.ejemplo.Servicio.leer", d.name)
        assertTrue(d.isReadOnly)
        val g2 = GestorFalso()
        TransaccionesSpring(g2).escritura("com.ejemplo.Servicio.escribir") { "x" }
        assertEquals(false, g2.definicion!!.isReadOnly)
        assertTrue(d !== g2.definicion, "cada llamada crea su propia definición")
    }

    @Test
    fun `un commit fallido tras retorno normal no provoca un segundo rollback`() {
        val g = GestorFalso().apply { falloAlConfirmar = tse() }
        val lanzada = runCatching { TransaccionesSpring(g).escritura("op") { "ok" } }.exceptionOrNull()
        assertSame(g.falloAlConfirmar, lanzada)
        assertEquals(listOf("getTransaction", "commit"), g.llamadas)
    }

    @Test
    fun `excepcion comprobada se confirma y se relanza la misma instancia sin envolver`() {
        val g = GestorFalso()
        val original = IOException("comprobada")
        val lanzada = runCatching { TransaccionesSpring(g).escritura<Any?>("op") { throw original } }.exceptionOrNull()
        assertSame(original, lanzada)
        assertEquals(listOf("getTransaction", "commit"), g.llamadas)
    }

    @Test
    fun `si el rollback falla con TransactionSystemException la original queda como excepcion de aplicacion`() {
        val g = GestorFalso().apply { falloAlRevertir = tse() }
        val original = IllegalStateException("negocio")
        val lanzada = runCatching { TransaccionesSpring(g).escritura<Any?>("op") { throw original } }.exceptionOrNull()
        val t = lanzada as TransactionSystemException
        assertSame(g.falloAlRevertir, t)
        assertSame(original, t.applicationException)
        assertSame(original, t.originalException)
        assertTrue(t.contains(IllegalStateException::class.java))
        assertEquals(listOf("getTransaction", "rollback"), g.llamadas)
    }

    @Test
    fun `si el commit tras una excepcion comprobada falla con TransactionSystemException la original queda adjunta y no hay rollback`() {
        val g = GestorFalso().apply { falloAlConfirmar = tse() }
        val original = IOException("comprobada")
        val t = runCatching { TransaccionesSpring(g).escritura<Any?>("op") { throw original } }.exceptionOrNull() as TransactionSystemException
        assertSame(original, t.applicationException)
        assertEquals(listOf("getTransaction", "commit"), g.llamadas)
    }

    @Test
    fun `si iniciar falla el bloque no se ejecuta ni se confirma ni se revierte`() {
        val fallo = CannotCreateTransactionException("sin conexión")
        val g = GestorFalso().apply { falloAlIniciar = fallo }
        var ejecutado = false
        val lanzada = runCatching { TransaccionesSpring(g).escritura("op") { ejecutado = true } }.exceptionOrNull()
        assertSame(fallo, lanzada)
        assertEquals(false, ejecutado)
        assertEquals(listOf("getTransaction"), g.llamadas)
    }
}
