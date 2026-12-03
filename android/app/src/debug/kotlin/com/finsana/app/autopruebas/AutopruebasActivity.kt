package com.finsana.app.autopruebas

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Ejecuta las autopruebas en el emulador (o en un dispositivo de pruebas) y escribe el informe en el almacenamiento INTERNO de la
 * app (`files/autopruebas.txt` y `.json`) y en el registro con la etiqueta `FinSanaAuto`. Solo existe en el build de depuración.
 * Lanzar: `adb shell am start -n com.finsana.app/.autopruebas.AutopruebasActivity`.
 */
class AutopruebasActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val texto = TextView(this).apply { text = "Ejecutando autopruebas…"; textSize = 11f; setPadding(24, 96, 24, 24); setTextIsSelectable(true) }
        setContentView(ScrollView(this).apply { addView(texto) })
        val contexto = applicationContext
        Thread({
            val resultados = try {
                Ejecutor.ejecutar(contexto, listOf(SuitePatrimonio.suite(), SuiteMovimientos.suite(), SuiteAnalisis.suite(), SuiteRespaldo.suite(), SuiteRequisitos.suite(), SuitePerfil.suite()))
            } catch (t: Throwable) {
                Log.e(ETIQUETA, "Las autopruebas terminaron con error", t)
                listOf(Resultado("autopruebas", false, "${t.javaClass.name}: ${t.message}", 0))
            }
            val informe = Ejecutor.informe(resultados)
            File(filesDir, "autopruebas.txt").writeText(informe, Charsets.UTF_8)
            File(filesDir, "autopruebas.json").writeText(Ejecutor.informeJson(resultados), Charsets.UTF_8)
            informe.lines().forEach { Log.i(ETIQUETA, it) }
            runOnUiThread { texto.text = informe }
        }, "autopruebas").start()
    }

    companion object {
        const val ETIQUETA = "FinSanaAuto"
    }
}
