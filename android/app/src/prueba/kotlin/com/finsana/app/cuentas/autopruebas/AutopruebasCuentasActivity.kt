package com.finsana.app.cuentas.autopruebas

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import com.finsana.app.Composicion
import com.finsana.app.sesion.SesionPrueba
import com.finsana.app.sesion.VariantePrueba
import com.finsana.app.transporte.EjecutorDatos
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException

/**
 * Autopruebas del emulador de las etapas 2, 2.1 y 3 (solo variante `prueba`). Escribe el informe en `files/autopruebas-cuentas.txt` y en el
 * registro con la etiqueta `FinSanaCuentas`. NO tiene icono ni filtros de intención: se exporta PROTEGIDA con `android.permission.DUMP` (solo el
 * shell de adb la posee), así que no se activa desde la interfaz ni desde otras apps. Usa UIDs y usuarios SIMULADOS; comprueba la huella de
 * `finsana.db` antes y después de cada caso (nunca la abre).
 *
 * Modos (extra `modo`):
 *  - sin extra: ejecuta todos los casos. `adb shell am start -n com.finsana.app.prueba/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`.
 *  - `transporte-falso`: instala un Supabase SIMULADO en este proceso (para las pruebas de interfaz de la sesión: sin red real ni credenciales).
 *  - `estado`: escribe `files/estado-sesion.txt` con el estado de la sesión, sin UID, tokens ni correos.
 */
class AutopruebasCuentasActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        when (intent?.getStringExtra("modo")) {
            "transporte-falso" -> {
                SesionPrueba.iniciar(applicationContext)
                TransporteFalso.respuestasDelAsistente = ProxyAsistenteSimulado
                VariantePrueba.transporteDePrueba = TransporteFalso
                TransporteFalso.registro.clear()
                Log.i(ETIQUETA, "Transporte de Supabase simulado instalado")
                finish()
                return
            }
            "estado" -> {
                SesionPrueba.iniciar(applicationContext)
                File(filesDir, "estado-sesion.txt").writeText(estadoDeLaSesion(), Charsets.UTF_8)
                finish()
                return
            }
        }
        val texto = TextView(this).apply { text = "Ejecutando autopruebas de cuentas…"; textSize = 11f; setPadding(24, 96, 24, 24); setTextIsSelectable(true) }
        setContentView(ScrollView(this).apply { addView(texto) })
        val contexto = applicationContext
        SesionPrueba.iniciar(contexto)
        Thread({
            val lineas = ArrayList<String>()
            var fallidos = 0
            val bd = contexto.getDatabasePath(Composicion.ARCHIVO_BD)
            val casos = SuiteCuentas.casos() + SuiteApertura.casos() + SuiteSesion.casos() + SuiteRecorrido.casos()
            MedidasCuentas.lineas.clear()
            MedidasCuentas.nota("RESTOS PREVIOS al empezar (finsana-*, sin contar finsana.db; no se limpian): " + describirRestos(archivosConPrefijo(contexto, listOf("finsana-"))))
            for (caso in casos) {
                val antes = HuellaArchivo.de(bd)
                var error: Throwable? = try {
                    if (caso.fueraDelHilo) caso.cuerpo(contexto) else EjecutorDatos.hilo.submit(Callable { caso.cuerpo(contexto) }).get()
                    null
                } catch (e: ExecutionException) {
                    e.cause ?: e
                } catch (e: Throwable) {
                    e
                }
                val despues = HuellaArchivo.de(bd)
                if (error == null && antes != despues) error = FalloCuentas("finsana.db CAMBIÓ durante el caso: antes <$antes>, después <$despues>")
                if (error == null) {
                    lineas += "OK    ${caso.nombre}"
                } else {
                    fallidos++
                    lineas += "FALLO ${caso.nombre}\n      ${error.javaClass.simpleName}: ${error.message}"
                }
            }
            MedidasCuentas.nota("RESTOS al terminar (finsana-*): " + describirRestos(archivosConPrefijo(contexto, listOf("finsana-"))))
            val resumen = if (fallidos == 0) "AUTOPRUEBAS CUENTAS: TODAS APROBADAS (${casos.size} de ${casos.size})"
            else "AUTOPRUEBAS CUENTAS: HAY FALLOS ($fallidos de ${casos.size})"
            val informe = (listOf(resumen) + lineas + listOf("--- MEDIDAS (informativas, no son casos) ---") + MedidasCuentas.lineas.toList()).joinToString("\n")
            File(filesDir, "autopruebas-cuentas.txt").writeText(informe, Charsets.UTF_8)
            informe.lines().forEach { Log.i(ETIQUETA, it) }
            runOnUiThread { texto.text = informe }
        }, "autopruebas-cuentas").start()
    }

    /** Estado de la sesión SIN datos sensibles: nunca el UID, el correo ni tokens; solo la huella corta que ya muestra la barra nativa. */
    private fun estadoDeLaSesion(): String {
        val c = SesionPrueba.controlador
        val serviciosHeredados = try {
            val campo = Composicion::class.java.getDeclaredField("servicios\$delegate").also { it.isAccessible = true }
            (campo.get(Composicion) as Lazy<*>).isInitialized().toString()
        } catch (e: Exception) {
            "desconocido (${e.javaClass.simpleName})"
        }
        return listOf(
            "estado=${c.estado}",
            "generacion=${c.generacion}",
            "huella8=${c.cuenta?.huella?.take(8) ?: "-"}",
            "pantallaDeDatos=${SesionPrueba.hayPantallaDeDatos()}",
            "composicionServiciosInicializado=$serviciosHeredados",
            "transporte=${TransporteFalso.registro.joinToString(" | ")}",
        ).joinToString("\n")
    }

    companion object {
        const val ETIQUETA = "FinSanaCuentas"
    }
}
