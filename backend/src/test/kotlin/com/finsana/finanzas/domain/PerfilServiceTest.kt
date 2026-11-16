package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.Fixtures.MEDIODIA_3_NOV_2026
import com.finsana.finanzas.domain.Fixtures.reloj
import com.finsana.shared.domain.ReglaNegocioException
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reglas del perfil financiero y reemplazo completo. El perfil no toca ningún cálculo: aquí solo se prueba su dominio. */
class PerfilServiceTest {

    private class RepositorioEnMemoria : PerfilRepositorio {
        val filas = mutableMapOf<Long, PerfilFinanciero>()
        override fun buscar(usuarioId: Long) = filas[usuarioId]
        override fun guardar(usuarioId: Long, datos: DatosPerfil, ahora: Instant): PerfilFinanciero {
            val previo = filas[usuarioId]
            val nuevo = PerfilFinanciero(usuarioId, datos, previo?.creadoEn ?: ahora, ahora)
            filas[usuarioId] = nuevo
            return nuevo
        }
    }

    private val repo = RepositorioEnMemoria()
    private val servicio = PerfilService(repo, reloj(MEDIODIA_3_NOV_2026), TransaccionesDirectas)

    private fun datos(
        gastos: Boolean = true,
        deudas: Boolean = true,
        reserva: Boolean = true,
        inversiones: Boolean = false,
        analisis: Boolean = true,
        vista: VistaPreferida = VistaPreferida.DETALLADA,
    ) = DatosPerfil(EnfoqueFinanciero.COMPLETO, vista, NivelExplicacion.VARIAS_OPCIONES, gastos, deudas, reserva, inversiones, analisis)

    @Test
    fun `sin fila no hay perfil`() {
        assertNull(servicio.obtener(1))
    }

    @Test
    fun `gastos no puede desactivarse`() {
        val e = assertFailsWith<ReglaNegocioException> { datos(gastos = false) }
        assertEquals("MODULO_GASTOS_OBLIGATORIO", e.codigo)
    }

    @Test
    fun `analisis requiere deudas y reserva activas`() {
        assertEquals("ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", assertFailsWith<ReglaNegocioException> { datos(deudas = false) }.codigo)
        assertEquals("ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", assertFailsWith<ReglaNegocioException> { datos(reserva = false) }.codigo)
        assertEquals("ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", assertFailsWith<ReglaNegocioException> { datos(deudas = false, reserva = false) }.codigo)
    }

    @Test
    fun `sin analisis se admiten deudas y reserva apagadas, y con analisis activas`() {
        datos(deudas = false, reserva = false, analisis = false)
        datos(deudas = false, analisis = false)
        val completo = datos()
        assertTrue(completo.analisis && completo.deudas && completo.reserva)
    }

    @Test
    fun `reemplazar crea y luego sustituye entero conservando la fecha de creacion`() {
        val primero = servicio.reemplazar(7, datos())
        assertEquals(primero, servicio.obtener(7))

        val segundo = servicio.reemplazar(7, datos(deudas = false, reserva = false, analisis = false, vista = VistaPreferida.SENCILLA))
        assertEquals(VistaPreferida.SENCILLA, segundo.datos.vista)
        assertEquals(primero.creadoEn, segundo.creadoEn)
        assertEquals(1, repo.filas.size)
    }

    @Test
    fun `cada usuario tiene su perfil`() {
        servicio.reemplazar(1, datos(vista = VistaPreferida.SENCILLA))
        assertNull(servicio.obtener(2))
        assertEquals(VistaPreferida.SENCILLA, servicio.obtener(1)!!.datos.vista)
    }
}
