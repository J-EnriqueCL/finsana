package com.finsana.app.apariencia

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.WindowInsetsController
import android.widget.Button

/** Estilo mínimo de las vistas nativas del rediseño, sin dependencias: fondos redondeados y botones primario, secundario y de texto. */

fun coloresDe(contexto: Context): ColoresNativos {
    val sistemaOscuro = contexto.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    return ColoresNativos.elegir(PreferenciaDeApariencia(AlmacenEnPreferencias(contexto)).actual(), sistemaOscuro)
}

fun Context.dpx(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.redondeado(relleno: Int, radio: Int, borde: Int? = null): GradientDrawable = GradientDrawable().apply {
    setColor(relleno)
    cornerRadius = dpx(radio).toFloat()
    if (borde != null) setStroke(dpx(1), borde)
}

enum class ClaseDeBoton { PRIMARIO, SECUNDARIO, TEXTO }

fun Button.estilar(clase: ClaseDeBoton, k: ColoresNativos) {
    val (fondo, letra, borde) = when (clase) {
        ClaseDeBoton.PRIMARIO -> Triple(k.primario, k.primarioTexto, null)
        ClaseDeBoton.SECUNDARIO -> Triple(k.superficie, k.primario, k.primario)
        ClaseDeBoton.TEXTO -> Triple(0, k.primario, null)
    }
    isAllCaps = false
    textSize = 16f
    stateListAnimator = null
    minHeight = context.dpx(48)
    minimumHeight = context.dpx(48)
    background = RippleDrawable(ColorStateList.valueOf(k.borde), context.redondeado(fondo, 14, borde), context.redondeado(-1, 14))
    setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(letra and 0x00FFFFFF or 0x8C000000.toInt(), letra)))
    setPadding(context.dpx(16), context.dpx(8), context.dpx(16), context.dpx(8))
}

/** Barras del sistema legibles sobre el fondo elegido (en claro, iconos oscuros). */
fun Activity.pintarBarrasDelSistema(k: ColoresNativos) {
    window.decorView.setBackgroundColor(k.superficie)
    if (Build.VERSION.SDK_INT >= 30) {
        val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (k.oscuro) 0 else claras, claras)
    }
}
