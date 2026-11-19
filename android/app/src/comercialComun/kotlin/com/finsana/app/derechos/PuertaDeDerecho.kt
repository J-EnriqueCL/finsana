package com.finsana.app.derechos

import com.finsana.app.api.DetalleError
import com.finsana.app.api.PuertaDeAnalisis
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import java.time.Clock
import java.time.Instant

/**
 * S5: la puerta de la ÚNICA ruta con derecho: `POST /periodos/{mes}/analisis`. Evalúa el almacén local ([AlmacenDeDerecho]) con las reglas puras
 * ([EvaluadorDeDerecho]) y, sin derecho, responde `403 DERECHO_REQUERIDO` con el motivo ANTES de tocar ningún dato.
 *
 * Falla cerrado: cualquier fallo al leer el derecho es «sin confirmar», nunca «con derecho». Y solo cierra ese acto: lecturas, edición, consulta y
 * exportación nunca pasan por aquí.
 */
class PuertaDeDerecho(private val almacen: AlmacenDeDerecho, private val reloj: Clock) : PuertaDeAnalisis {

    fun estado(): ResultadoDeDerecho {
        val ahora = Instant.now(reloj)
        return try {
            when (val lectura = almacen.leer()) {
                LecturaDeDerecho.Ausente -> EvaluadorDeDerecho.evaluar(DatosDeDerecho.NINGUNO, ahora)
                // Un reloj que parece atrasado invalida la confirmación: se trata como «sin confirmar».
                is LecturaDeDerecho.Valida ->
                    EvaluadorDeDerecho.evaluar(if (lectura.relojSospechoso) lectura.datos.copy(ultimaConfirmacion = null) else lectura.datos, ahora)
                is LecturaDeDerecho.Alterada -> ResultadoDeDerecho(false, MotivoDeDerecho.SIN_CONFIRMAR, null, null, null)
            }
        } catch (e: Exception) {
            ResultadoDeDerecho(false, MotivoDeDerecho.SIN_CONFIRMAR, null, null, null)
        }
    }

    override fun verificar(): Respuesta? {
        val r = estado()
        if (r.vigente) return null
        val detalles = buildList {
            add(DetalleError("motivo", r.motivo.name))
            r.vigenteHasta?.let { add(DetalleError("vigenteHasta", it.toString())) }
        }
        return Respuesta.error(
            403, "DERECHO_REQUERIDO",
            "Crear análisis nuevos requiere un derecho vigente. Tus datos siguen disponibles: puedes verlos, editarlos y exportarlos.", detalles,
        )
    }

    fun aJson(): Map<String, Any?> = estado().let {
        mapOf(
            "vigente" to it.vigente, "motivo" to it.motivo, "vigenteHasta" to it.vigenteHasta?.toString(), "fuente" to it.fuente,
            "ultimaConfirmacion" to it.ultimaConfirmacion?.toString(), "requiereConfirmar" to it.requiereConfirmar,
        )
    }
}

/**
 * `GET /derecho`: el estado del derecho de la cuenta (sin correo, sin identificadores, sin datos financieros). Libre: se puede consultar siempre. [extra] añade
 * lo propio de la compra (estado, productos y oferta); por omisión nada.
 */
fun rutasDerecho(puerta: PuertaDeDerecho, extra: () -> Map<String, Any?> = { emptyMap() }): List<Ruta> = listOf(
    // Primero lo extra (el estado de la compra) y DESPUÉS el derecho: una restauración guarda el derecho antes de marcarse como terminada, así que el derecho
    // que se lee aquí nunca es más viejo que la fase que se informa (sin esto, la interfaz podía ver «completada» con el derecho anterior y dejar de consultar).
    Ruta("GET", "/derecho") { val adicional = extra(); Respuesta.ok(puerta.aJson() + adicional) },
)
