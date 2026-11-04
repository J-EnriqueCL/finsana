package com.finsana.finanzas.domain

import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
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
@Service
class DeudaService(private val deudas: DeudaRepositorio, private val reloj: Clock) {

    @Transactional
    fun crear(usuarioId: Long, datos: DatosDeuda): Deuda = deudas.crear(usuarioId, datos, ahora())

    @Transactional(readOnly = true)
    fun listar(usuarioId: Long, activa: Boolean? = null): List<Deuda> = deudas.listar(usuarioId, activa)

    @Transactional(readOnly = true)
    fun obtener(usuarioId: Long, deudaId: Long): Deuda =
        deudas.buscar(usuarioId, deudaId) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun editar(usuarioId: Long, deudaId: Long, edicion: EdicionDeuda): Deuda =
        deudas.editar(usuarioId, deudaId, edicion, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun actualizarSaldo(usuarioId: Long, deudaId: Long, nuevoSaldo: BigDecimal) {
        Validaciones.importe("saldo", nuevoSaldo)
        if (!deudas.actualizarSaldo(usuarioId, deudaId, nuevoSaldo, ahora())) {
            throw RecursoNoEncontradoException(RECURSO)
        }
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Deuda"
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
@Service
class ActivoService(private val activos: ActivoRepositorio, private val reloj: Clock) {

    @Transactional
    fun crear(usuarioId: Long, datos: DatosActivo): Activo = activos.crear(usuarioId, datos, ahora())

    @Transactional(readOnly = true)
    fun listar(usuarioId: Long): List<Activo> = activos.listar(usuarioId)

    @Transactional(readOnly = true)
    fun obtener(usuarioId: Long, activoId: Long): Activo =
        activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun editar(usuarioId: Long, activoId: Long, edicion: EdicionActivo): Activo =
        activos.editar(usuarioId, activoId, edicion, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun eliminar(usuarioId: Long, activoId: Long) {
        if (!activos.eliminar(usuarioId, activoId)) throw RecursoNoEncontradoException(RECURSO)
    }

    @Transactional
    fun definirReservaEmergencia(usuarioId: Long, activoId: Long, esReserva: Boolean): Activo {
        val activo = activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)
        if (esReserva && activo.tipo != TipoActivo.LIQUIDO) {
            throw ReglaNegocioException("RESERVA_NO_LIQUIDA", "Solo un activo líquido puede ser reserva de emergencia")
        }
        if (!activos.definirReservaEmergencia(usuarioId, activoId, esReserva, ahora())) {
            throw RecursoNoEncontradoException(RECURSO)
        }
        return activos.buscar(usuarioId, activoId) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Activo"
    }
}

/** Gestión mínima de otros pasivos (distintos de las deudas con cuota). */
@Service
class PasivoService(private val pasivos: PasivoRepositorio, private val reloj: Clock) {

    @Transactional
    fun crear(usuarioId: Long, datos: DatosPasivo): Pasivo = pasivos.crear(usuarioId, datos, ahora())

    @Transactional(readOnly = true)
    fun listar(usuarioId: Long): List<Pasivo> = pasivos.listar(usuarioId)

    @Transactional(readOnly = true)
    fun obtener(usuarioId: Long, pasivoId: Long): Pasivo =
        pasivos.buscar(usuarioId, pasivoId) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun editar(usuarioId: Long, pasivoId: Long, datos: DatosPasivo): Pasivo =
        pasivos.editar(usuarioId, pasivoId, datos, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun eliminar(usuarioId: Long, pasivoId: Long) {
        if (!pasivos.eliminar(usuarioId, pasivoId)) throw RecursoNoEncontradoException(RECURSO)
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private companion object {
        const val RECURSO = "Pasivo"
    }
}
