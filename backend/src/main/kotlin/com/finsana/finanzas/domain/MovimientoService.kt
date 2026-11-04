package com.finsana.finanzas.domain

import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/**
 * Alta, consulta, edición y baja de movimientos del usuario.
 *
 * - "Hoy" sale del [Clock] de negocio; no se acepta ninguna fecha posterior, sin tolerancia.
 * - Un movimiento solo puede crearse, editarse o borrarse en un periodo ABIERTO. Para garantizarlo sin
 *   carreras, cada escritura bloquea la cabecera del mes dentro de su transacción; el cierre bloquea la
 *   misma fila, así que un cierre y una escritura concurrentes se serializan.
 * - Un movimiento ajeno y uno inexistente son indistinguibles ([RecursoNoEncontradoException]).
 */
@Service
class MovimientoService(
    private val movimientos: MovimientoRepositorio,
    private val periodos: PeriodoRepositorio,
    private val deudas: DeudaRepositorio,
    private val reloj: Clock,
) {

    @Transactional
    fun crear(usuarioId: Long, datos: DatosMovimiento): Movimiento {
        validarFecha(datos.fecha)
        verificarDeudaPropia(usuarioId, datos)
        exigirPeriodoAbierto(usuarioId, YearMonth.from(datos.fecha))
        return movimientos.guardar(usuarioId, datos, ahora())
    }

    @Transactional(readOnly = true)
    fun obtener(usuarioId: Long, id: Long): Movimiento =
        movimientos.buscar(usuarioId, id) ?: throw RecursoNoEncontradoException(RECURSO)

    @Transactional
    fun actualizar(usuarioId: Long, id: Long, datos: DatosMovimiento): Movimiento {
        validarFecha(datos.fecha)
        verificarDeudaPropia(usuarioId, datos)
        val actual = movimientos.buscar(usuarioId, id) ?: throw RecursoNoEncontradoException(RECURSO)
        // Mes de origen y de destino deben estar abiertos. Se bloquean en orden cronológico para evitar
        // bloqueos cruzados entre dos ediciones simultáneas.
        listOf(YearMonth.from(actual.datos.fecha), YearMonth.from(datos.fecha))
            .distinct().sorted()
            .forEach { exigirPeriodoAbierto(usuarioId, it) }
        return movimientos.reemplazar(usuarioId, id, datos, ahora()) ?: throw RecursoNoEncontradoException(RECURSO)
    }

    @Transactional
    fun eliminar(usuarioId: Long, id: Long) {
        val actual = movimientos.buscar(usuarioId, id) ?: throw RecursoNoEncontradoException(RECURSO)
        exigirPeriodoAbierto(usuarioId, YearMonth.from(actual.datos.fecha))
        if (!movimientos.eliminar(usuarioId, id)) throw RecursoNoEncontradoException(RECURSO)
    }

    @Transactional(readOnly = true)
    fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int = 0, tamano: Int = TAMANO_POR_DEFECTO): Pagina<Movimiento> {
        if (pagina < 0 || tamano !in 1..TAMANO_MAXIMO) {
            throw ReglaNegocioException("PAGINACION_INVALIDA", "pagina >= 0 y tamano entre 1 y $TAMANO_MAXIMO")
        }
        return movimientos.listar(usuarioId, filtro, pagina, tamano)
    }

    /**
     * Página de movimientos junto con el resumen de TODO el conjunto filtrado (no solo de la página).
     * Ambas lecturas ocurren en la misma transacción.
     */
    @Transactional(readOnly = true)
    fun consultar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int = 0, tamano: Int = TAMANO_POR_DEFECTO): ConsultaMovimientos {
        val pag = listar(usuarioId, filtro, pagina, tamano)
        val totales = movimientos.totalesFiltrados(usuarioId, filtro)
        fun suma(tipo: TipoMovimiento): BigDecimal =
            totales.filter { it.tipo == tipo }.fold(BigDecimal.ZERO) { acumulado, t -> acumulado + t.total }
        return ConsultaMovimientos(
            pagina = pag,
            resumen = ResumenFiltrado(
                ingresosNetos = suma(TipoMovimiento.INGRESO),
                gastosConsumo = suma(TipoMovimiento.GASTO),
                pagosDeudaReales = suma(TipoMovimiento.PAGO_DEUDA),
                cantidad = totales.sumOf { it.cantidad },
            ),
        )
    }

    private fun ahora(): Instant = Instant.now(reloj)

    private fun validarFecha(fecha: LocalDate) {
        val hoy = LocalDate.now(reloj)
        if (fecha.isAfter(hoy)) {
            throw ReglaNegocioException("FECHA_FUTURA", "La fecha $fecha es posterior a hoy ($hoy); solo se registran movimientos ya ocurridos")
        }
        if (fecha.isBefore(FECHA_MINIMA)) {
            throw ReglaNegocioException("FECHA_INVALIDA", "La fecha no puede ser anterior a $FECHA_MINIMA")
        }
    }

    private fun verificarDeudaPropia(usuarioId: Long, datos: DatosMovimiento) {
        datos.deudaId?.let { deudas.buscar(usuarioId, it) ?: throw RecursoNoEncontradoException("Deuda") }
    }

    private fun exigirPeriodoAbierto(usuarioId: Long, mes: YearMonth) {
        val periodo = periodos.obtenerOCrearBloqueado(usuarioId, mes, ahora())
        if (periodo.estado == EstadoPeriodo.CERRADO) {
            throw ConflictoException(
                "PERIODO_CERRADO",
                "El periodo $mes está cerrado; reábrelo para modificar sus movimientos",
            )
        }
    }

    companion object {
        private const val RECURSO = "Movimiento"
        const val TAMANO_POR_DEFECTO = 20
        const val TAMANO_MAXIMO = 100
        val FECHA_MINIMA: LocalDate = LocalDate.of(2000, 1, 1)
    }
}
