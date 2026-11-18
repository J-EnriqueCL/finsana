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

    private fun llamar(funcion: String, cuerpo: String): ResultadoDelServicio {
        val primera = intentar(funcion, cuerpo, renovar = false)
        return if (primera === ResultadoDelServicio.SinSesion) intentar(funcion, cuerpo, renovar = true) else primera
    }

    private fun intentar(funcion: String, cuerpo: String, renovar: Boolean): ResultadoDelServicio {
        val token = acceso(renovar) ?: return ResultadoDelServicio.SinSesion
        val respuesta = try {
            transporte.enviar(
                SolicitudHttp(
                    "POST", "$urlBase/functions/v1/$funcion",
                    mapOf("apikey" to claveApi, "Authorization" to "Bearer $token", "Content-Type" to "application/json", "Accept" to "application/json"),
                    cuerpo,
                ),
            )
        } catch (e: IOException) {
            return ResultadoDelServicio.NoDisponible
        }
        return when (respuesta.estado) {
            200 -> interpretar(respuesta.cuerpo)
            202 -> ResultadoDelServicio.Pendiente
            401 -> ResultadoDelServicio.SinSesion
            400, 403, 404, 409 -> ResultadoDelServicio.Rechazada(respuesta.estado, codigoDe(respuesta.cuerpo))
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
        ResultadoDelServicio.Concedido(DatosDeDerecho(compra, susc, confirmada))
    } catch (e: Exception) {
        ResultadoDelServicio.NoDisponible // una respuesta ilegible no se interpreta como concesión
    }
}
