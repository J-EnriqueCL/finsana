package com.finsana.shared.infrastructure

import com.finsana.shared.domain.Transacciones
import org.slf4j.LoggerFactory
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.DefaultTransactionDefinition

/**
 * Implementación de [Transacciones] con el `PlatformTransactionManager` de Spring.
 *
 * Reproduce la demarcación estándar de `TransactionAspectSupport.invokeWithinTransaction` (spring-tx 6.2.19, la versión del
 * proyecto) para un `@Transactional` sin atributos más que `readOnly`, tal y como se usaba:
 * - Definición NUEVA en cada llamada (`PROPAGATION_REQUIRED`, `ISOLATION_DEFAULT`, `TIMEOUT_DEFAULT`, `readOnly` y el nombre
 *   de la operación, que equivale a la identificación del método): no hay estado compartido entre llamadas concurrentes.
 * - Inicio: `getTransaction`. Si falla, la excepción se propaga y el bloque no se ejecuta.
 * - Retorno normal: `commit`. Si el commit falla, se propaga esa excepción y NO se intenta otro rollback (el gestor ya lo
 *   gestiona según `rollbackOnCommitFailure`).
 * - Excepción del bloque (`completeTransactionAfterThrowing`): `RuntimeException` o `Error` → `rollback`; cualquier otra →
 *   `commit` (regla de `DefaultTransactionAttribute.rollbackOn`). Si ese rollback o commit falla con
 *   `TransactionSystemException`, se le adjunta la excepción original con `initApplicationException` y se lanza la de Spring;
 *   si falla con otra `RuntimeException`/`Error`, se lanza esa y la original solo se registra en el log, igual que Spring.
 *   Si no falla, se relanza la MISMA instancia original, sin envolver.
 *
 * Diferencias conocidas respecto al interceptor, que no afectan a los servicios que lo usan: no expone
 * `TransactionAspectSupport.currentTransactionStatus()` (no se usa en el proyecto) y no trata valores `Future`/Vavr
 * devueltos (ningún servicio los devuelve).
 */
class TransaccionesSpring(private val gestor: PlatformTransactionManager) : Transacciones {

    override fun <T> escritura(operacion: String, bloque: () -> T): T = ejecutar(operacion, soloLectura = false, bloque)

    override fun <T> lectura(operacion: String, bloque: () -> T): T = ejecutar(operacion, soloLectura = true, bloque)

    private fun <T> ejecutar(operacion: String, soloLectura: Boolean, bloque: () -> T): T {
        val definicion = DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED).apply {
            setName(operacion)
            isReadOnly = soloLectura
        }
        val estado = gestor.getTransaction(definicion)
        val resultado = try {
            bloque()
        } catch (original: Throwable) {
            completarTrasExcepcion(operacion, estado, original)
            throw original
        }
        gestor.commit(estado)
        return resultado
    }

    private fun completarTrasExcepcion(operacion: String, estado: TransactionStatus, original: Throwable) {
        if (original is RuntimeException || original is Error) {
            try {
                gestor.rollback(estado)
            } catch (fallo: TransactionSystemException) {
                log.error("Application exception overridden by rollback exception [{}]", operacion, original)
                fallo.initApplicationException(original)
                throw fallo
            } catch (fallo: RuntimeException) {
                log.error("Application exception overridden by rollback exception [{}]", operacion, original)
                throw fallo
            } catch (fallo: Error) {
                log.error("Application exception overridden by rollback exception [{}]", operacion, original)
                throw fallo
            }
        } else {
            // No se revierte por esta excepción; el gestor revierte igualmente si la transacción quedó marcada rollback-only.
            try {
                gestor.commit(estado)
            } catch (fallo: TransactionSystemException) {
                log.error("Application exception overridden by commit exception [{}]", operacion, original)
                fallo.initApplicationException(original)
                throw fallo
            } catch (fallo: RuntimeException) {
                log.error("Application exception overridden by commit exception [{}]", operacion, original)
                throw fallo
            } catch (fallo: Error) {
                log.error("Application exception overridden by commit exception [{}]", operacion, original)
                throw fallo
            }
        }
    }

    private companion object {
        private val log = LoggerFactory.getLogger(TransaccionesSpring::class.java)
    }
}
