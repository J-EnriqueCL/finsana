package com.finsana.verificacion

import android.app.Activity
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Pantalla única de la app de verificación. El cálculo corre en un hilo de trabajo (nunca en el hilo de interfaz); la
 * pantalla solo muestra el progreso y el resumen. El informe completo se guarda en el almacenamiento interno de la app
 * (`files/informe-verificacion.json`) y el resumen se escribe también en logcat con la etiqueta [ETIQUETA].
 */
class MainActivity : Activity() {

    private lateinit var estado: TextView
    private lateinit var barra: ProgressBar
    private lateinit var resultado: TextView
    private val principal = Handler(Looper.getMainLooper())
    private var ultimaActualizacion = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val margen = (16 * resources.displayMetrics.density).toInt()
        raiz.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(margen + b.left, margen + b.top, margen + b.right, margen + b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(margen + insets.systemWindowInsetLeft, margen + insets.systemWindowInsetTop, margen + insets.systemWindowInsetRight, margen + insets.systemWindowInsetBottom)
            }
            insets
        }
        raiz.addView(TextView(this).apply { text = "FinSana · verificación de vectores dorados v1"; textSize = 18f })
        raiz.addView(TextView(this).apply { text = "Prueba aislada: sin red, sin datos personales, sin datos financieros reales."; textSize = 12f })
        estado = TextView(this).apply { textSize = 14f }
        barra = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        resultado = TextView(this).apply { typeface = Typeface.MONOSPACE; textSize = 11f; setTextIsSelectable(true) }
        raiz.addView(estado, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        raiz.addView(barra, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        raiz.addView(ScrollView(this).apply { addView(resultado) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(raiz)

        Ejecucion.ultimoResumen?.let { mostrarFinal(it); return }
        if (!Ejecucion.enCurso) iniciar()
    }

    private fun iniciar() {
        Ejecucion.enCurso = true
        estado.text = "Iniciando…"
        val recursos = Recursos { ruta -> assets.open(ruta).use { it.readBytes() } }
        val progreso = Progreso { hechos, total, etapa ->
            val ahora = SystemClock.elapsedRealtime()
            if (ahora - ultimaActualizacion >= 150 || hechos >= total) {
                ultimaActualizacion = ahora
                principal.post {
                    estado.text = "$etapa — $hechos de $total"
                    barra.progress = if (total > 0) ((hechos * 1000) / total).toInt() else 0
                }
            }
        }
        Thread({
            val resumen = try {
                val informe = Verificador(recursos, progreso).ejecutar()
                val dispositivo = Dispositivo.datos()
                val kotlinCompilado = Regex("\"kotlinGradlePlugin\"\\s*:\\s*\"([^\"]+)\"").find(informe.construccion)?.groupValues?.get(1) ?: "?"
                val json = InformeTexto.json(informe, dispositivo)
                val texto = InformeTexto.resumen(informe, dispositivo, kotlinCompilado)
                File(filesDir, "informe-verificacion.json").writeText(json, Charsets.UTF_8)
                File(filesDir, "informe-verificacion.txt").writeText(texto, Charsets.UTF_8)
                texto.lines().forEach { Log.i(ETIQUETA, it) }
                Log.i(ETIQUETA, "Informe completo: ${File(filesDir, "informe-verificacion.json").absolutePath}")
                texto
            } catch (t: Throwable) {
                Log.e(ETIQUETA, "La verificación terminó con error", t)
                "VEREDICTO: ERROR\n\n${t::class.java.name}: ${t.message}\n" + t.stackTrace.take(15).joinToString("\n") { "  at $it" }
            }
            Ejecucion.ultimoResumen = resumen
            Ejecucion.enCurso = false
            principal.post { mostrarFinal(resumen) }
        }, "verificacion-vectores").start()
    }

    private fun mostrarFinal(resumen: String) {
        estado.text = resumen.lineSequence().first()
        barra.progress = barra.max
        resultado.text = resumen
    }

    /** Estado del proceso: la verificación se ejecuta una sola vez por arranque de la app. */
    private object Ejecucion {
        @Volatile var enCurso = false
        @Volatile var ultimoResumen: String? = null
    }

    companion object {
        const val ETIQUETA = "FinSanaVerif"
    }
}
