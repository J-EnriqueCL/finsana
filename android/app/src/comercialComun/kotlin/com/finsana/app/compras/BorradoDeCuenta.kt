package com.finsana.app.compras

import com.finsana.app.api.LectorCuerpo
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import java.io.File

/*
 * Borrado de la cuenta (alcance B, criterio 20, D18). SOLO en la variante comercial y solo con la capacidad `derechos`.
 *
 *   POST /cuenta/borrar   {"confirmar": true, "borrarDatosLocales": false|true}
 *
 * Qué hace, en este orden:
 *  1. Exige la confirmación explícita (`confirmar: true`) y la elección explícita sobre los datos locales: sin ellas no se llama a nadie.
 *  2. Pide al SERVICIO que borre la cuenta de Supabase y su fila de derechos (la app no puede: borrar un usuario exige privilegios de servidor).
 *  3. Solo si el servicio confirma: cierra la sesión (el token de renovación se borra al empezar el cierre) y, solo si la persona lo eligió, borra DESPUÉS los
 *     datos financieros locales de esa cuenta. Si el servicio no responde o la rechaza, NO cambia nada y se puede reintentar.
 * NO cancela la suscripción de Google Play (se cancela aparte, desde Google Play): la interfaz lo dice antes de confirmar. El servicio nunca tuvo datos financieros.
 */
class BorradoDeCuenta(
    private val servicio: ClienteDelServicio,
    /** Se llama UNA vez, con el servicio ya confirmado: cierra la sesión y, si [borrarDatosLocales], borra lo local tras cerrar la cuenta. */
    private val alBorrarse: (borrarDatosLocales: Boolean) -> Unit,
) {
    fun borrar(borrarDatosLocales: Boolean): ResultadoDeBorrado {
        val r = servicio.borrarCuenta()
        if (r === ResultadoDeBorrado.Borrada) alBorrarse(borrarDatosLocales)
        return r
    }
}

fun rutasDeCuenta(borrado: BorradoDeCuenta): List<Ruta> = listOf(
    Ruta("POST", "/cuenta/borrar") { p ->
        val l = LectorCuerpo(p.solicitud.cuerpo, setOf("confirmar", "borrarDatosLocales"))
        val confirmar = l.booleano("confirmar")
        val datos = l.booleano("borrarDatosLocales") // sin valor por omisión: la elección sobre los datos es explícita
        l.cerrar()
        if (confirmar != true) return@Ruta Respuesta.error(409, "CONFIRMACION_REQUERIDA", "Para borrar la cuenta hay que confirmarlo de forma explícita")
        when (val r = borrado.borrar(datos == true)) {
            ResultadoDeBorrado.Borrada -> Respuesta.ok(mapOf("borrada" to true, "datosLocales" to if (datos == true) "BORRADOS" else "CONSERVADOS"))
            is ResultadoDeBorrado.Rechazada -> Respuesta.error(409, r.codigo, "El servicio no pudo borrar la cuenta")
            ResultadoDeBorrado.NoDisponible -> Respuesta.error(503, "SERVICIO_NO_DISPONIBLE", "No se pudo borrar la cuenta ahora. No se cambió nada: inténtalo de nuevo con conexión")
            ResultadoDeBorrado.SinSesion -> Respuesta.error(409, "SIN_SESION", "La sesión ya no es válida. Inicia sesión de nuevo para borrar la cuenta")
        }
    },
)

/**
 * Los datos de UNA cuenta en el teléfono: su base de SQLite (con sus archivos auxiliares) y todo archivo suyo en las carpetas de la variante (derecho firmado,
 * oferta, recordatorios de exportación), que se reconocen porque llevan la huella de la cuenta en el nombre. NUNCA toca lo de otra cuenta, ni la sesión
 * guardada, ni los archivos que la persona exportó a otro lugar. Se llama con la cuenta YA cerrada.
 */
object DatosLocalesDeCuenta {
    /** Devuelve `true` si no quedó nada de esa cuenta. */
    fun borrar(directorioDeBases: File, carpetaDeLaVariante: File, huella: String, nombreDeBase: String): Boolean {
        require(huella.matches(Regex("[0-9a-f]{64}"))) { "huella no válida" }
        var todo = true
        directorioDeBases.listFiles()?.filter { it.isFile && (it.name == nombreDeBase || it.name.startsWith("$nombreDeBase-") || it.name.startsWith("$nombreDeBase.")) }
            ?.forEach { if (!it.delete()) todo = false }
        carpetaDeLaVariante.walkBottomUp().filter { it.isFile && it.name.contains(huella) }.forEach { if (!it.delete()) todo = false }
        return todo
    }
}
