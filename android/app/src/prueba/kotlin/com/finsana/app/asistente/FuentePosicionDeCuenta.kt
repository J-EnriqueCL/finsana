package com.finsana.app.asistente

import com.finsana.app.api.UsuarioLocal
import com.finsana.finanzas.domain.FuenteDePosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio

/**
 * ETAPA 4 (bloque 4.1), SOLO variante `prueba`: la posición patrimonial que las herramientas del asistente pueden leer, tomada de los datos vivos de la
 * cuenta abierta (SOLO LECTURA: no escribe nada ni guarda una posición como si fuera histórica).
 *
 * Devuelve `null` si la cuenta no tiene activos, deudas ni pasivos (el asistente responde «no hay saldos declarados»); nunca una posición de ceros
 * inventada. `actualizadoMasAntiguo` es `null` exactamente cuando no hay ningún dato (ver `PosicionPatrimonialRepositorioSqlite.actual`).
 *
 * Se invoca desde el hilo de datos de la cuenta, el mismo que usan los repositorios.
 */
class FuentePosicionDeCuenta(
    private val repositorio: PosicionPatrimonialRepositorio,
    private val usuarioId: Long = UsuarioLocal.ID,
) : FuenteDePosicionActual {

    override fun posicionActual(): PosicionPatrimonial? {
        val actual = repositorio.actual(usuarioId)
        return if (actual.actualizadoMasAntiguo == null) null else actual.posicion
    }
}
