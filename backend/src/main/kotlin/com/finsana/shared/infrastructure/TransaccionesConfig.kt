package com.finsana.shared.infrastructure

import com.finsana.shared.domain.Transacciones
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.transaction.PlatformTransactionManager

/** Límite transaccional del núcleo implementado con el gestor de transacciones de Spring (JPA). */
@Configuration
class TransaccionesConfig {

    @Bean
    fun transacciones(gestor: PlatformTransactionManager): Transacciones = TransaccionesSpring(gestor)
}
