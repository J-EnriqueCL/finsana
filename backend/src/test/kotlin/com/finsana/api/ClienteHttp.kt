package com.finsana.api

import com.jayway.jsonpath.JsonPath
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** Respuesta de un servidor real: estado, cuerpo y TODAS las cabeceras `Set-Cookie` tal como llegaron, en orden. */
class RespuestaHttp(val estado: Int, val cuerpo: String, private val cabeceras: Map<String, List<String>>) {
    val setCookie: List<String> get() = cabeceras.entries.filter { it.key.equals("set-cookie", ignoreCase = true) }.flatMap { it.value }
    fun cabecera(nombre: String): String? = cabeceras.entries.firstOrNull { it.key.equals(nombre, ignoreCase = true) }?.value?.firstOrNull()
    fun json(ruta: String): String = JsonPath.read<Any>(cuerpo, ruta).toString()
    fun cookie(nombre: String): String? = setCookie.firstOrNull { it.startsWith("$nombre=") }
}

/**
 * Cliente HTTP de verdad (java.net.http) contra el servidor embebido, con una jarra de cookies MANUAL: guarda lo que el
 * servidor envía con `Set-Cookie` (aplicando las cabeceras en orden, y borrando las expiradas) y lo reenvía, sin
 * tratar de interpretar `Secure` (el servidor de pruebas usa HTTP). Así se ven los atributos reales de cada cookie.
 *
 * No sigue redirecciones: una redirección sería un fallo del diseño de la API JSON.
 */
class ClienteHttp(private val base: String) {

    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private val jarra = linkedMapOf<String, String>()
    var token: String? = null

    fun valorCookie(nombre: String): String? = jarra[nombre]
    fun cookies(): Map<String, String> = jarra.toMap()
    fun fijarCookie(nombre: String, valor: String) { jarra[nombre] = valor }
    fun olvidarCookie(nombre: String) { jarra.remove(nombre) }

    fun enviar(
        metodo: String,
        ruta: String,
        cuerpo: String? = null,
        csrf: String? = token,
        cabeceras: Map<String, String> = emptyMap(),
        cookiesExtra: Map<String, String> = emptyMap(),
    ): RespuestaHttp {
        val b = HttpRequest.newBuilder(URI.create(base + ruta)).header("Accept", "application/json")
        csrf?.let { b.header("X-XSRF-TOKEN", it) }
        cabeceras.forEach { (n, v) -> b.header(n, v) }
        val galletas = jarra + cookiesExtra
        if (galletas.isNotEmpty()) b.header("Cookie", galletas.entries.joinToString("; ") { "${it.key}=${it.value}" })
        if (cuerpo != null) {
            b.header("Content-Type", "application/json")
            b.method(metodo, HttpRequest.BodyPublishers.ofString(cuerpo))
        } else {
            b.method(metodo, HttpRequest.BodyPublishers.noBody())
        }
        val r = http.send(b.build(), HttpResponse.BodyHandlers.ofString())
        val respuesta = RespuestaHttp(r.statusCode(), r.body(), r.headers().map())
        respuesta.setCookie.forEach(::aplicar)
        return respuesta
    }

    fun get(ruta: String, csrf: String? = token) = enviar("GET", ruta, csrf = csrf)
    fun post(ruta: String, cuerpo: String? = null, csrf: String? = token) = enviar("POST", ruta, cuerpo, csrf)

    fun obtenerToken(): String {
        val r = get("/api/v1/auth/csrf", csrf = null)
        check(r.estado == 200) { "csrf: ${r.estado}" }
        return r.json("$.token").also { token = it }
    }

    private fun aplicar(cabecera: String) {
        val partes = cabecera.split(";").map { it.trim() }
        val (nombre, valor) = partes.first().split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val expira = partes.drop(1).any { it.equals("Max-Age=0", ignoreCase = true) }
        if (expira || valor.isEmpty()) jarra.remove(nombre) else jarra[nombre] = valor
    }
}
