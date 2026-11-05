package com.finsana.finanzas.domain

import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import com.finsana.shared.domain.Transacciones
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant

/**
 * Gestión mínima de deudas. Las deudas se desactivan (`activa = false`), no se borran: pueden tener pagos.
 *
 * El saldo se actualiza solo con [actualizarSaldo], una operación explícita y separada de los pagos:
 * registrar un `PAGO_DEUDA` NO modifica el saldo, porque un pago mezcla capital, intereses y comisiones
 * que el MVP no distingue. El usuario actualiza el saldo con el valor que le informa su acreedor.
 */
class DeudaService(private val deudas: DeudaRepositorio, private val reloj: Clock, private val transacciones: Transacciones) {

    fun crear(usuarioId: Long, datos: DatosDeuda): Deuda = transacciones.escritura("$OPERACION.crear") {
        deudas.crear(usuarioId, datos, ahora())
    }

    fun listar(usuarioId: Long, activa: Boolean? = null): List<Deuda> = transacciones.lectura("$OPERACION.listar") {
        deudas.listar(usuarioId, activa)
    }

    fun obtener(usuarioId: Long, deudaId: Long): Deuda = transacciones.lectura("$OPERACION.obtener") {
        deudas.buscar(usuarioId, deudaId) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun editar(usuarioId: Long, deudaId: Long, edicion: EdicionDeuda): Deuda = transacciones.escritura("$OPERACION.editar") {
        deudas.editar(usuarioId, deudaId, edicion, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun actualizarSaldo(usuarioId: Long, deudaId: Long, nuevoSaldo: BigDecimal): Unit = transacciones.escritura("$OPERACION.actualizarSaldo") {
        Validaciones.importe("saldo", nuevoSaldo)
        if (!deudas.actualizarSaldo(usuarioId, deudaId, nuevoSaldo, ahora())) {
            throw RecursoNoEncontradoException(RECURSO)
        }
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Deuda"

        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        val OPERACION: String = DeudaService::class.java.name
    }
}

/**
 * Gestión mínima de activos y marca de reserva de emergencia.
 *
 * **Limitación del MVP:** la marca aplica al valor completo del activo y solo a activos `LIQUIDO`. Si un
 * saldo está reservado solo en parte, se registran dos activos no superpuestos. La reserva es parte de
 * los activos totales, nunca un activo adicional.
 *
 * El tipo de un activo es inmutable una vez creado.
 */
class ActivoService(private val activos: ActivoRepositorio, private val reloj: Clock, private val transacciones: Transacciones) {

    fun crear(usuarioId: Long, datos: DatosActivo): Activo = transacciones.escritura("$OPERACION.crear") {
        activos.crear(usuarioId, datos, ahora())
    }

    fun listar(usuarioId: Long): List<Activo> = transacciones.lectura("$OPERACION.listar") {
        activos.listar(usuarioId)
    }

    fun obtener(usuarioId: Long, activoId: Long): Activo = transacciones.lectura("$OPERACION.obtener") {
        activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun editar(usuarioId: Long, activoId: Long, edicion: EdicionActivo): Activo = transacciones.escritura("$OPERACION.editar") {
        activos.editar(usuarioId, activoId, edicion, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun eliminar(usuarioId: Long, activoId: Long): Unit = transacciones.escritura("$OPERACION.eliminar") {
        if (!activos.eliminar(usuarioId, activoId)) throw RecursoNoEncontradoException(RECURSO)
    }

    fun definirReservaEmergencia(usuarioId: Long, activoId: Long, esReserva: Boolean): Activo =
        transacciones.escritura("$OPERACION.definirReservaEmergencia") {
            val activo = activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)
            if (esReserva && activo.tipo != TipoActivo.LIQUIDO) {
                throw ReglaNegocioException("RESERVA_NO_LIQUIDA", "Solo un activo líquido puede ser reserva de emergencia")
            }
            if (!activos.definirReservaEmergencia(usuarioId, activoId, esReserva, ahora())) {
                throw RecursoNoEncontradoException(RECURSO)
            }
            activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)
        }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Activo"

        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        val OPERACION: String = ActivoService::class.java.name
    }
}

/** Gestión mínima de otros pasivos (distintos de las deudas con cuota). */
class PasivoService(private val pasivos: PasivoRepositorio, private val reloj: Clock, private val transacciones: Transacciones) {

    fun crear(usuarioId: Long, datos: DatosPasivo): Pasivo = transacciones.escritura("$OPERACION.crear") {
        pasivos.crear(usuarioId, datos, ahora())
    }

    fun listar(usuarioId: Long): List<Pasivo> = transacciones.lectura("$OPERACION.listar") {
        pasivos.listar(usuarioId)
    }

    fun obtener(usuarioId: Long, pasivoId: Long): Pasivo = transacciones.lectura("$OPERACION.obtener") {
        pasivos.buscar(usuarioId, pasivoId) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun editar(usuarioId: Long, pasivoId: Long, datos: DatosPasivo): Pasivo = transacciones.escritura("$OPERACION.editar") {
        pasivos.editar(usuarioId, pasivoId, datos, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    fun eliminar(usuarioId: Long, pasivoId: Long): Unit = transacciones.escritura("$OPERACION.eliminar") {
        if (!pasivos.eliminar(usuarioId, pasivoId)) throw RecursoNoEncontradoException(RECURSO)
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Pasivo"

        /** Prefijo de los nombres de transacción: el mismo que asignaba `@Transactional` (`clase.método`). */
        val OPERACION: String = PasivoService::class.java.name
    }
}
