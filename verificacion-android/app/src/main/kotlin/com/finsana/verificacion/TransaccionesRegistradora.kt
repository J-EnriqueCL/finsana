package com.finsana.verificacion

import com.finsana.shared.domain.Transacciones

/**
 * Implementación de PRUEBA del puerto [Transacciones] para esta app de verificación.
 *
 * **Uso del puerto Transacciones; no valida atomicidad ni persistencia.**
 *
 * Solo ejecuta el bloque tal cual y REGISTRA cada entrada: la operación (`"<clase calificada>.<método>"`), el modo
 * (`escritura` o `lectura`) y si el bloque se ejecutó dentro de otro (anidamiento). Las excepciones se dejan pasar sin
 * tocarlas, así que se conserva la misma instancia.
 *
 * NO simula: apertura ni confirmación de transacciones, rollback, estado rollback-only, aislamiento, bloqueos ni
 * persistencia de ningún tipo. Un adaptador real para Android (por ejemplo, con SQLite) es otra fase y requiere sus propias
 * pruebas en dispositivo o emulador. Con esta clase no se puede afirmar nada sobre esas propiedades.
 *
 * No es segura entre hilos: la verificación se ejecuta en un único hilo de trabajo.
 */
class TransaccionesRegistradora : Transacciones {

    /** Una entrada al puerto. [unida] es `true` si se produjo dentro de otra entrada (profundidad mayor que 0). */
    data class Entrada(val operacion: String, val modo: String, val unida: Boolean) {
        override fun toString() = "$modo:${if (unida) "unida" else "nueva"}:$operacion"
    }

    private val registradas = ArrayList<Entrada>()
    private var profundidad = 0

    val entradas: List<Entrada> get() = registradas

    fun reiniciar() {
        registradas.clear()
        profundidad = 0
    }

    override fun <T> escritura(operacion: String, bloque: () -> T): T = registrar("escritura", operacion, bloque)

    override fun <T> lectura(operacion: String, bloque: () -> T): T = registrar("lectura", operacion, bloque)

    private fun <T> registrar(modo: String, operacion: String, bloque: () -> T): T {
        registradas += Entrada(operacion, modo, unida = profundidad > 0)
        profundidad++
        try {
            return bloque()
        } finally {
            profundidad--
        }
    }
}
