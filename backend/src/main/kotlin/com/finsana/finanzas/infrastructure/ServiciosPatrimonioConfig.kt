package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.ActivoRepositorio
import com.finsana.finanzas.domain.ActivoService
import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.DeudaService
import com.finsana.finanzas.domain.PasivoRepositorio
import com.finsana.finanzas.domain.PasivoService
import com.finsana.shared.domain.Transacciones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

/**
 * Servicios de patrimonio del núcleo (sin anotaciones de Spring). Mismos nombres de bean y tipos que cuando eran
 * `@Service`, así que los controladores no cambian. El límite transaccional lo pone [Transacciones].
 */
@Configuration
class ServiciosPatrimonioConfig {

    @Bean
    fun deudaService(deudas: DeudaRepositorio, reloj: Clock, transacciones: Transacciones) = DeudaService(deudas, reloj, transacciones)

    @Bean
    fun activoService(activos: ActivoRepositorio, reloj: Clock, transacciones: Transacciones) = ActivoService(activos, reloj, transacciones)

    @Bean
    fun pasivoService(pasivos: PasivoRepositorio, reloj: Clock, transacciones: Transacciones) = PasivoService(pasivos, reloj, transacciones)
}
