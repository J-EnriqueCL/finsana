package com.finsana.finanzas.domain

import com.finsana.shared.domain.Transacciones

/**
 * Solo para pruebas unitarias de servicios del núcleo con repositorios simulados: ejecuta el bloque sin transacción.
 * El comportamiento transaccional real se prueba aparte (`TransaccionesSpringTest` y la caracterización con PostgreSQL).
 */
object TransaccionesDirectas : Transacciones {
    override fun <T> escritura(operacion: String, bloque: () -> T): T = bloque()
    override fun <T> lectura(operacion: String, bloque: () -> T): T = bloque()
}
