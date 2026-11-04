package com.finsana.api

import com.jayway.jsonpath.JsonPath
import jakarta.servlet.http.Cookie
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.util.concurrent.ThreadLocalRandom

/**
 * Simula lo que hace un navegador con la API sobre MockMvc, sin atajos de autenticación: guarda y reenvía las cookies
 * (`XSRF-TOKEN`), arrastra la sesión HTTP que crea el servidor y guarda el token CSRF "en memoria", como haría React.
 *
 * - [token] es lo que el cliente mandaría en `X-XSRF-TOKEN`; se pasa explícitamente (`csrf = ...`) para probar tokens
 *   viejos, ajenos o ausentes.
 * - Cada navegador usa su propia dirección remota para que los límites de intentos (en memoria y compartidos por el
 *   contexto de Spring de la suite) no se mezclen entre pruebas.
 *
 * La cookie de sesión como tal solo existe con un servidor real (MockMvc no ejecuta Tomcat): sus atributos se prueban en
 * `AutenticacionServidorRealTest`.
 */
class Navegador(private val mvc: MockMvc, val ip: String = ipAleatoria()) {

    private val galletas = linkedMapOf<String, String>()
    var sesion: MockHttpSession? = null
    var token: String? = null
    var ultimasCabecerasSetCookie: List<String> = emptyList()
        private set
    var ultimaRespuesta: MvcResult? = null
        private set

    fun galleta(nombre: String): String? = galletas[nombre]

    /** Simula que el navegador pierde o borra una cookie. */
    fun olvidarGalleta(nombre: String) {
        galletas.remove(nombre)
    }

    /** Simula una cookie fijada por otro origen o un valor manipulado. */
    fun fijarGalleta(nombre: String, valor: String) {
        galletas[nombre] = valor
    }

    fun enviar(
        metodo: HttpMethod,
        ruta: String,
        cuerpo: String? = null,
        csrf: String? = token,
        cabeceras: Map<String, String> = emptyMap(),
        accept: String = MediaType.APPLICATION_JSON_VALUE,
    ): MvcResult {
        val b = request(metodo, ruta).header("Accept", accept).with { it.remoteAddr = ip; it }
        galletas.forEach { (n, v) -> b.cookie(Cookie(n, v)) }
        sesion?.let { b.session(it) }
        csrf?.let { b.header("X-XSRF-TOKEN", it) }
        cuerpo?.let { b.contentType(MediaType.APPLICATION_JSON).content(it) }
        cabeceras.forEach { (n, v) -> b.header(n, v) }

        val resultado = mvc.perform(b).andReturn()
        ultimaRespuesta = resultado

        ultimasCabecerasSetCookie = resultado.response.getHeaders("Set-Cookie").toList()
        ultimasCabecerasSetCookie.forEach(::aplicar)
        sesion = resultado.request.getSession(false) as? MockHttpSession
        return resultado
    }

    fun get(ruta: String, csrf: String? = token) = enviar(HttpMethod.GET, ruta, csrf = csrf)
    fun post(ruta: String, cuerpo: String? = null, csrf: String? = token) = enviar(HttpMethod.POST, ruta, cuerpo, csrf)

    /** `GET /auth/csrf`: el cliente guarda el token en memoria. */
    fun obtenerToken(): String {
        val r = get("/api/v1/auth/csrf", csrf = null)
        check(r.response.status == 200) { "No se pudo obtener el token CSRF: ${r.response.status}" }
        return JsonPath.read<String>(r.response.contentAsString, "$.token").also { token = it }
    }

    fun registrar(email: String, password: String, nombre: String = "Prueba") =
        post("/api/v1/auth/registro", cuerpoJson("email" to email, "password" to password, "nombre" to nombre))

    fun iniciarSesion(email: String, password: String) =
        post("/api/v1/auth/login", cuerpoJson("email" to email, "password" to password))

    fun cerrarSesion() = post("/api/v1/auth/logout")

    private fun aplicar(cabecera: String) {
        val partes = cabecera.split(";").map { it.trim() }
        val (nombre, valor) = partes.first().split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val expira = partes.drop(1).any { it.equals("Max-Age=0", ignoreCase = true) }
        if (expira || valor.isEmpty()) galletas.remove(nombre) else galletas[nombre] = valor
    }

    companion object {
        fun ipAleatoria(): String = ThreadLocalRandom.current().let { "10.${it.nextInt(256)}.${it.nextInt(256)}.${it.nextInt(1, 255)}" }

        fun cuerpoJson(vararg campos: Pair<String, String?>): String = campos.joinToString(",", "{", "}") { (k, v) ->
            "\"$k\":" + (v?.let { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" } ?: "null")
        }
    }
}
