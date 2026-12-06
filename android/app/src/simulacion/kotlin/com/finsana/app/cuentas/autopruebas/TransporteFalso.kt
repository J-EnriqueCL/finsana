package com.finsana.app.cuentas.autopruebas

import com.finsana.app.json.Json
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Supabase SIMULADO para las autopruebas del emulador (solo variante `prueba`; lo instala la actividad de autopruebas, protegida con DUMP). No hay
 * red real ni credenciales reales: usuarios, contraseñas y UID son inventados. Responde a lo mismo que el cliente real usa: `POST /auth/v1/token`,
 * `GET /auth/v1/user` y `POST /auth/v1/logout`, más la ruta del proxy del asistente (sus respuestas las pone la variante `prueba`). Anota solo MÉTODO y RUTA de cada solicitud (nunca correos, contraseñas ni tokens).
 *
 * Usuarios simulados (la contraseña es `clave-ficticia-<letra>`): ana (A), beto (B), nored (la consulta de usuario falla por red), mismatch (la
 * consulta de usuario devuelve OTRO UID), mayus (el UID del inicio de sesión viene en mayúsculas).
 * Usuarios CON SUFIJO NUMÉRICO (etapa 4): `ana<n>@ejemplo.test` (contraseña `clave-ficticia-A`) y `beto<n>@ejemplo.test` (`clave-ficticia-B`) son una cuenta
 * NUEVA y distinta por cada n (UID `cccccccc-0000-4000-8000-1<n con 11 dígitos>` para ana y `…-2<n…>` para beto), de modo que cada ejecución de una prueba de
 * interfaz parte de una base vacía sin borrar nada.
 */
object TransporteFalso : TransporteHttp {
    const val UID_A = "cccccccc-0000-4000-8000-0000000000a1"
    const val UID_B = "cccccccc-0000-4000-8000-0000000000b2"
    const val UID_SIN_RED = "cccccccc-0000-4000-8000-0000000000c3"
    const val UID_DISCORDANTE = "cccccccc-0000-4000-8000-0000000000d4"
    const val UID_OTRO = "cccccccc-0000-4000-8000-0000000000e5"
    const val UID_MAYUS = "CCCCCCCC-0000-4000-8000-0000000000F6"

    private class Usuario(val correo: String, val clave: String, val uidLogin: String, val uidUsuario: String?)

    private val usuarios = listOf(
        Usuario("ana@ejemplo.test", "clave-ficticia-A", UID_A, UID_A),
        Usuario("beto@ejemplo.test", "clave-ficticia-B", UID_B, UID_B),
        Usuario("nored@ejemplo.test", "clave-ficticia-C", UID_SIN_RED, null),
        Usuario("mismatch@ejemplo.test", "clave-ficticia-D", UID_DISCORDANTE, UID_OTRO),
        Usuario("mayus@ejemplo.test", "clave-ficticia-F", UID_MAYUS, UID_MAYUS),
    )

    private val CON_SUFIJO = Regex("^(ana|beto)([0-9]{1,11})@ejemplo[.]test$")

    private fun buscar(correo: Any?, clave: Any?): Usuario? {
        usuarios.firstOrNull { it.correo == correo && it.clave == clave }?.let { return it }
        val m = CON_SUFIJO.matchEntire(correo as? String ?: return null) ?: return null
        val esAna = m.groupValues[1] == "ana"
        if (clave != (if (esAna) "clave-ficticia-A" else "clave-ficticia-B")) return null
        val uid = "cccccccc-0000-4000-8000-" + (if (esAna) "1" else "2") + m.groupValues[2].padStart(11, '0')
        return Usuario(correo as String, clave as String, uid, uid)
    }

    private val sesiones = HashMap<String, Usuario>() // token simulado -> usuario
    private val refrescosUsados = HashSet<String>()

    /** Simula que no hay red SOLO para la renovación (la usan las pruebas de la sesión persistente). */
    @Volatile
    var sinRed = false

    /** Simula que el servicio de derechos (funciones de Supabase) no responde. */
    @Volatile
    var servicioCaido = false

    /** Lo que Google le dice al servicio simulado de TODAS las compras: `normal`, `reembolsado` (reembolso o revocacion) o `en-revision` (contracargo pendiente). */
    @Volatile
    var estadoDeLaCompra = "normal"

    /** Simula que el servidor revoca todos los tokens de renovación. */
    @Volatile
    var revocarRefrescos = false
    private var contador = 0

    /** Solo método y ruta (sin consulta), uno por solicitud. */
    val registro = CopyOnWriteArrayList<String>()

