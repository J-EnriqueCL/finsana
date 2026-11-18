package com.finsana.app.prueba

/*
 * Coordina el cierre de sesión de la pantalla de prueba. Es PREVENTIVO: el fallo que se observó una vez al cerrar sesión no tiene una causa
 * demostrada; esto elimina un punto frágil identificado en la revisión (la pantalla esperaba SIN LÍMITE la respuesta de Credential Manager
 * antes de mostrar el resultado y volver a habilitar los botones).
 *
 * Reglas:
 *  - El resultado del cierre de Supabase se muestra en cuanto llega, sin esperar a Credential Manager.
 *  - La limpieza de Credential Manager tiene un límite de [LIMITE_LIMPIEZA_MS]; si no responde a tiempo se informa «sin confirmar».
 *  - Toda respuesta lleva el TICKET del cierre que la originó. Una respuesta de un cierre anterior, de un intento invalidado o que llega
 *    después del límite se IGNORA: no cambia el texto, la sesión nueva ni el estado de los botones.
 * Solo se usa desde el hilo principal. No depende de Android: el reloj se inyecta para poder probarlo.
 */

interface TareaProgramada {
    fun cancelar()
}

fun interface Programador {
    fun despues(retrasoMs: Long, tarea: () -> Unit): TareaProgramada
}

enum class EstadoLimpieza { NO_INICIADA, EN_CURSO, LIMPIA, FALLIDA, SIN_CONFIRMAR }

/** `remotoPendiente` = se espera la respuesta de Supabase; con `remoto == null` y sin pendiente no hubo petición remota. */
class VistaCierre(val remotoPendiente: Boolean, val remoto: ResultadoCierre?, val limpieza: EstadoLimpieza)

class CoordinadorCierre(
    private val programador: Programador,
    private val limiteLimpiezaMs: Long = LIMITE_LIMPIEZA_MS,
    private val alCambiar: (VistaCierre) -> Unit,
) {
    private var ticket = 0
    private var remotoPendiente = false
    private var remoto: ResultadoCierre? = null
    private var limpieza = EstadoLimpieza.NO_INICIADA
    private var temporizador: TareaProgramada? = null

    /** Hay un cierre remoto sin responder. */
    val remotoEnCurso: Boolean get() = remotoPendiente

    /** Credential Manager está limpiando y todavía dentro de su límite: no se debe abrir otro selector de cuentas. */
    val limpiando: Boolean get() = limpieza == EstadoLimpieza.EN_CURSO

    fun vista() = VistaCierre(remotoPendiente, remoto, limpieza)

    /** Empieza un cierre nuevo (invalida cualquier anterior) y devuelve el ticket que deben presentar sus respuestas. */
    fun iniciar(conCierreRemoto: Boolean): Int {
        invalidar()
        val mio = ticket
        remotoPendiente = conCierreRemoto
        limpieza = EstadoLimpieza.EN_CURSO
        temporizador = programador.despues(limiteLimpiezaMs) { limiteAgotado(mio) }
        alCambiar(vista())
        return mio
    }

    /** Respuesta del cierre en Supabase. Devuelve `true` si se aplicó; `false` si era tardía o de un cierre anterior. */
    fun alRemoto(t: Int, resultado: ResultadoCierre): Boolean {
        if (t != ticket || !remotoPendiente) return false
        remotoPendiente = false
        remoto = resultado
        alCambiar(vista())
        return true
    }

    /** Respuesta de Credential Manager. Si ya venció el límite o es de un cierre anterior, se ignora. */
    fun alLimpieza(t: Int, limpia: Boolean): Boolean {
        if (t != ticket || limpieza != EstadoLimpieza.EN_CURSO) return false
        temporizador?.cancelar()
        temporizador = null
        limpieza = if (limpia) EstadoLimpieza.LIMPIA else EstadoLimpieza.FALLIDA
        alCambiar(vista())
        return true
    }

    /** Descarta todo cierre en curso (un acceso nuevo, o la pantalla se destruye). No notifica: lo que llegue después se ignora. */
    fun invalidar() {
        ticket++
        temporizador?.cancelar()
        temporizador = null
        remotoPendiente = false
        remoto = null
        limpieza = EstadoLimpieza.NO_INICIADA
    }

    private fun limiteAgotado(t: Int) {
        if (t != ticket || limpieza != EstadoLimpieza.EN_CURSO) return
        temporizador = null
        limpieza = EstadoLimpieza.SIN_CONFIRMAR
        alCambiar(vista())
    }

    companion object {
        const val LIMITE_LIMPIEZA_MS = 5_000L
    }
}
