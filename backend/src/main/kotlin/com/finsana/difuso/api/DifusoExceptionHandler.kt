package com.finsana.difuso.api

import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.shared.api.ErrorResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * Un fallo técnico del motor difuso es distinto de una operación no permitida por estado (409) y de datos
 * insuficientes (422): se responde 500 con un código propio y un mensaje genérico; el detalle va solo al registro.
 * La transacción del análisis se revierte, así que no queda nada guardado.
 */
@RestControllerAdvice
class DifusoExceptionHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(MotorDifusoException::class)
    fun fallo(e: MotorDifusoException): ResponseEntity<ErrorResponse> {
        log.error("Fallo técnico del motor difuso", e)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
            ErrorResponse(
                "MOTOR_DIFUSO_FALLO",
                "El motor de evaluación no pudo completar el cálculo. No se guardó ningún análisis.",
            ),
        )
    }
}
