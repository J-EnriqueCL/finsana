package com.finsana.shared.infrastructure

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock
import java.time.ZoneId

/**
 * Zona horaria de negocio: define qué es "hoy" y dónde empiezan y terminan los meses.
 * Valor inicial America/Mazatlan (Los Mochis); configurable con `finsana.negocio.zona-horaria`.
 */
@ConfigurationProperties(prefix = "finsana.negocio")
data class NegocioProperties(val zonaHoraria: String = "America/Mazatlan")

/**
 * Único [Clock] de la aplicación. Los servicios lo reciben inyectado y nunca llaman a `now()` sin reloj,
 * de modo que las pruebas pueden fijar la fecha. Una zona inválida hace fallar el arranque.
 */
@Configuration
@EnableConfigurationProperties(NegocioProperties::class)
class RelojConfig {

    @Bean
    fun reloj(propiedades: NegocioProperties): Clock = Clock.system(ZoneId.of(propiedades.zonaHoraria))
}
