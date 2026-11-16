package com.finsana.app.cuentas.autopruebas

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import com.finsana.app.Composicion
import com.finsana.app.transporte.EjecutorDatos
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException

/**
 * Ejecuta en el emulador las autopruebas de la infraestructura de cuentas (etapa 2) y escribe el informe en `files/autopruebas-cuentas.txt`
 * y en el registro con la etiqueta `FinSanaCuentas`. Solo existe en la variante `prueba`; NO tiene icono ni filtros de intención y NO se
 * exporta: no se activa desde la interfaz ni desde otras apps. Se lanza por adb:
 * `adb shell am start -n com.finsana.app.prueba/com.finsana.app.cuentas.autopruebas.AutopruebasCuentasActivity`.
 * Usa UIDs simulados y bases temporales; comprueba la huella de `finsana.db` antes y después de cada caso (nunca la abre).
 */
class AutopruebasCuentasActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        val texto = TextView(this).apply { text = "Ejecutando autopruebas de cuentas…"; textSize = 11f; setPadding(24, 96, 24, 24); setTextIsSelectable(true) }
        setContentView(ScrollView(this).apply { addView(texto) })
        val contexto = applicationContext
        Thread({
            val lineas = ArrayList<String>()
            var fallidos = 0
            val bd = contexto.getDatabasePath(Composicion.ARCHIVO_BD)
            val casos = SuiteCuentas.casos() + SuiteApertura.casos()
            MedidasCuentas.lineas.clear()
            MedidasCuentas.nota("RESTOS PREVIOS al empezar (finsana-*, sin contar finsana.db; no se limpian): "+describirRestos(archivosConPrefijo(contexto, listOf("finsana-"))))
            for (caso in casos) {
                val antes = HuellaArchivo.de(bd)
                var error: Throwable? = try {
                    EjecutorDatos.hilo.submit(Callable { caso.cuerpo(contexto) }).get()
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
            MedidasCuentas.nota("RESTOS al terminar (finsana-*): "+describirRestos(archivosConPrefijo(contexto, listOf("finsana-"))))
            val resumen = if (fallidos == 0) "AUTOPRUEBAS CUENTAS: TODAS APROBADAS (${casos.size} de ${casos.size})"
            else "AUTOPRUEBAS CUENTAS: HAY FALLOS ($fallidos de ${casos.size})"
            val informe = (listOf(resumen) + lineas + listOf("--- MEDIDAS (informativas, no son casos) ---") + MedidasCuentas.lineas.toList()).joinToString("\n")
            File(filesDir, "autopruebas-cuentas.txt").writeText(informe, Charsets.UTF_8)
            informe.lines().forEach { Log.i(ETIQUETA, it) }
            runOnUiThread { texto.text = informe }
        }, "autopruebas-cuentas").start()
    }

    companion object {
        const val ETIQUETA = "FinSanaCuentas"
    }
}
