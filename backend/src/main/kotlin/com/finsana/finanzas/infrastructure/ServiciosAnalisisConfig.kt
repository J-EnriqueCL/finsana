package com.finsana.finanzas.infrastructure

import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.GeneradorRecomendaciones
import com.finsana.finanzas.domain.GeneradorRecomendacionesPorReglas
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.RequisitosAnalisisService
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.shared.domain.Transacciones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Servicios de análisis del núcleo, sin anotaciones de Spring. Mismos nombres de bean y tipos que cuando eran
 * `@Service`/`@Component`, así que quienes los inyectan (`AnalisisController`, entre otros) no cambian.
 *
 * El límite transaccional de [AnalisisService] lo pone [Transacciones]; [IndicadorFinancieroService] y
 * [GeneradorRecomendacionesPorReglas] no tienen estado ni transacciones.
 */
@Configuration
class ServiciosAnalisisConfig {

    @Bean
    fun indicadorFinancieroService() = IndicadorFinancieroService()

    /** Tipo concreto, como con `@Component`; se inyecta por el puerto `GeneradorRecomendaciones`. */
    @Bean
    fun generadorRecomendacionesPorReglas() = GeneradorRecomendacionesPorReglas()

    @Bean
    fun analisisService(
        periodos: PeriodoRepositorio,
        periodoService: PeriodoService,
        resumenes: ResumenPeriodoService,
        gastoReferencia: GastoReferenciaService,
        indicadores: IndicadorFinancieroService,
        motor: MotorDifusoService,
        recomendaciones: GeneradorRecomendaciones,
        repositorio: AnalisisRepositorio,
        reloj: Clock,
        transacciones: Transacciones,
    ) = AnalisisService(periodos, periodoService, resumenes, gastoReferencia, indicadores, motor, recomendaciones, repositorio, reloj, transacciones)

    /** Consulta de solo lectura de lo que falta para analizar un mes (vista previa; no guarda ni cierra nada). */
    @Bean
    fun requisitosAnalisisService(
        periodoService: PeriodoService,
        resumenes: ResumenPeriodoService,
        gastoReferencia: GastoReferenciaService,
        indicadores: IndicadorFinancieroService,
        movimientos: MovimientoRepositorio,
        reloj: Clock,
        transacciones: Transacciones,
    ) = RequisitosAnalisisService(periodoService, resumenes, gastoReferencia, indicadores, movimientos, reloj, transacciones)
}
