package com.finsana

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.difuso.domain.ResultadoDifuso
import com.finsana.finanzas.domain.EntradasRecomendacion
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.GeneradorRecomendaciones
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.Recomendacion
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import java.time.YearMonth

/**
 * Ganchos SOLO DE PRUEBA para provocar, de forma determinista, situaciones difíciles de producir con tiempos reales:
 * pausar un análisis justo después de tomar sus bloqueos, hacer fallar al motor o producir recomendaciones
 * defectuosas. Por defecto no hacen nada. Cada prueba que los use debe llamar a [reiniciar] al terminar.
 */
object GanchosPruebas {
    /** Se ejecuta DENTRO del análisis, tras tomar los bloqueos y antes de leer los estados de los meses anteriores. */
    @Volatile var antesDeEstados: (() -> Unit)? = null

    /** Sustituye a las recomendaciones reales. */
    @Volatile var generador: ((EntradasRecomendacion) -> List<Recomendacion>)? = null

    /** Hace que el motor lance un fallo técnico. */
    @Volatile var fallaMotor: Boolean = false

    fun reiniciar() {
        antesDeEstados = null
        generador = null
        fallaMotor = false
    }
}

class DecoradorPeriodoRepositorio(private val delegado: PeriodoRepositorio) : PeriodoRepositorio by delegado {
    override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> {
        GanchosPruebas.antesDeEstados?.invoke()
        return delegado.estados(usuarioId, meses)
    }
}

class DecoradorGenerador(private val delegado: GeneradorRecomendaciones) : GeneradorRecomendaciones {
    override fun generar(entradas: EntradasRecomendacion): List<Recomendacion> =
        GanchosPruebas.generador?.invoke(entradas) ?: delegado.generar(entradas)
}

class DecoradorMotor(private val delegado: MotorDifusoService) : MotorDifusoService by delegado {
    override fun evaluar(entrada: EntradaDifusa): ResultadoDifuso {
        if (GanchosPruebas.fallaMotor) throw MotorDifusoException("Fallo simulado por una prueba")
        return delegado.evaluar(entrada)
    }
}

@TestConfiguration
class GanchosPruebasConfig {
    companion object {
        @JvmStatic
        @Bean
        fun decoradoresDePrueba(): BeanPostProcessor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any = when (bean) {
                is PeriodoRepositorio -> DecoradorPeriodoRepositorio(bean)
                is GeneradorRecomendaciones -> DecoradorGenerador(bean)
                is MotorDifusoService -> DecoradorMotor(bean)
                else -> bean
            }
        }
    }
}
