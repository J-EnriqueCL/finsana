package com.finsana.app.prueba

import com.finsana.app.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.SSLException

/*
 * PRUEBA TÉCNICA de acceso con Supabase Auth (solo variante `prueba`). No es el acceso definitivo de FinSana, no protege rutas ni datos y
 * no sincroniza nada. Contrato verificado en el OpenAPI y el código oficial de supabase/auth:
 *   - POST {url}/auth/v1/token?grant_type=password  — clave PUBLISHABLE en `apikey`; cuerpo {email, password}.
 *   - POST {url}/auth/v1/token?grant_type=id_token  — clave PUBLISHABLE en `apikey`; cuerpo {provider:"google", id_token, nonce}. El nonce que
 *     se envía aquí es el ORIGINAL; el servidor lo cifra con SHA-256 y lo compara con el `nonce` del token (que Google recibió ya cifrado).
 *     El `aud` del token debe estar entre los Client IDs configurados en el proveedor Google de Supabase.
 *   - POST {url}/auth/v1/logout?scope=local         — apikey + `Authorization: Bearer <token de acceso DEL USUARIO>`; 204 si se cerró.
 * La clave publishable NO es un JWT y nunca se envía como `Authorization`. Nada de esto se escribe en el registro del sistema.
 */

enum class ProblemaConfig { AUSENTE, URL_NO_SEGURA, CLAVE_SECRETA }

/** URL del proyecto y clave pública. `toString` no incluye la clave. */
class ConfigSupabase(url: String, clavePublica: String) {
    val url: String = url.trim().trimEnd('/')
    internal val clave: String = clavePublica.trim()

    /** `null` = configuración utilizable. */
    fun problema(): ProblemaConfig? = when {
        url.isEmpty() || clave.isEmpty() -> ProblemaConfig.AUSENTE
        !url.startsWith("https://") -> ProblemaConfig.URL_NO_SEGURA
        clave.startsWith("sb_secret_") || esServiceRole(clave) -> ProblemaConfig.CLAVE_SECRETA
        else -> null
    }

    override fun toString() = "ConfigSupabase(url=$url, clave=<oculta>)"

    private fun esServiceRole(c: String): Boolean = runCatching {
        String(java.util.Base64.getUrlDecoder().decode(c.split('.')[1]), Charsets.UTF_8).contains("\"service_role\"")
    }.getOrDefault(false)
}

enum class ProblemaGoogle { AUSENTE, FORMATO }

/** ID de cliente WEB de Google (identificador público, no un secreto). */
class ConfigGoogle(webClientId: String) {
    val webClientId: String = webClientId.trim()

    fun problema(): ProblemaGoogle? = when {
        webClientId.isEmpty() -> ProblemaGoogle.AUSENTE
        !webClientId.endsWith(".apps.googleusercontent.com") || webClientId.any { it.isWhitespace() || it == '"' } -> ProblemaGoogle.FORMATO
        else -> null
    }
}

// ---------------------------------------------------------------------------------------------------------- nonce

/**
 * Nonce NUEVO por intento, como en el ejemplo documentado de Supabase para Android: un valor aleatorio original (UUID) y su SHA-256 en
 * hexadecimal. A Google se le da el CIFRADO; a Supabase el ORIGINAL. Ninguno se guarda ni se registra.
 */
class NonceGoogle private constructor(val original: String, val cifrado: String) {
    override fun toString() = "NonceGoogle"