    @Synchronized
    override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
        val ruta = solicitud.url.substringAfter("//").substringAfter('/', "").substringBefore('?')
        registro += "${solicitud.metodo} /$ruta"
        return when {
            solicitud.metodo == "POST" && ruta == "auth/v1/token" && solicitud.url.contains("grant_type=refresh_token") -> renovar(solicitud)
            solicitud.metodo == "POST" && ruta == "auth/v1/token" -> token(solicitud)
            solicitud.metodo == "GET" && ruta == "auth/v1/user" -> usuario(solicitud)
            solicitud.metodo == "POST" && ruta == "functions/v1/verificar" -> verificarCompra(solicitud)
            solicitud.metodo == "POST" && ruta == "functions/v1/consultar" -> consultarDerecho(solicitud)
            solicitud.metodo == "POST" && ruta == "functions/v1/borrar-cuenta" -> borrarCuenta(solicitud)
            solicitud.metodo == "POST" && ruta == "auth/v1/logout" -> RespuestaHttp(204, "")
            solicitud.metodo == "POST" && ruta == "functions/v1/asistente" -> asistente(solicitud)
            else -> RespuestaHttp(404, "{}")
        }
    }

    /**
     * Las respuestas del proxy del asistente SIMULADO: de la pregunta enmascarada al cuerpo de un `200`, o `null`. `null` por omisión: solo la
     * variante `prueba` tiene asistente y la instala (`ProxyAsistenteSimulado`); en `comercialDepuracion` esta ruta responde 404.
     */
    @Volatile
    var respuestasDelAsistente: ((String) -> String?)? = null

    private fun asistente(s: SolicitudHttp): RespuestaHttp {
        val pregunta = (Json.leer(s.cuerpo ?: "{}") as? Map<*, *>)?.get("pregunta") as? String ?: ""
        val cuerpo = if (cuentaDe(s) == null) null else respuestasDelAsistente?.invoke(pregunta)
        return if (cuerpo == null) RespuestaHttp(404, "{}") else RespuestaHttp(200, cuerpo)
    }

    private fun token(s: SolicitudHttp): RespuestaHttp {
        val cuerpo = Json.leer(s.cuerpo ?: "{}") as? Map<*, *>
        val u = buscar(cuerpo?.get("email"), cuerpo?.get("password"))
            ?: return RespuestaHttp(400, """{"error_code":"invalid_credentials"}""")
        if (u.uidLogin in cuentasBorradas) return RespuestaHttp(400, """{"error_code":"invalid_credentials"}""") // la cuenta ya no existe
        val token = "tok-simulado-${++contador}"
        sesiones[token] = u
        return RespuestaHttp(
            200,
            """{"access_token":"$token","refresh_token":"refresco-${u.uidLogin}-${++contador}","token_type":"bearer","expires_in":3600,"user":{"id":"${u.uidLogin}","email":"${u.correo}","identities":[{"provider":"email"}],"app_metadata":{"providers":["email"]}}}""",
        )
    }

    /** Renovación con ROTACIÓN: el token de renovación lleva el UID (así vale aunque el proceso haya muerto) y cada uno sirve una sola vez. */
    private fun renovar(s: SolicitudHttp): RespuestaHttp {
        if (sinRed) throw IOException("sin red (simulada)")
        val refresco = (Json.leer(s.cuerpo ?: "{}") as? Map<*, *>)?.get("refresh_token") as? String
        val uid = refresco?.removePrefix("refresco-")?.substringBeforeLast("-")?.takeIf { refresco.startsWith("refresco-") && it.isNotEmpty() }
        if (revocarRefrescos || uid == null || refresco in refrescosUsados || uid in cuentasBorradas) return RespuestaHttp(400, """{"error_code":"refresh_token_not_found"}""")
        refrescosUsados += refresco!!
        val u = Usuario("renovado@ejemplo.test", "-", uid, uid)
        val acceso = "tok-simulado-${++contador}"
        sesiones[acceso] = u
        return RespuestaHttp(
            200,
            """{"access_token":"$acceso","refresh_token":"refresco-$uid-${++contador}","token_type":"bearer","expires_in":3600,"user":{"id":"$uid","email":"renovado@ejemplo.test"}}""",
        )
    }

    // ------------------------------------------------------------------------------------------------ servicio de derechos SIMULADO
    // Imita lo esencial de servicio-derechos/: una compra pertenece a UNA cuenta; el derecho sale de la hora y el tipo que lleva el token simulado
    // (`tok-<TIPO>-<ms>-<n>`). Nunca recibe ni anota correos, UID ni identificadores.
    private val comprasAtadas = HashMap<String, String>() // token de compra -> cuenta
    private val derechosPorCuenta = HashMap<String, Triple<String?, String?, String?>>() // cuenta -> (compradaEn, suscripcionHasta, ultima)
    private val PATRON_COMPRA = Regex("^tok-(COMPRA_INICIAL|SUSCRIPCION)-([0-9]+)-[0-9]+$")

    private fun cuentaDe(s: SolicitudHttp): String? = sesiones[s.cabeceras["Authorization"]?.removePrefix("Bearer ")]?.uidUsuario ?: sesiones[s.cabeceras["Authorization"]?.removePrefix("Bearer ")]?.uidLogin

    private fun derechoJson(cuenta: String): String {
        val d = derechosPorCuenta[cuenta]
        val reembolsada = estadoDeLaCompra == "reembolsado"
        val compra = d?.first?.let { """{"compradaEn":"$it","reembolsada":$reembolsada}""" } ?: "null"
        val susc = d?.second?.let { """{"estado":"${if (reembolsada) "REEMBOLSADA" else "ACTIVA"}","vigenteHasta":"$it"}""" } ?: "null"
        return """{"compraInicial":$compra,"suscripcion":$susc,"ultimaConfirmacion":"${java.time.Instant.now()}","enRevision":${estadoDeLaCompra == "en-revision"}}"""
    }

    private fun verificarCompra(s: SolicitudHttp): RespuestaHttp {
        if (servicioCaido) throw IOException("el servicio no responde (simulado)")
        val cuenta = cuentaDe(s) ?: return RespuestaHttp(401, """{"codigo":"NO_AUTENTICADO"}""")
        val cuerpo = Json.leer(s.cuerpo ?: "{}") as? Map<*, *> ?: return RespuestaHttp(400, """{"codigo":"CUERPO_INVALIDO"}""")
        val token = cuerpo["tokenDeCompra"] as? String ?: return RespuestaHttp(400, """{"codigo":"CUERPO_INVALIDO"}""")
        val m = PATRON_COMPRA.matchEntire(token) ?: return RespuestaHttp(404, """{"codigo":"COMPRA_NO_ENCONTRADA"}""")
        val dueno = comprasAtadas.getOrPut(token) { cuenta }
        if (dueno != cuenta) return RespuestaHttp(409, """{"codigo":"COMPRA_DE_OTRA_CUENTA"}""")
        val comprada = java.time.Instant.ofEpochMilli(m.groupValues[2].toLong())
        val actual = derechosPorCuenta[cuenta] ?: Triple(null, null, null)
        derechosPorCuenta[cuenta] = if (m.groupValues[1] == "COMPRA_INICIAL") Triple(comprada.toString(), actual.second, null)
        else Triple(actual.first, comprada.plus(java.time.Duration.ofDays(365)).toString(), null)
        return RespuestaHttp(200, derechoJson(cuenta))
    }

    private fun consultarDerecho(s: SolicitudHttp): RespuestaHttp {
        if (servicioCaido) throw IOException("el servicio no responde (simulado)")
        val cuenta = cuentaDe(s) ?: return RespuestaHttp(401, """{"codigo":"NO_AUTENTICADO"}""")
        return RespuestaHttp(200, derechoJson(cuenta))
    }

    /** Cuentas cuyo borrado pidió la app (solo la huella del UID no hace falta: aquí se guarda el UID simulado, nunca un correo). */
    val cuentasBorradas = CopyOnWriteArrayList<String>()

    /** Simula que el borrado de cuenta falla en el servidor (502 `NO_SE_PUDO_BORRAR`). */
    @Volatile
    var fallaElBorrado = false

    private fun borrarCuenta(s: SolicitudHttp): RespuestaHttp {
        if (servicioCaido) throw IOException("el servicio no responde (simulado)")
        val cuenta = cuentaDe(s) ?: return RespuestaHttp(401, """{"codigo":"NO_AUTENTICADO"}""")
        if (fallaElBorrado) return RespuestaHttp(502, """{"codigo":"NO_SE_PUDO_BORRAR"}""")
        derechosPorCuenta.remove(cuenta)
        comprasAtadas.entries.removeIf { it.value == cuenta }
        cuentasBorradas += cuenta
        // la cuenta de Supabase deja de existir: sus sesiones y tokens de renovación dejan de valer
        sesiones.entries.removeIf { it.value.uidUsuario == cuenta || it.value.uidLogin == cuenta }
        return RespuestaHttp(204, "")
    }

    private fun usuario(s: SolicitudHttp): RespuestaHttp {
        val token = s.cabeceras["Authorization"]?.removePrefix("Bearer ")
        val u = sesiones[token] ?: return RespuestaHttp(401, "{}")
        val uid = u.uidUsuario ?: throw IOException("sin red (simulada)")
        return RespuestaHttp(200, """{"id":"$uid","email":"${u.correo}","identities":[{"provider":"email"}]}""")
    }
}
