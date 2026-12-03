package com.finsana.app.asistente

import com.finsana.app.api.UsuarioLocal
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant

/** Bloque 4.1: la fuente de posición del asistente. Repositorio falso: no toca SQLite ni Android. */
class FuentePosicionDeCuentaTest {

    private val posicion = PosicionPatrimonial(
        activosTotales = BigDecimal("100000"),
        activosLiquidos = BigDecimal("40000"),
        inversiones = BigDecimal("20000"),
        reservaEmergencia = BigDecimal("30000"),
        saldoDeudas = BigDecimal.ZERO,
        pasivosRegistrados = BigDecimal.ZERO,
        cuotasPrevistas = BigDecimal.ZERO,
    )

    private class RepositorioFalso(private val devuelve: PosicionActual) : PosicionPatrimonialRepositorio {
        val consultados = mutableListOf<Long>()
        override fun actual(usuarioId: Long): PosicionActual {
            consultados += usuarioId
            return devuelve
        }
    }

    @Test
    fun `sin ningun dato en la cuenta la posicion es null y no una posicion de ceros`() {
        val repo = RepositorioFalso(PosicionActual(posicion, actualizadoMasAntiguo = null))
        assertNull(FuentePosicionDeCuenta(repo).posicionActual())
    }

    @Test
    fun `con datos devuelve la posicion que calculo el repositorio`() {
        val repo = RepositorioFalso(PosicionActual(posicion, Instant.parse("2026-11-01T00:00:00Z")))
        assertSame(posicion, FuentePosicionDeCuenta(repo).posicionActual())
    }

    @Test
    fun `por omision consulta al usuario local y respeta otro propietario si se indica`() {
        val repo = RepositorioFalso(PosicionActual(posicion, Instant.parse("2026-11-01T00:00:00Z")))
        FuentePosicionDeCuenta(repo).posicionActual()
        FuentePosicionDeCuenta(repo, usuarioId = 7L).posicionActual()
        assertEquals(listOf(UsuarioLocal.ID, 7L), repo.consultados)
    }

    @Test
    fun `cada consulta lee otra vez y no guarda una posicion vieja`() {
        val repo = RepositorioFalso(PosicionActual(posicion, Instant.parse("2026-11-01T00:00:00Z")))
        val fuente = FuentePosicionDeCuenta(repo)
        fuente.posicionActual()
        fuente.posicionActual()
        assertEquals(2, repo.consultados.size)
    }
}
