package com.finsana.app.asistente

import com.finsana.app.json.Json
import com.finsana.app.json.JsonInvalido
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import com.finsana.finanzas.domain.MotivoCuotaAgotada
import java.io.IOException
import java.math.BigDecimal

/**
 * ETAPA 4 (bloque 4.2), SOLO variante `prueba`: el cliente HTTP real del proxy del asistente, sobre la interfaz [TransporteHttp] (en las pruebas, un
 * transporte falso: aquí no hay red). Traduce cada respuesta del proxy a una [RespuestaDelProxy] (tabla de `docs/asistente-chat-etapa4.md` §3.B).
 *
 * Reglas (todas con prueba):
 *  - La petición es `POST {urlBase}/functions/v1/asistente` con el token de acceso en `Authorization: Bearer` y un cuerpo con **una sola clave**,
 *    `pregunta` (la pregunta YA enmascarada). La cabecera `apikey` (clave publicable) se envía siempre: si el proyecto alojado la exige se sabrá en el
 *    tramo 3.
 *  - `401`: se renueva la sesión **como mucho una vez por consulta** y se reintenta **una vez**; si vuelve a fallar, [RespuestaDelProxy.SesionVencida].
 *  - Sin respuesta ([IOException]: sin red, tiempo agotado, TLS) → [RespuestaDelProxy.SinRed], **sin reintento**: no se sabe qué contó el proxy.
 *  - Cualquier respuesta que no se entiende es [RespuestaDelProxy.ServicioNoDisponible] con un código FIJO: o el `codigo` del proxy si es de la forma
 *    `MAYUSCULAS_Y_GUIONES_BAJOS`, o `HTTP_<estado>`. Nunca un cuerpo, nunca texto de la pregunta.
 *  - **No registra nada** (ni la pregunta, ni el token, ni cuerpos de respuesta) y ninguna variante del resultado los guarda.
 *
 * Bloquea hasta el tiempo límite del transporte: ejecutarlo FUERA del hilo de datos y del principal (bloque 4.3).
 * El token y la renovación llegan como funciones inyectadas; el cableado con la sesión real es del bloque 4.3.
 *
 * @param urlBase la URL del proyecto (`SUPABASE_URL`); debe ser `https://`.
 * @param token el token de acceso vigente, o `null` si no hay sesión.
 * @param renovarSesion intenta renovar la sesión; `true` si hay un token nuevo disponible en [token].
 */
