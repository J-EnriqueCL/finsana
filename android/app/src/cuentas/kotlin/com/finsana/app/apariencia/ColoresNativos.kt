package com.finsana.app.apariencia

/**
 * Rediseño (docs/plan-rediseño-visual.md §6.1): los colores de las pantallas NATIVAS nuevas, los mismos tokens que la interfaz web. Siguen la palabra de
 * apariencia guardada («sistema», «claro», «oscuro»). Sin dependencias de Android: se comprueban en la JVM.
 */
data class ColoresNativos(
    val oscuro: Boolean,
    val fondo: Int,
    val superficie: Int,
    val texto: Int,
    val suave: Int,
    val borde: Int,
    val primario: Int,
    val primarioTexto: Int,
    val peligro: Int,
) {
    companion object {
        private fun c(rgb: Long): Int = (0xFF000000L or rgb).toInt()

        val CLARO = ColoresNativos(false, c(0xF5F7F6), c(0xFFFFFF), c(0x14201E), c(0x5B6B68), c(0xD5DEDB), c(0x047857), c(0xFFFFFF), c(0xB91C1C))
        val OSCURO = ColoresNativos(true, c(0x0E1514), c(0x17211F), c(0xE7EFED), c(0x9DB0AC), c(0x2A3A37), c(0x34D399), c(0x052E2A), c(0xFCA5A5))

        fun elegir(preferencia: String, sistemaOscuro: Boolean): ColoresNativos = when (preferencia) {
            ValoresDeApariencia.CLARO -> CLARO
            ValoresDeApariencia.OSCURO -> OSCURO
            else -> if (sistemaOscuro) OSCURO else CLARO
        }
    }
}
