package com.finsana.app.api

import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.shared.domain.ConflictoException
import com.finsana.shared.domain.DatosInsuficientesException
import com.finsana.shared.domain.RecursoNoEncontradoException
import com.finsana.shared.domain.ReglaNegocioException

/** Error de forma de la petición, con el mismo contrato que Bean Validation en el backend (400 `VALIDACION_FALLIDA`). */
class ValidacionFallida(val detalles: List<DetalleError>) : RuntimeException("Hay datos no válidos en la solicitud")

/** El cuerpo no tiene la forma esperada (400 `CUERPO_INVALIDO`). */
class CuerpoInvalido(mensaje: String, val detalles: List<DetalleError> = emptyList()) : RuntimeException(mensaje)

/** Un parámetro de ruta o de consulta no es válido (400 `PARAMETRO_INVALIDO`). */
class ParametroInvalido(val parametro: String, mensaje: String = "valor no válido") : RuntimeException(mensaje)

/** Una petición dirigida a una [Ruta], con los segmentos variables de la plantilla ya extraídos. */
class Peticion(val solicitud: Solicitud, val parametros: Map<String, String>) {

    /** Un identificador numérico de la ruta. Como en el backend, un número que no existe es 404 (no 400); solo un no-número es 400. */
    fun parametroLong(nombre: String): Long =
        parametros.getValue(nombre).toLongOrNull() ?: throw ParametroInvalido(nombre)
}

/**
 * Una ruta bajo `/api/v1`. La plantilla admite segmentos `{nombre}` (cualquier cosa salvo `/`); ejemplo
 * `/periodos/{mes}/cerrar`.
 */
class Ruta(val metodo: String, val plantilla: String, val manejador: (Peticion) -> Respuesta) {
    // Llaves siempre escapadas: el motor de expresiones de Android (ICU) rechaza una `}` suelta que la JVM acepta.
    private val nombres = Regex("\\{(\\w+)\\}").findAll(plantilla).map { it.groupValues[1] }.toList()
    private val patron = Regex("^" + plantilla.replace(Regex("\\{\\w+\\}"), "([^/]+)") + "$")

    fun parametros(ruta: String): Map<String, String>? =
        patron.matchEntire(ruta)?.let { m -> nombres.mapIndexed { i, n -> n to m.groupValues[i + 1] }.toMap() }
}

/**
 * Router local: reproduce el contrato de `/api/v1` del backend sin servidor. Solo decide ruta y método y traduce excepciones;
 * las reglas son las de los servicios del núcleo (que cada ruta invoca).
 */
class ApiLocal(private val rutas: List<Ruta>, private val control: ControlAcceso) {

    init {
        // Dos rutas con el mismo método y la misma plantilla serían ambiguas (el router tomaría en silencio la primera): se rechaza al construirse.
        val vistas = HashSet<Pair<String, String>>()
        for (r in rutas) require(vistas.add(r.metodo to r.plantilla)) { "Ruta duplicada: ${r.metodo} ${r.plantilla}" }
    }

    fun manejar(s: Solicitud): Respuesta {
        // El control va PRIMERO, antes de buscar la ruta: una ruta desconocida o con otro método tampoco lo elude (ni revela si existe).
        if (!permitido(s)) return Respuesta.error(401, "NO_AUTENTICADO", "Se requiere iniciar sesión")
        val coincidentes = rutas.mapNotNull { r -> r.parametros(s.ruta)?.let { r to it } }
        if (coincidentes.isEmpty()) return Respuesta.error(404, "RUTA_NO_ENCONTRADA", "La ruta solicitada no existe")
        val (ruta, parametros) = coincidentes.firstOrNull { it.first.metodo == s.metodo }
            ?: return Respuesta.error(405, "METODO_NO_PERMITIDO", "El método ${s.metodo} no está permitido para este recurso")
        return try {
            ruta.manejador(Peticion(s, parametros))
        } catch (t: Throwable) {
            MapeoErrores.aRespuesta(t)
        }
    }

    /** Una excepción (o error) del control NUNCA es autorización: se trata como denegación, con la misma respuesta que una denegación normal. */
    private fun permitido(s: Solicitud): Boolean = try {
        control.permite(s)
    } catch (t: Throwable) {
        false
    }
}

/**
 * Traduce excepciones a respuestas con los MISMOS códigos y estados que `GlobalExceptionHandler` y `DifusoExceptionHandler`
 * del backend. Cualquier otra cosa es 500 `ERROR_INTERNO` con un mensaje genérico (el detalle no se expone).
 */
object MapeoErrores {

    fun aRespuesta(t: Throwable): Respuesta = when (t) {
        is RecursoNoEncontradoException ->
            Respuesta.error(404, "RECURSO_NO_ENCONTRADO", "El recurso solicitado (${t.recurso}) no existe")
        is DatosInsuficientesException -> Respuesta.error(
            422, t.codigo, "No hay datos suficientes para completar la operación",
            t.motivos.map { DetalleError(it.codigo, it.mensaje) },
        )
        // ContrasenaNoValidaException (subclase) no aplica aquí: no hay contraseñas en la app.
        is ReglaNegocioException -> Respuesta.error(422, t.codigo, t.message ?: "La operación incumple una regla de negocio")
        is ConflictoException -> Respuesta.error(409, t.codigo, t.message ?: "Conflicto con el estado actual")
        is ValidacionFallida -> Respuesta.error(400, "VALIDACION_FALLIDA", "Hay datos no válidos en la solicitud", t.detalles)
        is CuerpoInvalido -> Respuesta.error(400, "CUERPO_INVALIDO", t.message ?: "El cuerpo de la solicitud no es válido", t.detalles)
        is ParametroInvalido -> Respuesta.error(
            400, "PARAMETRO_INVALIDO", "El parámetro '${t.parametro}' no tiene un valor válido",
            listOf(DetalleError(t.parametro, "valor no válido")),
        )
        is MotorDifusoException -> Respuesta.error(
            500, "MOTOR_DIFUSO_FALLO", "El motor de evaluación no pudo completar el cálculo. No se guardó ningún análisis.",
        )
        else -> Respuesta.error(500, "ERROR_INTERNO", "Ocurrió un error inesperado. Intenta de nuevo más tarde")
    }
}
