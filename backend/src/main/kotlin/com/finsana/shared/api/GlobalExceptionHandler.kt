package com.finsana.shared.api

import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.exc.InvalidFormatException
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException
import com.finsana.shared.domain.AutenticacionRequeridaException
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.ContrasenaNoValidaException
import com.finsana.shared.domain.CredencialesInvalidasException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.LimiteExcedidoException
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.RegistroDeshabilitadoException
import com.finsana.shared.domain.ReglaNegocioException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.servlet.resource.NoResourceFoundException

/**
 * Traduce toda excepción a [ErrorResponse] con códigos estables.
 *
 * - 400: VALIDACION_FALLIDA, CUERPO_INVALIDO, PARAMETRO_INVALIDO
 * - 401: NO_AUTENTICADO, CREDENCIALES_INVALIDAS
 * - 403: REGISTRO_DESHABILITADO (los 403 de CSRF y de autorización los emite la cadena de seguridad, no este manejador)
 * - 429: DEMASIADOS_INTENTOS (con `Retry-After`)
 * - 404: RECURSO_NO_ENCONTRADO (inexistente o ajeno, indistinguibles), RUTA_NO_ENCONTRADA
 * - 405 y 415: METODO_NO_PERMITIDO, TIPO_DE_CONTENIDO_NO_SOPORTADO
 * - 409: PERIODO_CERRADO, PERIODO_NO_TERMINADO, PERIODO_YA_CERRADO, PERIODO_NO_CERRADO, CONFLICTO_DE_DATOS, CORREO_YA_REGISTRADO
 * - 422: el código de la regla de negocio (FECHA_FUTURA, MOVIMIENTO_INVALIDO, SALDOS_INVALIDOS, CONTRASENA_NO_VALIDA, ...)
 * - 500: ERROR_INTERNO (mensaje genérico; el detalle solo va al registro)
 */
