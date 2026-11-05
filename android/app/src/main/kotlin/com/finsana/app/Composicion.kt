package com.finsana.app

import android.content.Context
import com.finsana.app.respaldo.ArchivosAndroid
import com.finsana.app.datos.Almacen
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ProcesadorPuente
import java.time.Clock
import java.time.ZoneId
import java.util.UUID

/**
 * Raíz de composición de la app: une las piezas una sola vez por proceso. El transporte ([ProcesadorPuente]) no conoce el
 * dominio; el router no conoce Android; el acceso a los datos solo es válido en el hilo de datos.
 */
object Composicion {

    const val ARCHIVO_BD = "finsana.db"

    /** Reglas difusas (copiadas del backend en el build, ver build.gradle.kts). */
    const val RUTA_FCL = "fcl/finsana.fcl"

    /** Zona horaria de negocio: la misma regla del backend (inicial America/Mazatlan). */
    private val ZONA = ZoneId.of("America/Mazatlan")

    val reloj: Clock = Clock.system(ZONA)

    private val tokenCsrf: String = UUID.randomUUID().toString()

    @Volatile
    private var contexto: Context? = null

    fun iniciar(contextoAplicacion: Context) {
        contexto = contextoAplicacion.applicationContext
    }

    /** Se construye de forma perezosa; la base se abre en el primer acceso, que ocurre en el hilo de datos. */
    val servicios: Servicios by lazy {
        val c = checkNotNull(contexto) { "Composicion.iniciar debe llamarse al crear la aplicación" }
        Servicios(
            Almacen(c, ARCHIVO_BD, verificarHilo = EjecutorDatos::exigirHilo), reloj, tokenCsrf,
            c.assets.open(RUTA_FCL).use { it.readBytes() }, c, ArchivosAndroid(c.contentResolver), EjecutorDatos::exigirHilo,
        )
    }

    val procesador: ProcesadorPuente get() = servicios.procesador
}
