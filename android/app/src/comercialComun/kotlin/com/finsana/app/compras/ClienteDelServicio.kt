package com.finsana.app.compras

import com.finsana.app.derechos.CompraInicial
import com.finsana.app.derechos.DatosDeDerecho
import com.finsana.app.derechos.EstadoSuscripcion
import com.finsana.app.derechos.Suscripcion
import com.finsana.app.json.Json
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import java.io.IOException
import java.time.Instant

/**
 * Cliente del servicio de derechos (`servicio-derechos/`, funciones de Supabase) con el transporte HTTP de la app. Llama con la sesión de Supabase de la persona
 * (`Authorization: Bearer <acceso>`) y la clave PÚBLICA en `apikey`. Lo que envía: el token de la compra, su tipo y su producto. NADA más: ni correo, ni UID,
 * ni identificadores (el servicio deriva el identificador ofuscado de la sesión), ni datos financieros.
 *
 * [acceso] entrega un token de acceso (`true` = renovar antes: tras un 401 el acceso había caducado) o `null` si no hay sesión utilizable. Un 401 se
 * reintenta UNA vez con un acceso renovado.
 */
class ClienteDelServicio(
    private val urlBase: String,
    private val claveApi: String,
    private val transporte: TransporteHttp,
    private val acceso: (renovar: Boolean) -> String?,
) {
    fun verificar(compra: CompraDePlay): ResultadoDelServicio =
        llamar("verificar", Json.escribir(linkedMapOf("tokenDeCompra" to compra.token, "tipo" to compra.tipo.name, "producto" to compra.producto)))

    /** El derecho YA confirmado de la cuenta (para restaurar sin compras locales, por ejemplo en un teléfono nuevo). */
    fun consultar(): ResultadoDelServicio = llamar("consultar", "{}")

    /**
     * Borra la cuenta de Supabase de la persona y sus filas de derechos (función `borrar-cuenta`, D18). NO cancela la suscripción de Google Play (se cancela
     * aparte) y no toca datos financieros: no los tiene. Un 401 se reintenta una vez con un acceso renovado, como las demás llamadas.
     */
    fun borrarCuenta(): ResultadoDeBorrado {
        val r = enviarConReintento("borrar-cuenta", "{}")
        return when (r) {
            RespuestaDelServicio.SinSesion -> ResultadoDeBorrado.SinSesion
            RespuestaDelServicio.SinRed -> ResultadoDeBorrado.NoDisponible
            is RespuestaDelServicio.Http -> when (r.estado) {
                200, 204 -> ResultadoDeBorrado.Borrada
                400, 403, 404, 409 -> ResultadoDeBorrado.Rechazada(r.estado, codigoDe(r.cuerpo))
                else -> ResultadoDeBorrado.NoDisponible // 5xx (incluido «no se pudo borrar») y 429: no se sabe si se borró; la app no cambia nada
            }
        }
    }

    private sealed interface RespuestaDelServicio {
        object SinSesion : RespuestaDelServicio
        object SinRed : RespuestaDelServicio
        class Http(val estado: Int, val cuerpo: String) : RespuestaDelServicio
    }

    private fun enviarConReintento(funcion: String, cuerpo: String): RespuestaDelServicio {
        val primera = enviar(funcion, cuerpo, renovar = false)
        return if (primera === RespuestaDelServicio.SinSesion) enviar(funcion, cuerpo, renovar = true) else primera
    }

    private fun enviar(funcion: String, cuerpo: String, renovar: Boolean): RespuestaDelServicio {
        val token = acceso(renovar) ?: return RespuestaDelServicio.SinSesion
        val respuesta = try {
            transporte.enviar(
                SolicitudHttp(
                    "POST", "$urlBase/functions/v1/$funcion",
                    mapOf("apikey" to claveApi, "Authorization" to "Bearer $token", "Content-Type" to "application/json", "Accept" to "application/json"),
                    cuerpo,
                ),
            )
        } catch (e: IOException) {
            return RespuestaDelServicio.SinRed
        }
        return if (respuesta.estado == 401) RespuestaDelServicio.SinSesion else RespuestaDelServicio.Http(respuesta.estado, respuesta.cuerpo)
    }

    private fun llamar(funcion: String, cuerpo: String): ResultadoDelServicio = when (val r = enviarConReintento(funcion, cuerpo)) {
        RespuestaDelServicio.SinSesion -> ResultadoDelServicio.SinSesion
        RespuestaDelServicio.SinRed -> ResultadoDelServicio.NoDisponible
        is RespuestaDelServicio.Http -> when (r.estado) {
            200 -> interpretar(r.cuerpo)
            202 -> ResultadoDelServicio.Pendiente
            400, 403, 404, 409 -> ResultadoDelServicio.Rechazada(r.estado, codigoDe(r.cuerpo))
            else -> ResultadoDelServicio.NoDisponible // 429, 5xx y cualquier otra cosa: no es un rechazo
        }
    }

    private fun codigoDe(cuerpo: String): String =
        ((try { Json.leer(cuerpo) } catch (e: Exception) { null }) as? Map<*, *>)?.get("codigo")?.toString()?.takeIf { it.matches(Regex("[A-Z_]{1,60}")) } ?: "RECHAZADA"

    private fun interpretar(cuerpo: String): ResultadoDelServicio = try {
        val m = Json.leer(cuerpo) as Map<*, *>
        val compra = (m["compraInicial"] as? Map<*, *>)?.let { CompraInicial(Instant.parse(it["compradaEn"] as String), it["reembolsada"] == true) }
        val susc = (m["suscripcion"] as? Map<*, *>)?.let { Suscripcion(EstadoSuscripcion.valueOf(it["estado"] as String), Instant.parse(it["vigenteHasta"] as String)) }
        val confirmada = (m["ultimaConfirmacion"] as? String)?.let { Instant.parse(it) }
        // Un derecho sin ninguna fuente no concede nada: se devuelve tal cual (vacío) para que la app lo muestre como «sin derecho».
        // «enRevision» falta en respuestas antiguas: faltar es «sin revisión». Un valor que no es verdadero no suspende nada.
        ResultadoDelServicio.Concedido(DatosDeDerecho(compra, susc, confirmada, enRevision = m["enRevision"] == true))
    } catch (e: Exception) {
        ResultadoDelServicio.NoDisponible // una respuesta ilegible no se interpreta como concesión
    }
}