    companion object {
        fun nuevo(): NonceGoogle {
            val original = UUID.randomUUID().toString()
            return NonceGoogle(original, sha256Hex(original))
        }

        fun sha256Hex(texto: String): String =
            MessageDigest.getInstance("SHA-256").digest(texto.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

// ---------------------------------------------------------------------------------------------------------- transporte

/** `toString` no incluye ni encabezados ni cuerpo (llevan la clave, el token, el ID token o la contraseña). */
class SolicitudHttp(val metodo: String, val url: String, val cabeceras: Map<String, String>, val cuerpo: String?) {
    override fun toString() = "SolicitudHttp($metodo ${url.substringBefore('?')})"
}

class RespuestaHttp(val estado: Int, val cuerpo: String) {
    override fun toString() = "RespuestaHttp($estado)"
}

fun interface TransporteHttp {
    /** Lanza [IOException] si no hay respuesta (sin red, tiempo agotado, fallo TLS...). */
    @Throws(IOException::class)
    fun enviar(solicitud: SolicitudHttp): RespuestaHttp
}

/** HTTP real con tiempos de espera, sin redirecciones ni caché. Se usa SIEMPRE fuera del hilo principal. */
class TransporteUrlConnection(
    private val conexionMs: Int = 10_000,
    private val lecturaMs: Int = 15_000,
    private val maxBytesRespuesta: Int = 64 * 1024,
) : TransporteHttp {
    override fun enviar(solicitud: SolicitudHttp): RespuestaHttp {
        if (!solicitud.url.startsWith("https://")) throw IOException("solo https")
        val c = URL(solicitud.url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = solicitud.metodo
            c.connectTimeout = conexionMs
            c.readTimeout = lecturaMs
            c.instanceFollowRedirects = false
            c.useCaches = false
            solicitud.cabeceras.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (solicitud.cuerpo != null) {
                c.doOutput = true
                c.outputStream.use { it.write(solicitud.cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val estado = c.responseCode
            val flujo = if (estado >= 400) c.errorStream else c.inputStream
            return RespuestaHttp(estado, flujo?.use { leerLimitado(it) } ?: "")
        } finally {
            c.disconnect()
        }
    }

    private fun leerLimitado(f: InputStream): String {
        val salida = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (salida.size() < maxBytesRespuesta) {
            val n = f.read(buffer)
            if (n < 0) break
            salida.write(buffer, 0, minOf(n, maxBytesRespuesta - salida.size()))
        }
        return salida.toString(Charsets.UTF_8.name())
    }
}

// ---------------------------------------------------------------------------------------------------------- resultados

enum class DetalleConexion(val texto: String) {
    TIEMPO("tiempo de espera agotado"),
    SERVIDOR("no se pudo resolver el servidor"),
    CONECTAR("no se pudo conectar"),
    SEGURA("falló la conexión segura"),
    OTRO("error de red"),
}

/**
 * Sesión SOLO en memoria. El token no se escribe en preferencias, archivos, estado guardado ni registros. [olvidar] suelta la referencia;
 * eso NO garantiza el borrado físico de la memoria (la cadena puede seguir en el montón hasta que se recolecte).
 */
class SesionEnMemoria internal constructor(token: String?, refresco: String? = null) {
    @Volatile
    private var token: String? = token

    @Volatile
    private var refresco: String? = refresco
    internal fun token(): String? = token

    /** El token de renovación (solo la variante comercial lo guarda, cifrado; `prueba` lo conserva únicamente en memoria). */
    internal fun refresco(): String? = refresco

    /** Tras una renovación con rotación: los dos tokens cambian. */
    internal fun actualizar(nuevoToken: String, nuevoRefresco: String) {
        token = nuevoToken
        refresco = nuevoRefresco
    }

    fun olvidar() {
        token = null
        refresco = null
    }

    override fun toString() = "SesionEnMemoria"
}

/**
 * Métodos de acceso vinculados al usuario (p. ej. «email», «google»). [confirmadas] = `true` solo si salen de una consulta
 * `GET /auth/v1/user` que el servidor respondió; si no, es una lista de RESPALDO armada con lo que traía la respuesta del inicio de
 * sesión y NO está confirmada por el servidor (esa respuesta puede traer las identidades sin actualizar tras una vinculación).
 */
class IdentidadesUsuario(val proveedores: List<String>, val confirmadas: Boolean, val uidConfirmado: String? = null) {
    // [uidConfirmado] = el id que devolvió GET /auth/v1/user (null si esa consulta falló): se contrasta con el UID del inicio de sesión. No se imprime.
    override fun toString() = "IdentidadesUsuario(${proveedores.size}, confirmadas=$confirmadas)"
}

sealed interface ResultadoAcceso {
    /** `uid` e `identidades` se muestran para comprobar la vinculación; no son secretos. */
    class Exito(val sesion: SesionEnMemoria, val correo: String?, val uid: String?, val identidades: IdentidadesUsuario) : ResultadoAcceso {
        override fun toString() = "Exito"
    }

    class SinConfiguracion(val problema: ProblemaConfig) : ResultadoAcceso
    class SinConfiguracionGoogle(val problema: ProblemaGoogle) : ResultadoAcceso
    class SinConexion(val detalle: DetalleConexion) : ResultadoAcceso

    /** El servicio respondió y rechazó la autenticación (400/401/403/422). `codigo` solo si es uno de los códigos conocidos. */
    class Rechazado(val estado: Int, val codigo: String?) : ResultadoAcceso
    object LimiteDeIntentos : ResultadoAcceso
    class ErrorServicio(val estado: Int) : ResultadoAcceso
    class Inesperado(val estado: Int) : ResultadoAcceso
}

/** Resultado de renovar la sesión con el token de renovación. */
sealed interface ResultadoRenovacion {
    class Renovada(val acceso: String, val refresco: String, val uid: String?) : ResultadoRenovacion {
        override fun toString() = "Renovada"
    }

    /** El servidor rechazó el token (revocado, ya usado o desconocido). */
    object Rechazada : ResultadoRenovacion

    class SinConexion(val detalle: DetalleConexion) : ResultadoRenovacion
    class Temporal(val estado: Int?) : ResultadoRenovacion
}

sealed interface ResultadoCierre {
    /** El servidor confirmó el cierre (alcance local). */
    object Confirmado : ResultadoCierre

    /** El servidor ya no reconocía el token (401/403/404): la sesión no estaba activa allí. */
    object YaNoEraValida : ResultadoCierre

    /** No se pudo confirmar el cierre remoto. La sesión en memoria se borró de todos modos. */
    class NoConfirmado(val conexion: DetalleConexion?, val estado: Int?) : ResultadoCierre
}

/** Lo que ocurre ANTES de Supabase, en Google / Credential Manager. Ninguno de estos casos prueba ni refuta el control de acceso del servidor. */
sealed interface ResultadoGoogle {
    class Token(val idToken: String) : ResultadoGoogle {
        override fun toString() = "Token"
    }

    object Cancelado : ResultadoGoogle
    object SinCredencial : ResultadoGoogle
    object SinServiciosGoogle : ResultadoGoogle
    object Interrumpido : ResultadoGoogle
    class Otro(val tipo: String) : ResultadoGoogle
}

// ---------------------------------------------------------------------------------------------------------- cliente

class SupabaseAuthPrueba(private val config: ConfigSupabase, private val http: TransporteHttp) {

    fun iniciarSesion(correo: String, contrasena: String): ResultadoAcceso {
        config.problema()?.let { return ResultadoAcceso.SinConfiguracion(it) }
        return pedirSesion(
            "${config.url}/auth/v1/token?grant_type=password",
            Json.escribir(mapOf("email" to correo.trim(), "password" to contrasena)),
        )
    }

    /**
     * Intercambia un ID token de Google por una sesión de Supabase. [nonceOriginal] es el valor SIN cifrar (el servidor lo cifra y lo compara
     * con el del token). Si la cuenta no está invitada y el registro está cerrado, el servidor responde 422 `signup_disabled`.
     */
    fun iniciarSesionConGoogle(idToken: String, nonceOriginal: String): ResultadoAcceso {
        config.problema()?.let { return ResultadoAcceso.SinConfiguracion(it) }
        return pedirSesion(
            "${config.url}/auth/v1/token?grant_type=id_token",
            Json.escribir(mapOf("provider" to "google", "id_token" to idToken, "nonce" to nonceOriginal)),
        )
    }

    /**
     * Renueva la sesión con el token de renovación (`grant_type=refresh_token`). Supabase ROTA el token: la respuesta trae uno nuevo y el anterior deja de
     * valer. Solo un rechazo explícito (400/401/403/422) es [ResultadoRenovacion.Rechazada]; la red caída o un 429/5xx no invalidan la sesión.
     */
    fun renovar(refresco: String): ResultadoRenovacion {
        config.problema()?.let { return ResultadoRenovacion.Temporal(null) }
        val solicitud = SolicitudHttp(
            "POST", "${config.url}/auth/v1/token?grant_type=refresh_token",
            mapOf("apikey" to config.clave, "Content-Type" to "application/json", "Accept" to "application/json"),
            Json.escribir(mapOf("refresh_token" to refresco)),
        )
        val r = try {
            http.enviar(solicitud)
        } catch (e: IOException) {
            return ResultadoRenovacion.SinConexion(detalle(e))
        }
        return when (r.estado) {
            200 -> {
                val m = try { Json.leer(r.cuerpo) as? Map<*, *> } catch (e: Exception) { null }
                val acceso = (m?.get("access_token") as? String)?.takeIf { it.isNotEmpty() }
                val nuevo = (m?.get("refresh_token") as? String)?.takeIf { it.isNotEmpty() }
                if (acceso == null || nuevo == null) ResultadoRenovacion.Temporal(r.estado)
                else ResultadoRenovacion.Renovada(acceso, nuevo, ((m["user"] as? Map<*, *>)?.get("id") as? String)?.takeIf { UID.matches(it) })
            }
            400, 401, 403, 422 -> ResultadoRenovacion.Rechazada
            else -> ResultadoRenovacion.Temporal(r.estado)
        }
    }

    /**
     * Cierre remoto de MEJOR ESFUERZO de una sesión: con el token de acceso si lo hay; si solo hay token de renovación (sesión restaurada sin red), primero
     * lo renueva para obtener uno. Nunca lanza. El borrado local lo hace quien llama, antes y sin esperar a la red.
     */
    fun cerrarSesionRemota(acceso: String?, refresco: String?): ResultadoCierre {
        var a = acceso?.takeIf { it.isNotEmpty() }
        if (a == null && refresco != null) a = (renovar(refresco) as? ResultadoRenovacion.Renovada)?.acceso
        return if (a == null) ResultadoCierre.NoConfirmado(null, null) else cerrarSesion(a)
    }

    private fun pedirSesion(url: String, cuerpo: String): ResultadoAcceso {
        val solicitud = SolicitudHttp(
            "POST", url,
            mapOf("apikey" to config.clave, "Content-Type" to "application/json", "Accept" to "application/json"),
            cuerpo,
        )
        val r = try {
            http.enviar(solicitud)
        } catch (e: IOException) {
            return ResultadoAcceso.SinConexion(detalle(e))
        }
        return when (r.estado) {
            200 -> interpretarExito(r)
            400, 401, 403, 422 -> ResultadoAcceso.Rechazado(r.estado, codigoConocido(r.cuerpo))
            429 -> ResultadoAcceso.LimiteDeIntentos
            in 500..599 -> ResultadoAcceso.ErrorServicio(r.estado)
            else -> ResultadoAcceso.Inesperado(r.estado)
        }
    }

    /**
     * Cierre con alcance LOCAL explícito (`scope=local`): no cierra las demás sesiones de la misma persona. Lleva el token de acceso del
     * usuario en `Authorization`; la clave publishable va solo en `apikey`. Quien llama ya borró su sesión en memoria.
     */
    fun cerrarSesion(tokenDeAcceso: String): ResultadoCierre {
        if (config.problema() != null) return ResultadoCierre.NoConfirmado(null, null)
        val solicitud = SolicitudHttp(
            "POST",
            "${config.url}/auth/v1/logout?scope=local",
            mapOf("apikey" to config.clave, "Authorization" to "Bearer $tokenDeAcceso", "Accept" to "application/json"),
            null,
        )
        val r = try {
            http.enviar(solicitud)
        } catch (e: IOException) {
            return ResultadoCierre.NoConfirmado(detalle(e), null)
        }
        return when (r.estado) {
            204, 200 -> ResultadoCierre.Confirmado
            401, 403, 404 -> ResultadoCierre.YaNoEraValida
            else -> ResultadoCierre.NoConfirmado(null, r.estado)
        }
    }

    private fun interpretarExito(r: RespuestaHttp): ResultadoAcceso {
        val mapa = try {
            Json.leer(r.cuerpo) as? Map<*, *>
        } catch (e: Exception) {
            null
        }
        val token = (mapa?.get("access_token") as? String)?.takeIf { it.isNotEmpty() }
            ?: return ResultadoAcceso.Inesperado(r.estado)
        val usuario = mapa["user"] as? Map<*, *>
        val correo = usuario?.get("email") as? String
        val uid = (usuario?.get("id") as? String)?.takeIf { UID.matches(it) }
        // La sesión ya está obtenida: si la consulta de identidades falla, se conserva y se muestra la lista de respaldo SIN confirmar.
        val refresco = (mapa["refresh_token"] as? String)?.takeIf { it.isNotEmpty() }
        return ResultadoAcceso.Exito(SesionEnMemoria(token, refresco), correo, uid, confirmarIdentidades(token, respaldo = proveedoresDeRespuesta(usuario)))
    }

    /**
     * Lee las identidades REALES del usuario con `GET /auth/v1/user` (apikey publishable + token de acceso DEL USUARIO en `Authorization`).
     * Si falla por cualquier causa (red, estado distinto de 200, cuerpo ilegible o sin identidades), devuelve [respaldo] marcado como no confirmado.
     */
    private fun confirmarIdentidades(tokenDeAcceso: String, respaldo: List<String>): IdentidadesUsuario {
        val sinConfirmar = IdentidadesUsuario(respaldo, confirmadas = false)
        val solicitud = SolicitudHttp(
            "GET",
            "${config.url}/auth/v1/user",
            mapOf("apikey" to config.clave, "Authorization" to "Bearer $tokenDeAcceso", "Accept" to "application/json"),
            null,
        )
        val r = try {
            http.enviar(solicitud)
        } catch (e: IOException) {
            return sinConfirmar
        }
        if (r.estado != 200) return sinConfirmar
        val usuario = try {
            Json.leer(r.cuerpo) as? Map<*, *>
        } catch (e: Exception) {
            null
        }
        val deServidor = proveedoresDeIdentidades(usuario)
        val uidServidor = (usuario?.get("id") as? String)?.takeIf { UID.matches(it) }
        return if (deServidor.isNotEmpty()) IdentidadesUsuario(deServidor, confirmadas = true, uidConfirmado = uidServidor)
        else IdentidadesUsuario(respaldo, confirmadas = false, uidConfirmado = uidServidor)
    }

    /** De la respuesta del INICIO DE SESIÓN: unión de `identities` y `app_metadata.providers` (puede estar desactualizada). Solo nombres cortos. */
    private fun proveedoresDeRespuesta(usuario: Map<*, *>?): List<String> {
        val deMetadatos = ((usuario?.get("app_metadata") as? Map<*, *>)?.get("providers") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        return (proveedoresDeIdentidades(usuario) + deMetadatos).filter { PROVEEDOR.matches(it) }.distinct().take(6)
    }

    private fun proveedoresDeIdentidades(usuario: Map<*, *>?): List<String> =
        ((usuario?.get("identities") as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.get("provider") as? String } ?: emptyList())
            .filter { PROVEEDOR.matches(it) }.distinct().take(6)

    /** Solo se reconocen códigos de una lista cerrada; nada más del cuerpo de error llega a la interfaz. */
    private fun codigoConocido(cuerpo: String): String? {
        val codigo = try {
            ((Json.leer(cuerpo) as? Map<*, *>)?.get("error_code")) as? String
        } catch (e: Exception) {
            null
        }
        return codigo?.takeIf { it in CODIGOS_CONOCIDOS }
    }

    private fun detalle(e: IOException): DetalleConexion = when (e) {
        is SocketTimeoutException -> DetalleConexion.TIEMPO
        is UnknownHostException -> DetalleConexion.SERVIDOR
        is ConnectException, is NoRouteToHostException -> DetalleConexion.CONECTAR
        is SSLException -> DetalleConexion.SEGURA
        else -> DetalleConexion.OTRO
    }

    private companion object {
        val CODIGOS_CONOCIDOS = setOf("invalid_credentials", "email_not_confirmed", "signup_disabled", "provider_email_needs_verification", "user_banned")
        val UID = Regex("[0-9a-fA-F-]{8,64}")
        val PROVEEDOR = Regex("[a-z_]{2,24}")
    }
}

// ---------------------------------------------------------------------------------------------------------- mensajes

/** Textos para la persona usuaria. Nunca incluyen contraseña, tokens, ID tokens ni cuerpos de respuesta. */
object MensajesPrueba {
    private const val NO_PRUEBA_CONTROL = "Esto NO demuestra ni refuta el control de acceso del servidor."

    fun acceso(r: ResultadoAcceso, viaGoogle: Boolean = false): String = when (r) {
        is ResultadoAcceso.Exito -> exito(r, viaGoogle)
        is ResultadoAcceso.SinConfiguracion -> configuracion(r.problema)
        is ResultadoAcceso.SinConfiguracionGoogle -> configuracionGoogle(r.problema)
        is ResultadoAcceso.SinConexion -> "Problema de conexión (${r.detalle.texto}). No se inició sesión."
        is ResultadoAcceso.Rechazado -> when (r.codigo) {
            "invalid_credentials" -> "Autenticación rechazada: correo o contraseña incorrectos."
            "email_not_confirmed" -> "Autenticación rechazada: el correo todavía no está confirmado."
            "signup_disabled" ->
                "Rechazo del servidor de Supabase (HTTP ${r.estado}, signup_disabled): esta cuenta no está invitada y el registro está cerrado. " +
                    "Este rechazo SÍ lo emitió el servidor. No se creó sesión."
            "provider_email_needs_verification" ->
                "Rechazo del servidor de Supabase (HTTP ${r.estado}): el correo de esta identidad necesita verificación. No se creó sesión."
            "user_banned" -> "Rechazo del servidor de Supabase (HTTP ${r.estado}): el usuario está bloqueado. No se creó sesión."
            else -> "Autenticación rechazada por el servicio (HTTP ${r.estado}). No se creó sesión."
        }
        ResultadoAcceso.LimiteDeIntentos -> "Demasiados intentos. Espera unos minutos antes de volver a probar."
        is ResultadoAcceso.ErrorServicio -> "Error del servicio de Supabase (HTTP ${r.estado}). Inténtalo más tarde."
        is ResultadoAcceso.Inesperado -> "Respuesta inesperada del servicio (HTTP ${r.estado}). No se inició sesión."
    }

    private fun exito(r: ResultadoAcceso.Exito, viaGoogle: Boolean): String = buildString {
        append("Sesión iniciada")
        r.correo?.let { append(" como $it") }
        append(".")
        r.uid?.let { append("\nUID: $it") }
        val lista = r.identidades.proveedores.joinToString(", ")
        when {
            r.identidades.confirmadas -> append("\nMétodos vinculados (confirmados por el servidor): $lista")
            lista.isNotEmpty() -> append("\nMétodos vinculados (lista no confirmada: no se pudo consultar al servidor): $lista")
            else -> append("\nMétodos vinculados: no disponibles (no se pudo consultar al servidor).")
        }
        append("\nSolo vive en la memoria de esta pantalla; esta prueba no protege tus datos.")
        if (viaGoogle) {
            append("\nSi esta cuenta de Google NO es la invitada, es un incidente de control de acceso: detén las pruebas y repórtalo.")
        }
    }

    fun cierre(c: ResultadoCierre): String = when (c) {
        ResultadoCierre.Confirmado -> "Sesión cerrada en este dispositivo y confirmada por el servicio."
        ResultadoCierre.YaNoEraValida -> "Sesión cerrada aquí. El servicio ya no la reconocía como activa."
        is ResultadoCierre.NoConfirmado -> "Sesión cerrada aquí, pero no se pudo confirmar el cierre remoto" + when {
            c.conexion != null -> " (${c.conexion.texto})."
            c.estado != null -> " (HTTP ${c.estado})."
            else -> "."
        }
    }

    /** Fallos de Google / Credential Manager: ocurren antes de hablar con Supabase, así que no se envía nada al servidor. */
    fun google(g: ResultadoGoogle): String = when (g) {
        is ResultadoGoogle.Token -> "Cuenta de Google elegida. Verificando con Supabase…"
        ResultadoGoogle.Cancelado -> "Elección de cuenta cancelada. No se envió nada a Supabase y no hay sesión. $NO_PRUEBA_CONTROL"
        ResultadoGoogle.SinCredencial ->
            "Google no entregó ninguna credencial: puede no haber una cuenta de Google en el teléfono, o la huella SHA-1 o el ID de cliente " +
                "configurados no coinciden. No se envió nada a Supabase. $NO_PRUEBA_CONTROL"
        ResultadoGoogle.SinServiciosGoogle ->
            "Este teléfono no ofrece los servicios de Google necesarios para el acceso. No se envió nada a Supabase. $NO_PRUEBA_CONTROL"
        ResultadoGoogle.Interrumpido -> "El acceso con Google se interrumpió. No se envió nada a Supabase y no hay sesión. $NO_PRUEBA_CONTROL"
        is ResultadoGoogle.Otro -> "Google no pudo completar la elección de cuenta (${g.tipo}). No se envió nada a Supabase. $NO_PRUEBA_CONTROL"
    }

    fun configuracion(p: ProblemaConfig): String = when (p) {
        ProblemaConfig.AUSENTE ->
            "Falta configurar Supabase en esta compilación: define supabase.url y supabase.publishableKey en android/local.properties y vuelve a compilar."
        ProblemaConfig.URL_NO_SEGURA -> "La URL de Supabase configurada no es válida: debe empezar por https://."
        ProblemaConfig.CLAVE_SECRETA ->
            "La clave configurada parece una clave secreta. No se usa: configura solo la clave publishable (o anon)."
    }

    fun configuracionGoogle(p: ProblemaGoogle): String = when (p) {
        ProblemaGoogle.AUSENTE ->
            "Falta el ID de cliente Web de Google en esta compilación: define supabase.googleWebClientId en android/local.properties y vuelve a compilar."
        ProblemaGoogle.FORMATO -> "El ID de cliente Web de Google configurado no tiene el formato esperado (termina en .apps.googleusercontent.com)."
    }

    /** Texto del cierre: resultado de Supabase cuando está, y el estado de la limpieza de Credential Manager (con su límite de espera). */
    fun cierreCompleto(v: VistaCierre): String {
        val remoto = when {
            v.remotoPendiente -> "Cerrando sesión…"
            v.remoto != null -> cierre(v.remoto)
            else -> "Sesión cerrada aquí."
        }
        val credenciales = when (v.limpieza) {
            EstadoLimpieza.NO_INICIADA -> null
            EstadoLimpieza.EN_CURSO -> "Limpiando el estado de Credential Manager…"
            EstadoLimpieza.LIMPIA -> "Podrás elegir otra cuenta de Google."
            EstadoLimpieza.FALLIDA ->
                "No se pudo limpiar el estado de Credential Manager: el selector podría ofrecer de nuevo la cuenta anterior."
            EstadoLimpieza.SIN_CONFIRMAR ->
                "No se pudo confirmar la limpieza de Credential Manager en ${CoordinadorCierre.LIMITE_LIMPIEZA_MS / 1000} segundos: " +
                    "el selector podría ofrecer de nuevo la cuenta anterior."
        }
        return listOfNotNull(remoto, credenciales).joinToString("\n")
    }
}