class ClienteDelProxyHttp(
    private val transporte: TransporteHttp,
    urlBase: String,
    private val claveApi: String,
    private val token: () -> String?,
    private val renovarSesion: () -> Boolean,
) : ClienteDelProxy {

    private val urlDeLaFuncion: String? = construirUrl(urlBase)

    override fun consultar(preguntaEnmascarada: String): RespuestaDelProxy {
        val url = urlDeLaFuncion ?: return RespuestaDelProxy.ServicioNoDisponible(CONFIGURACION_INVALIDA)
        if (preguntaEnmascarada.isBlank() || preguntaEnmascarada.length > MAXIMO_PREGUNTA) {
            return RespuestaDelProxy.ServicioNoDisponible(PREGUNTA_NO_ENVIABLE)
        }
        val cuerpo = Json.escribir(mapOf("pregunta" to preguntaEnmascarada))

        var renovada = false
        var actual = token()
        if (actual.isNullOrEmpty()) {
            // Sin token: se intenta renovar una vez (cuenta como LA renovación de esta consulta).
            renovada = true
            if (!renovarSinFallar()) return RespuestaDelProxy.SesionVencida
            actual = token()
        }
        while (true) {
            val t = actual?.takeIf { it.isNotEmpty() } ?: return RespuestaDelProxy.SesionVencida
            val respuesta = try {
                transporte.enviar(solicitud(url, t, cuerpo))
            } catch (e: IOException) {
                return RespuestaDelProxy.SinRed
            } catch (e: Exception) {
                return RespuestaDelProxy.ServicioNoDisponible(ERROR_DE_TRANSPORTE)
            }
            if (respuesta.estado != 401) return clasificar(respuesta)
            if (renovada) return RespuestaDelProxy.SesionVencida
            renovada = true
            if (!renovarSinFallar()) return RespuestaDelProxy.SesionVencida
            actual = token()
        }
    }

    private fun renovarSinFallar(): Boolean = try {
        renovarSesion()
    } catch (e: Exception) {
        false
    }

    private fun solicitud(url: String, token: String, cuerpo: String): SolicitudHttp {
        val cabeceras = linkedMapOf("Content-Type" to "application/json", "Accept" to "application/json", "Authorization" to "Bearer $token")
        if (claveApi.isNotBlank()) cabeceras["apikey"] = claveApi
        return SolicitudHttp("POST", url, cabeceras, cuerpo)
    }

    private fun clasificar(r: RespuestaHttp): RespuestaDelProxy {
        val cuerpo = leerObjeto(r.cuerpo)
        return when (r.estado) {
            200 -> propuesta(cuerpo)
            422 -> {
                val motivo = (cuerpo?.get("motivo") as? String)?.let { m -> MotivoPreguntaDelProxy.entries.firstOrNull { it.name == m } }
                if (cuerpo?.get("codigo") == "PREGUNTA_INVALIDA" && motivo != null) {
                    RespuestaDelProxy.PreguntaInvalida(motivo)
                } else {
                    RespuestaDelProxy.ServicioNoDisponible(codigoDe(r.estado, cuerpo))
                }
            }
            429 -> {
                // Solo el 429 del PROXY (cuota de la persona) es una cuota agotada; un 429 de la plataforma no lo es.
                if (cuerpo?.get("codigo") == "CUOTA_AGOTADA") {
                    when (cuerpo?.get("motivo")) {
                        "CONSULTAS" -> RespuestaDelProxy.CuotaAgotada(MotivoCuotaAgotada.CONSULTAS)
                        "FALLOS" -> RespuestaDelProxy.CuotaAgotada(MotivoCuotaAgotada.FALLOS)
                        else -> RespuestaDelProxy.ServicioNoDisponible(CUOTA_MOTIVO_DESCONOCIDO)
                    }
                } else {
                    RespuestaDelProxy.ServicioNoDisponible(codigoDe(r.estado, cuerpo))
                }
            }
            else -> RespuestaDelProxy.ServicioNoDisponible(codigoDe(r.estado, cuerpo))
        }
    }

    private fun propuesta(cuerpo: Map<String, Any?>?): RespuestaDelProxy {
        val ilegible = RespuestaDelProxy.ServicioNoDisponible(RESPUESTA_ILEGIBLE)
        if (cuerpo == null) return ilegible
        val herramienta = cuerpo["herramienta"] as? String ?: return ilegible
        val crudos = cuerpo["parametros"] as? Map<*, *> ?: return ilegible
        val parametros = LinkedHashMap<String, String>()
        for ((k, v) in crudos) {
            if (k !is String || v !is String) return ilegible
            parametros[k] = v
        }
        return RespuestaDelProxy.Propuesta(herramienta, parametros, entero(cuerpo["consultasRestantes"]), entero(cuerpo["fallosRestantes"]))
    }

    /** Un contador del proxy: solo un entero razonable; cualquier otra cosa (decimal, texto, negativo) se ignora como `null`. */
    private fun entero(valor: Any?): Int? {
        val d = valor as? BigDecimal ?: return null
        return try {
            val n = d.toBigIntegerExact()
            if (n.signum() >= 0 && n <= MAXIMO_CONTADOR) n.toInt() else null
        } catch (e: ArithmeticException) {
            null
        }
    }

    private fun codigoDe(estado: Int, cuerpo: Map<String, Any?>?): String {
        val c = cuerpo?.get("codigo") as? String
        return if (c != null && FORMA_DE_CODIGO.matches(c)) c else "HTTP_$estado"
    }

    @Suppress("UNCHECKED_CAST")
    private fun leerObjeto(texto: String): Map<String, Any?>? = try {
        Json.leer(texto) as? Map<String, Any?>
    } catch (e: JsonInvalido) {
        null
    }

    private companion object {
        const val RUTA = "/functions/v1/asistente"
        const val MAXIMO_PREGUNTA = 4000
        const val CONFIGURACION_INVALIDA = "CONFIGURACION_INVALIDA"
        const val PREGUNTA_NO_ENVIABLE = "PREGUNTA_NO_ENVIABLE"
        const val ERROR_DE_TRANSPORTE = "ERROR_DE_TRANSPORTE"
        const val RESPUESTA_ILEGIBLE = "RESPUESTA_ILEGIBLE"
        const val CUOTA_MOTIVO_DESCONOCIDO = "CUOTA_MOTIVO_DESCONOCIDO"
        val MAXIMO_CONTADOR: java.math.BigInteger = java.math.BigInteger.valueOf(1_000_000)
        val FORMA_DE_CODIGO = Regex("[A-Z][A-Z0-9_]{2,40}")

        /** La URL de la función, o `null` si la base no es una URL `https://` simple (sin espacios, consulta ni fragmento). */
        fun construirUrl(base: String): String? {
            val b = base.trim()
            if (!b.startsWith("https://") || b.length <= "https://".length) return null
            if (b.any { it.isWhitespace() } || '?' in b || '#' in b) return null
            return b.trimEnd('/') + RUTA
        }
    }
}
