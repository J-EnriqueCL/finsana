package com.finsana.app.sesion

import android.content.Context
import com.finsana.app.api.ControlAcceso
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.datos.Almacen
import com.finsana.app.prueba.ResultadoAcceso
import com.finsana.app.prueba.TransporteHttp
import java.time.Clock

/**
 * Lo que CAMBIA entre las variantes con cuentas (`prueba` y, más adelante, `comercial`). El código común de acceso y sesión no menciona a ninguna
 * variante: pregunta aquí. Cada variante declara la suya en su `ConfiguracionAcceso.variante()` (igual que declara su control de acceso), así que una
 * variante que no la declare no compila y ninguna hereda por omisión la de otra.
 */
interface VarianteDeCuentas {
    /** Control de acceso por lista de rutas de cada cuenta abierta (lo envuelve la guardia de la cuenta). */
    val control: ControlAcceso

    /** Transporte HTTP hacia Supabase. Solo `prueba` puede devolver uno simulado; la variante comercial siempre el real. */
    fun transporte(): TransporteHttp

    val textos: TextosDeVariante

    /** Rediseño (V1): pantallas nativas nuevas (acceso y cabecera con «Cuenta»). Por omisión, las de siempre: solo `prueba` lo activa. */
    val disenoNuevo: Boolean get() = false

    /** Capacidades que esta variante declara al frontend además de las de personalización (por ejemplo `exportacion`). Por omisión, ninguna. */
    val capacidades: List<String> get() = emptyList()

    /** Qué se hace con la sesión entre arranques. Por omisión, nada: solo en memoria (el comportamiento de `prueba`). */
    fun estrategiaDeSesion(contexto: Context): EstrategiaDeSesion = SoloEnMemoria

    /** Lo propio de la variante para UNA cuenta abierta (archivos, rutas, puerta del análisis). Por omisión nada: el comportamiento de `prueba`. */
    fun complementos(contexto: Context, cuenta: CuentaId, almacen: Almacen, reloj: Clock, verificar: () -> Unit): ComplementosDeCuenta =
        ComplementosDeCuenta.NINGUNO
}

/**
 * Textos de las dos pantallas nativas de la variante.
 *
 * @param barraTecnica texto de la segunda línea de la barra de la pantalla de datos a partir de los 8 primeros caracteres de la huella de la base, o
 * `null` si la variante no muestra barra técnica.
 */
class TextosDeVariante(
    val tituloAcceso: String,
    val descripcionAcceso: String,
    val barraTecnica: ((huella8: String) -> String)?,
    /** Texto que se muestra tras un intento de acceso que NO abrió la cuenta (error, rechazo o, en `prueba`, el detalle técnico). */
    val mensajeDeAcceso: (resultado: ResultadoAcceso, viaGoogle: Boolean) -> String,
)
