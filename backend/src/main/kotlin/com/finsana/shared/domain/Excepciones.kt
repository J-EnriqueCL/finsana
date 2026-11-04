package com.finsana.shared.domain

/** Los datos del usuario incumplen una regla de negocio (en la API: 422). */
open class ReglaNegocioException(val codigo: String, mensaje: String) : RuntimeException(mensaje)

/**
 * El recurso no existe **o** pertenece a otro usuario. Ambos casos son indistinguibles a propósito,
 * para no revelar que existe (en la API: 404).
 */
class RecursoNoEncontradoException(val recurso: String) : RuntimeException("$recurso no encontrado")

/** La operación es válida pero el estado actual la impide, p. ej. un periodo cerrado (en la API: 409). */
class ConflictoException(val codigo: String, mensaje: String) : RuntimeException(mensaje)

/** No hay una identidad válida para la petición (en la API: 401). */
class AutenticacionRequeridaException(mensaje: String = "Se requiere una identidad válida para usar este recurso") :
    RuntimeException(mensaje)

/**
 * Correo o contraseña incorrectos. Mensaje genérico a propósito: no distingue entre correo desconocido,
 * contraseña errónea o usuario inactivo (en la API: 401).
 */
class CredencialesInvalidasException : RuntimeException("Correo o contraseña incorrectos")

/** Se superó un límite de intentos; `reintentarEn` indica cuánto esperar (en la API: 429 con `Retry-After`). */
class LimiteExcedidoException(val reintentarEn: java.time.Duration) : RuntimeException("Demasiados intentos")

/** El registro público está cerrado por configuración (en la API: 403). */
class RegistroDeshabilitadoException : RuntimeException("El registro de usuarios no está habilitado")

/** Un motivo concreto por el que faltan datos para completar una operación. */
data class MotivoDato(val codigo: String, val mensaje: String)

/**
 * La contraseña no cumple la política. Los motivos nunca incluyen la contraseña (en la API: 422, un detalle por motivo).
 */
class ContrasenaNoValidaException(val motivos: List<MotivoDato>) :
    ReglaNegocioException("CONTRASENA_NO_VALIDA", "La contraseña no cumple la política: " + motivos.joinToString("; ") { it.mensaje })

/**
 * Faltan datos para evaluar (en la API: 422 DATOS_INSUFICIENTES, con un detalle por motivo). Es distinto de
 * una operación no permitida por estado (409) y de un fallo técnico (500).
 */
class DatosInsuficientesException(val motivos: List<MotivoDato>) :
    ReglaNegocioException("DATOS_INSUFICIENTES", "No hay datos suficientes para evaluar: " + motivos.joinToString("; ") { it.mensaje })
