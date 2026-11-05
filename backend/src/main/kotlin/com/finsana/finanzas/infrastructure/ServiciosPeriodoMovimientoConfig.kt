package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.SaldoPeriodoRepositorio
import com.finsana.shared.domain.Transacciones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Servicios de periodo y movimientos del núcleo (grupo G3, sin anotaciones de Spring). Mismos nombres de bean y tipos que
 * cuando eran `@Service`, así que `PeriodoController`, `MovimientoController` y `AnalisisService` no cambian. El límite
 * transaccional lo pone [Transacciones] (`escritura` / `lectura`); dentro de una transacción en curso (por ejemplo,
 * `AnalisisService.calcular`) se unen a ella, como antes.
 */
@Configuration
class ServiciosPeriodoMovimientoConfig {

    @Bean
    fun periodoService(
        periodos: PeriodoRepositorio,
        saldos: SaldoPeriodoRepositorio,
        patrimonio: PosicionPatrimonialRepositorio,
        reloj: Clock,
        transacciones: Transacciones,
    ) = PeriodoService(periodos, saldos, patrimonio, reloj, transacciones)

    @Bean
    fun movimientoService(
        movimientos: MovimientoRepositorio,
        periodos: PeriodoRepositorio,
        deudas: DeudaRepositorio,
        reloj: Clock,
        transacciones: Transacciones,
    ) = MovimientoService(movimientos, periodos, deudas, reloj, transacciones)
}
