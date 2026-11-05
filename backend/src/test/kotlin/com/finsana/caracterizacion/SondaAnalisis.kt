package com.finsana.caracterizacion

import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.NuevoAnalisis
import com.finsana.finanzas.domain.Pagina
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.jdbc.core.JdbcTemplate
import java.time.YearMonth
import javax.sql.DataSource

/**
 * Sonda de SOLO OBSERVACIÓN para la caracterización del grupo G4 (`AnalisisService`). Envuelve únicamente
 * `AnalisisRepositorio` con [SondaTransaccional.Observador] (observaciones, finalizaciones y fallos inyectados). Se usa junto
 * con [SondaPeriodoMovimientoConfig], que ya envuelve los puertos de periodos, saldos y movimientos, registra los meses
 * bloqueados y las entradas en el gestor de transacciones. No abre, no une ni modifica transacciones.
 *
 * [trasOperacion] se ejecuta tras la operación real del puerto, todavía dentro de la transacción del llamador.
 */
object SondaAnalisis {

    /** (operación) */
    @Volatile var trasOperacion: ((String) -> Unit)? = null

    fun reiniciar() {
        trasOperacion = null
    }

    private fun <T> envolver(o: SondaTransaccional.Observador, operacion: String, delegada: () -> T): T =
        o.envolver("analisis", operacion) {
            val resultado = delegada()
            trasOperacion?.invoke(operacion)
            resultado
        }

    class SondaRepositorio(private val r: AnalisisRepositorio, private val o: SondaTransaccional.Observador) : AnalisisRepositorio {
        override fun guardar(usuarioId: Long, analisis: NuevoAnalisis): AnalisisFinanciero = envolver(o, "guardar") { r.guardar(usuarioId, analisis) }
        override fun buscar(usuarioId: Long, id: Long): AnalisisFinanciero? = envolver(o, "buscar") { r.buscar(usuarioId, id) }
        override fun listar(usuarioId: Long, mes: YearMonth, pagina: Int, tamano: Int): Pagina<AnalisisFinanciero> =
            envolver(o, "listar") { r.listar(usuarioId, mes, pagina, tamano) }
    }
}

/** Activa la sonda de G4 solo en el contexto de la prueba que la importa (BeanPostProcessor no `Ordered`, como las anteriores). */
@TestConfiguration
class SondaAnalisisConfig {
    companion object {
        @JvmStatic
        @Bean
        fun sondaPuertoAnalisis(jdbc: ObjectProvider<JdbcTemplate>, dataSource: ObjectProvider<DataSource>): BeanPostProcessor =
            object : BeanPostProcessor {
                private val observador by lazy { SondaTransaccional.Observador(jdbc, dataSource) }

                override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
                    is AnalisisRepositorio -> SondaAnalisis.SondaRepositorio(bean, observador)
                    else -> bean
                }
            }
    }
}
