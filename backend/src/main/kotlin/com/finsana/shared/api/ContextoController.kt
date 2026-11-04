package com.finsana.shared.api

import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.LocalDate

/** Fecha de negocio y zona horaria, para que el cliente predetermine "hoy" con la misma regla del servidor. */
data class ContextoResponse(val fechaNegocio: LocalDate, val zonaHoraria: String)

@RestController
@RequestMapping("/api/v1/contexto")
class ContextoController(private val reloj: Clock) {

    @GetMapping
    fun contexto() = ContextoResponse(fechaNegocio = LocalDate.now(reloj), zonaHoraria = reloj.zone.id)
}
