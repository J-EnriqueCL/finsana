package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.ResumenPeriodoService
import com.finsana.shared.domain.Transacciones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Servicios de consulta de periodo del núcleo (grupo G2, sin anotaciones de Spring). Mismos nombres de bean y tipos que
 * cuando eran `@Service`, así que `PeriodoController` y `AnalisisService` no cambian. El límite transaccional lo pone
 * [Transacciones] (`lectura`); dentro de `AnalisisService.calcular` se unen a su transacción, como antes.
 */
@Configuration
class ServiciosConsultaPeriodoConfig {

    @Bean
    fun resumenPeriodoService(movimientos: MovimientoRepositorio, periodos: PeriodoRepositorio, reloj: Clock, transacciones: Transacciones) =
        ResumenPeriodoService(movimientos, periodos, reloj, transacciones)

    @Bean
    fun gastoReferenciaService(movimientos: MovimientoRepositorio, periodos: PeriodoRepositorio, transacciones: Transacciones) =
        GastoReferenciaService(movimientos, periodos, transacciones)
}
