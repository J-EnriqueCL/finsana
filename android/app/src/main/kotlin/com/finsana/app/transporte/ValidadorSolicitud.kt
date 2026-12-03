package com.finsana.app.transporte

import com.finsana.app.api.DetalleError
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Solicitud
import com.finsana.app.json.Json
import com.finsana.app.json.JsonInvalido
import java.net.URLDecoder

/** Límites del puente. Cualquier mensaje fuera de ellos se rechaza antes de tocar los datos. */
object LimitesPuente {
    const val MAX_MENSAJE = 1_048_576 // caracteres del mensaje completo
    const val MAX_URL = 2_048
    const val MAX_PARAMETROS = 16
    const val MAX_PARAMETRO = 256
    const val PREFIJO = "/api/v1/"
}

sealed interface Validacion {
    class Valida(val solicitud: Solicitud) : Validacion

    /** [id] es el de la petición si se pudo leer con seguridad (para que la interfaz reciba su respuesta), o `null`. */
    class Invalida(val id: String?, val respuesta: Respuesta) : Validacion
}

/**
 * Valida el mensaje que envía la interfaz por el puente, ANTES de que llegue al router:
 * `{"id": "...", "metodo": "GET|POST|PUT|PATCH|DELETE", "url": "/api/v1/...", "cuerpo": null | "<texto JSON>"}`.
 *
 * - Solo esas cuatro claves, sin repeticiones; `id` acotado a `[A-Za-z0-9_-]{1,64}`.
 * - Método de una lista cerrada; GET y DELETE no llevan cuerpo.
 * - URL siempre bajo `/api/v1/`, de longitud acotada y con un alfabeto cerrado para la ruta (sin `%`, `..`, `//`, `\`, `#` ni
 *   controles); parámetros de consulta decodificados, en número y longitud acotados y sin repeticiones.
 * - El cuerpo, si existe, es texto JSON que debe ser un OBJETO, con profundidad acotada.
 *
 * El contenido de los campos (montos, fechas, nombres) lo valida cada ruta; esto solo protege el transporte.
 */
object ValidadorSolicitud {

    private val ID = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val RUTA = Regex("^/[A-Za-z0-9_\\-./]*$")
    private val METODOS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
    private val CLAVES = setOf("id", "metodo", "url", "cuerpo")

    fun validar(mensaje: String): Validacion {
        if (mensaje.length > LimitesPuente.MAX_MENSAJE) {
            return invalida(null, 413, "SOLICITUD_DEMASIADO_GRANDE", "El mensaje excede el tamaño permitido")
        }
        val raiz = try {
            Json.leer(mensaje)
        } catch (e: JsonInvalido) {
            return invalida(null, 400, "SOLICITUD_INVALIDA", "El mensaje del puente no es JSON válido")
        }
        if (raiz !is Map<*, *>) return invalida(null, 400, "SOLICITUD_INVALIDA", "El mensaje del puente debe ser un objeto")
        val id = (raiz["id"] as? String)?.takeIf { ID.matches(it) }
            ?: return invalida(null, 400, "SOLICITUD_INVALIDA", "Falta un identificador de solicitud válido")
        val extra = raiz.keys.filter { it !in CLAVES }
        if (extra.isNotEmpty()) return invalida(id, 400, "SOLICITUD_INVALIDA", "El mensaje incluye campos no permitidos")

        val metodo = raiz["metodo"] as? String
        if (metodo == null || metodo !in METODOS) return invalida(id, 405, "METODO_NO_PERMITIDO", "Método HTTP no permitido")

        val url = raiz["url"] as? String ?: return invalida(id, 400, "SOLICITUD_INVALIDA", "Falta la ruta de la solicitud")
        if (url.length > LimitesPuente.MAX_URL) return invalida(id, 414, "SOLICITUD_INVALIDA", "La ruta excede el tamaño permitido")
        if (!url.startsWith(LimitesPuente.PREFIJO)) return invalida(id, 404, "RUTA_NO_ENCONTRADA", "La ruta solicitada no existe")
        val sinPrefijo = url.removePrefix("/api/v1")
        val separador = sinPrefijo.indexOf('?')
        val ruta = if (separador < 0) sinPrefijo else sinPrefijo.substring(0, separador)
        val consultaCruda = if (separador < 0) "" else sinPrefijo.substring(separador + 1)
        if (!RUTA.matches(ruta) || ruta.contains("..") || ruta.contains("//")) {
            return invalida(id, 400, "SOLICITUD_INVALIDA", "La ruta contiene caracteres no permitidos")
        }
        val consulta = try {
            parsearConsulta(consultaCruda)
        } catch (e: IllegalArgumentException) {
            return invalida(id, 400, "PARAMETRO_INVALIDO", e.message ?: "Parámetros no válidos", listOf(DetalleError("consulta", "valor no válido")))
        }

        val textoCuerpo = raiz["cuerpo"]
        if (textoCuerpo != null && textoCuerpo !is String) return invalida(id, 400, "CUERPO_INVALIDO", "El cuerpo debe viajar como texto JSON")
        if (textoCuerpo != null && (metodo == "GET" || metodo == "DELETE")) {
            return invalida(id, 400, "CUERPO_INVALIDO", "Este método no admite cuerpo")
        }
        val cuerpo: Map<String, Any?>? = if (textoCuerpo == null) {
            null
        } else {
            val leido = try {
                Json.leer(textoCuerpo)
            } catch (e: JsonInvalido) {
                return invalida(id, 400, "CUERPO_INVALIDO", "El cuerpo de la solicitud no es un JSON válido")
            }
            if (leido !is Map<*, *>) return invalida(id, 400, "CUERPO_INVALIDO", "El cuerpo de la solicitud debe ser un objeto JSON")
            @Suppress("UNCHECKED_CAST")
            leido as Map<String, Any?>
        }
        return Validacion.Valida(Solicitud(id, metodo, ruta, consulta, cuerpo))
    }

    private fun parsearConsulta(cruda: String): Map<String, String> {
        if (cruda.isEmpty()) return emptyMap()
        val resultado = LinkedHashMap<String, String>()
        val pares = cruda.split('&')
        require(pares.size <= LimitesPuente.MAX_PARAMETROS) { "Demasiados parámetros" }
        for (par in pares) {
            val i = par.indexOf('=')
            val k = decodificar(if (i < 0) par else par.substring(0, i))
            val v = decodificar(if (i < 0) "" else par.substring(i + 1))
            require(k.isNotEmpty() && k.length <= LimitesPuente.MAX_PARAMETRO && v.length <= LimitesPuente.MAX_PARAMETRO) { "Parámetro demasiado largo o vacío" }
            require(k.none { it < ' ' } && v.none { it < ' ' }) { "Parámetro con caracteres de control" }
            require(resultado.put(k, v) == null) { "Parámetro repetido" }
        }
        return resultado
    }

    private fun decodificar(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: Exception) {
        throw IllegalArgumentException("Parámetro con codificación inválida")
    }

    private fun invalida(id: String?, estado: Int, codigo: String, mensaje: String, detalles: List<DetalleError> = emptyList()) =
        Validacion.Invalida(id, Respuesta.error(estado, codigo, mensaje, detalles))
}
