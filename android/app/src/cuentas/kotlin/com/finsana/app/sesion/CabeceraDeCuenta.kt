package com.finsana.app.sesion

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.finsana.app.apariencia.ClaseDeBoton
import com.finsana.app.apariencia.coloresDe
import com.finsana.app.apariencia.dpx
import com.finsana.app.apariencia.estilar
import com.finsana.app.apariencia.redondeado

/**
 * Rediseño (V2): UNA sola cabecera, nativa, con la marca y el botón «Cuenta». El correo, el identificador técnico y «Cerrar sesión» viven en una hoja
 * nativa. «Cerrar sesión» sigue siendo un control nativo: la interfaz web no puede cerrar la sesión.
 *
 * La hoja es una ventana aparte: lleva su propio `FLAG_SECURE` (las ventanas de diálogo no lo heredan).
 */
class CabeceraDeCuenta(
    private val actividad: Activity,
    private val correo: () -> String,
    private val lineaTecnica: String?,
    private val alCerrarSesion: () -> Unit,
) {
    private val titulo = TextView(actividad).apply {
        text = "FinSana"
        textSize = 20f
        setTypeface(typeface, Typeface.BOLD)
    }
    private val botonCuenta = Button(actividad).apply {
        text = "Cuenta"
        setOnClickListener { abrir() }
    }
    private var hoja: Dialog? = null

    val vista: LinearLayout = LinearLayout(actividad).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(actividad.dpx(16), actividad.dpx(6), actividad.dpx(12), actividad.dpx(6))
        addView(titulo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(botonCuenta, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    init {
        pintar()
    }

    fun pintar() {
        val k = coloresDe(actividad)
        vista.setBackgroundColor(k.superficie)
        titulo.setTextColor(k.primario)
        botonCuenta.estilar(ClaseDeBoton.SECUNDARIO, k)
    }

    private fun abrir() {
        if (hoja?.isShowing == true || actividad.isFinishing) return
        val k = coloresDe(actividad)
        val dialogo = Dialog(actividad)
        dialogo.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun linea(t: String, tam: Float, color: Int, negrita: Boolean = false) = TextView(actividad).apply {
            text = t
            textSize = tam
            setTextColor(color)
            if (negrita) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, actividad.dpx(4), 0, actividad.dpx(4))
        }
        fun boton(t: String, clase: ClaseDeBoton, accion: () -> Unit) = Button(actividad).apply {
            text = t
            estilar(clase, k)
            setOnClickListener { accion() }
        }
        val columna = LinearLayout(actividad).apply {
            orientation = LinearLayout.VERTICAL
            background = actividad.redondeado(k.superficie, 20)
            setPadding(actividad.dpx(20), actividad.dpx(20), actividad.dpx(20), actividad.dpx(20))
            addView(linea("Cuenta", 22f, k.texto, negrita = true))
            addView(linea(correo(), 16f, k.texto))
            if (lineaTecnica != null) addView(linea(lineaTecnica, 13f, k.suave))
            addView(linea("Tus datos viven en este teléfono.", 14f, k.suave))
            addView(boton("Cerrar sesión", ClaseDeBoton.PRIMARIO) { dialogo.dismiss(); alCerrarSesion() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = actividad.dpx(12) })
            addView(boton("Volver", ClaseDeBoton.TEXTO) { dialogo.dismiss() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        dialogo.setContentView(columna)
        dialogo.window?.apply {
            setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
            setBackgroundDrawable(ColorDrawable(0))
            setGravity(Gravity.BOTTOM)
            setLayout(MATCH_PARENT, WRAP_CONTENT)
        }
        dialogo.setOnDismissListener { if (hoja === dialogo) hoja = null }
        hoja = dialogo
        dialogo.show()
        dialogo.window?.setLayout(MATCH_PARENT, WRAP_CONTENT)
    }

    /** Al cerrar la cuenta o destruirse la pantalla: la hoja se retira y «Cuenta» queda sin efecto. */
    fun retirar() {
        hoja?.dismiss()
        hoja = null
        botonCuenta.isEnabled = false
        botonCuenta.visibility = View.VISIBLE
    }
}
