package com.finsana.caracterizacion

import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.TotalMovimientos
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.sql.DataSource

/**
 * Sonda de SOLO OBSERVACIÓN para la caracterización del grupo G2 (fase 2). Reutiliza [SondaTransaccional.Observador]
 * (mismas observaciones, finalizaciones y fallos inyectados) y envuelve los puertos que usan `ResumenPeriodoService` y
 * `GastoReferenciaService`: `MovimientoRepositorio` y `PeriodoRepositorio`. No abre, no une ni modifica transacciones.
 *
 * `PeriodoRepositorio` también lo envuelve `GanchosPruebasConfig`; los dos envoltorios se encadenan sin alterarse.
 */
object SondaConsultaPeriodo {

    class SondaMovimiento(private val m: MovimientoRepositorio, private val o: SondaTransaccional.Observador) : MovimientoRepositorio {
        override fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento =
            o.envolver("movimiento", "guardar") { m.guardar(usuarioId, datos, ahora) }
        override fun buscar(usuarioId: Long, id: Long): Movimiento? = o.envolver("movimiento", "buscar") { m.buscar(usuarioId, id) }
        override fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento? =
            o.envolver("movimiento", "reemplazar") { m.reemplazar(usuarioId, id, datos, ahora) }
        override fun eliminar(usuarioId: Long, id: Long): Boolean = o.envolver("movimiento", "eliminar") { m.eliminar(usuarioId, id) }
        override fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento> =
            o.envolver("movimiento", "listar") { m.listar(usuarioId, filtro, pagina, tamano) }
        override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> =
            o.envolver("movimiento", "totales") { m.totales(usuarioId, desde, hastaExclusivo) }
        override fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos> =
            o.envolver("movimiento", "totalesFiltrados") { m.totalesFiltrados(usuarioId, filtro) }
    }

    class SondaPeriodo(private val p: PeriodoRepositorio, private val o: SondaTransaccional.Observador) : PeriodoRepositorio {
        override fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo =
            o.envolver("periodo", "obtenerOCrearBloqueado") { p.obtenerOCrearBloqueado(usuarioId, mes, ahora) }
        override fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo? = o.envolver("periodo", "buscarBloqueado") { p.buscarBloqueado(usuarioId, mes) }
        override fun buscar(usuarioId: Long, mes: YearMonth): Periodo? = o.envolver("periodo", "buscar") { p.buscar(usuarioId, mes) }
        override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> =
            o.envolver("periodo", "estados") { p.estados(usuarioId, meses) }
        override fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo =
            o.envolver("periodo", "guardarEstado") { p.guardarEstado(periodo, estado, cerradoEn, ahora) }
    }
}

/** Activa la sonda de G2 solo en el contexto de la prueba que la importa (BeanPostProcessor no `Ordered`, como la de patrimonio). */
@TestConfiguration
class SondaConsultaPeriodoConfig {
    companion object {
        @JvmStatic
        @Bean
        fun sondaPuertosConsultaPeriodo(jdbc: ObjectProvider<JdbcTemplate>, dataSource: ObjectProvider<DataSource>): BeanPostProcessor =
            object : BeanPostProcessor {
                private val observador by lazy { SondaTransaccional.Observador(jdbc, dataSource) }

                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
                    is MovimientoRepositorio -> SondaConsultaPeriodo.SondaMovimiento(bean, observador)
                    is PeriodoRepositorio -> SondaConsultaPeriodo.SondaPeriodo(bean, observador)
                    else -> bean
                }
            }
    }
}