@RestControllerAdvice
class GlobalExceptionHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(AutenticacionRequeridaException::class)
    fun noAutenticado(e: AutenticacionRequeridaException) =
        responder(HttpStatus.UNAUTHORIZED, "NO_AUTENTICADO", e.message ?: "Se requiere autenticación")

    @ExceptionHandler(CredencialesInvalidasException::class)
    fun credencialesInvalidas(e: CredencialesInvalidasException) =
        responder(HttpStatus.UNAUTHORIZED, "CREDENCIALES_INVALIDAS", e.message ?: "Correo o contraseña incorrectos")

    @ExceptionHandler(LimiteExcedidoException::class)
    fun demasiadosIntentos(e: LimiteExcedidoException): ResponseEntity<ErrorResponse> {
        val segundos = maxOf(1L, (e.reintentarEn.toMillis() + 999) / 1000)
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .header(HttpHeaders.RETRY_AFTER, segundos.toString())
            .body(ErrorResponse("DEMASIADOS_INTENTOS", "Demasiados intentos. Espera $segundos segundos antes de volver a intentar"))
    }

    @ExceptionHandler(RegistroDeshabilitadoException::class)
    fun registroDeshabilitado(e: RegistroDeshabilitadoException) =
        responder(HttpStatus.FORBIDDEN, "REGISTRO_DESHABILITADO", e.message ?: "El registro no está habilitado")

    @ExceptionHandler(ContrasenaNoValidaException::class)
    fun contrasenaNoValida(e: ContrasenaNoValidaException) = responder(
        HttpStatus.UNPROCESSABLE_ENTITY, e.codigo, "La contraseña no cumple la política",
        e.motivos.map { DetalleError("password", it.mensaje) },
    )

    @ExceptionHandler(RecursoNoEncontradoException::class)
    fun noEncontrado(e: RecursoNoEncontradoException) =
        responder(HttpStatus.NOT_FOUND, "RECURSO_NO_ENCONTRADO", "El recurso solicitado (${e.recurso}) no existe")

    @ExceptionHandler(DatosInsuficientesException::class)
    fun datosInsuficientes(e: DatosInsuficientesException) = responder(
        HttpStatus.UNPROCESSABLE_ENTITY, e.codigo, "No hay datos suficientes para completar la operación",
        e.motivos.map { DetalleError(it.codigo, it.mensaje) },
    )

    @ExceptionHandler(PessimisticLockingFailureException::class)
    fun bloqueoConcurrente(e: PessimisticLockingFailureException): ResponseEntity<ErrorResponse> {
        log.warn("Conflicto de bloqueo entre operaciones concurrentes: {}", e.mostSpecificCause.message)
        return responder(HttpStatus.CONFLICT, "OPERACION_CONCURRENTE", "Otra operación sobre los mismos datos se estaba ejecutando; intenta de nuevo")
    }

    @ExceptionHandler(ReglaNegocioException::class)
    fun reglaDeNegocio(e: ReglaNegocioException) =
        responder(HttpStatus.UNPROCESSABLE_ENTITY, e.codigo, e.message ?: "La operación incumple una regla de negocio")

    @ExceptionHandler(ConflictoException::class)
    fun conflicto(e: ConflictoException) =
        responder(HttpStatus.CONFLICT, e.codigo, e.message ?: "Conflicto con el estado actual")

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun validacion(e: MethodArgumentNotValidException): ResponseEntity<ErrorResponse> {
        val detalles = e.bindingResult.fieldErrors.map { DetalleError(it.field, it.defaultMessage ?: "valor no válido") }
        return responder(HttpStatus.BAD_REQUEST, "VALIDACION_FALLIDA", "Hay datos no válidos en la solicitud", detalles)
    }

    @ExceptionHandler(HandlerMethodValidationException::class)
    fun validacionDeParametros(e: HandlerMethodValidationException): ResponseEntity<ErrorResponse> {
        val detalles = e.parameterValidationResults.flatMap { resultado ->
            val campo = resultado.methodParameter.parameterName ?: "parametro"
            resultado.resolvableErrors.map { DetalleError(campo, it.defaultMessage ?: "valor no válido") }
        }
        return responder(HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO", "Hay parámetros no válidos en la solicitud", detalles)
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun cuerpoIlegible(e: HttpMessageNotReadableException): ResponseEntity<ErrorResponse> {
        val causa = e.cause
        if (causa is UnrecognizedPropertyException) {
            return responder(
                HttpStatus.BAD_REQUEST, "CUERPO_INVALIDO", "La solicitud incluye una propiedad no permitida",
                listOf(DetalleError(camino(causa).ifEmpty { causa.propertyName }, "propiedad no permitida")),
            )
        }
        if (causa is JsonMappingException) {
            val motivo = if (causa is InvalidFormatException) "valor con formato no válido" else "valor no válido o ausente"
            return responder(
                HttpStatus.BAD_REQUEST, "CUERPO_INVALIDO", "El cuerpo de la solicitud no es válido",
                listOf(DetalleError(camino(causa).ifEmpty { "cuerpo" }, motivo)),
            )
        }
        return responder(HttpStatus.BAD_REQUEST, "CUERPO_INVALIDO", "El cuerpo de la solicitud no es un JSON válido")
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException::class)
    fun parametroConTipoIncorrecto(e: MethodArgumentTypeMismatchException) = responder(
        HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO", "El parámetro '${e.name}' no tiene un valor válido",
        listOf(DetalleError(e.name, "valor no válido")),
    )

    @ExceptionHandler(MissingServletRequestParameterException::class)
    fun parametroFaltante(e: MissingServletRequestParameterException) = responder(
        HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO", "Falta el parámetro '${e.parameterName}'",
        listOf(DetalleError(e.parameterName, "es obligatorio")),
    )

    @ExceptionHandler(NoResourceFoundException::class)
    fun rutaInexistente(e: NoResourceFoundException) =
        responder(HttpStatus.NOT_FOUND, "RUTA_NO_ENCONTRADA", "La ruta solicitada no existe")

    @ExceptionHandler(HttpRequestMethodNotSupportedException::class)
    fun metodoNoPermitido(e: HttpRequestMethodNotSupportedException) =
        responder(HttpStatus.METHOD_NOT_ALLOWED, "METODO_NO_PERMITIDO", "El método ${e.method} no está permitido para este recurso")

    @ExceptionHandler(HttpMediaTypeNotSupportedException::class)
    fun tipoNoSoportado(e: HttpMediaTypeNotSupportedException) =
        responder(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "TIPO_DE_CONTENIDO_NO_SOPORTADO", "Se esperaba application/json")

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun integridad(e: DataIntegrityViolationException): ResponseEntity<ErrorResponse> {
        log.warn("Violación de integridad de datos: {}", e.mostSpecificCause.message)
        return responder(HttpStatus.CONFLICT, "CONFLICTO_DE_DATOS", "La operación entra en conflicto con datos existentes")
    }

    @ExceptionHandler(Exception::class)
    fun inesperado(e: Exception): ResponseEntity<ErrorResponse> {
        log.error("Error no controlado", e)
        return responder(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Ocurrió un error inesperado. Intenta de nuevo más tarde")
    }

    private fun camino(e: JsonMappingException): String =
        e.path.joinToString(".") { it.fieldName ?: "[${it.index}]" }

    private fun responder(
        estado: HttpStatus,
        codigo: String,
        mensaje: String,
        detalles: List<DetalleError> = emptyList(),
    ): ResponseEntity<ErrorResponse> = ResponseEntity.status(estado).body(ErrorResponse(codigo, mensaje, detalles))
}
