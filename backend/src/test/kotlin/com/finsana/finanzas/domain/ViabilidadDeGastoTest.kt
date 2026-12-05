package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.CategoriaMovimiento.ALIMENTACION
import com.finsana.finanzas.domain.CategoriaMovimiento.ENTRETENIMIENTO
import com.finsana.finanzas.domain.CategoriaMovimiento.VIVIENDA
import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Proyección y veredicto de `viabilidad_gasto`. Hoy = 4 de diciembre de 2026 (Mazatlán). Posición de [posicion]: líquidos 10000,
 * reserva 7200 (libre 2800) y cuotas previstas 900.
 */
class ViabilidadDeGastoTest {

    private val reloj = Clock.fixed(Instant.parse("2026-12-04T19:00:00Z"), ZoneOffset.UTC)
    private val resolutor = ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan"))
    private val evaluador = EvaluadorDeViabilidad()
    private val plantillas = PlantillasDeRespuesta()
    private val diciembre = YearMonth.of(2026, 12)
    private val enero = YearMonth.of(2027, 1)

    private fun fecha(meses: Int = 1) = assertIs<ResultadoFecha.Resuelta>(resolutor.resolver(EnMeses(meses))).fecha

    private fun mes(
        mes: YearMonth,
        ingresos: String = "10000",
        vivienda: String = "4000",
        alimentacion: String = "2500",
        ocio: String = "500",
        pagos: String = "0",
    ) = MesDeHistorial(
        mes,
        bd(ingresos),
        buildMap {
            if (bd(vivienda).signum() > 0) put(VIVIENDA, bd(vivienda))
            if (bd(alimentacion).signum() > 0) put(ALIMENTACION, bd(alimentacion))
            if (bd(ocio).signum() > 0) put(ENTRETENIMIENTO, bd(ocio))
        },
        bd(pagos),
    )

    private val vacio = MesDeHistorial(diciembre, BigDecimal.ZERO, emptyMap(), BigDecimal.ZERO)

    /** Septiembre a noviembre: alimentación 2000, 2500 y 3000. */
    private val tresMeses = listOf(
        mes(YearMonth.of(2026, 9), alimentacion = "2000"),
        mes(YearMonth.of(2026, 10), alimentacion = "2500"),
        mes(YearMonth.of(2026, 11), alimentacion = "3000"),
    )

    /** [n] meses cerrados iguales que terminan en noviembre de 2026. */
    private fun iguales(n: Int, cambio: (YearMonth) -> MesDeHistorial = { mes(it) }) =
        (n downTo 1).map { cambio(diciembre.minusMonths(it.toLong())) }

    private fun historial(
        meses: List<MesDeHistorial> = tresMeses,
        pos: PosicionPatrimonial? = posicion(),
        saldoDesde: LocalDate? = LocalDate.of(2026, 12, 1),
        enCurso: MesDeHistorial = vacio,
        porCerrar: List<YearMonth> = emptyList(),
    ) = HistorialParaProyeccion(pos, if (pos == null) null else saldoDesde, meses, porCerrar, enCurso)

    private fun proyectar(importe: String? = null, meses: Int = 1, h: HistorialParaProyeccion = historial()) =
        assertIs<ResultadoViabilidad.Proyectada>(evaluador.evaluar(h, importe?.let(::bd), fecha(meses)))

    // ---- historial insuficiente -------------------------------------------------------------------------------------------

    @Test
    fun `con 0, 1 o 2 meses cerrados no hay veredicto aunque se indique el costo`() {
        for (n in 0..2) {
            val r = evaluador.evaluar(historial(iguales(n), porCerrar = listOf(YearMonth.of(2026, 9))), bd("100"), fecha())
            assertEquals(n, assertIs<ResultadoViabilidad.HistorialInsuficiente>(r).mesesCerrados)
        }
    }

    @Test
    fun `sin saldos declarados se dice eso antes que nada`() {
        assertIs<ResultadoViabilidad.SinSaldos>(evaluador.evaluar(historial(emptyList(), pos = null), bd("100"), fecha()))
    }

    @Test
    fun `meses cerrados sin ningun ingreso no dan veredicto`() {
        val h = historial(iguales(4) { mes(it, ingresos = "0") })
        assertEquals(4, assertIs<ResultadoViabilidad.SinIngresos>(evaluador.evaluar(h, bd("100"), fecha())).mesesCerrados)
    }

    // ---- la proyeccion ----------------------------------------------------------------------------------------------------

    @Test
    fun `con tres meses proyecta el resto de este mes y el mes preguntado, sin la reserva`() {
        val r = proyectar()
        // Gasto típico: 4500 estables + 2500 variable = 7000; prudente: 4500 + 2750. Excedente tras cuotas: 2100 y 1850.
        assertEquals(bd("7000.00"), r.disponibleTipico) // 2800 libres + 2100 + 2100
        assertEquals(bd("6500.00"), r.disponiblePrudente) // 2800 + 1850 + 1850
        assertEquals(bd("1000.00"), r.noEsencialEstimado) // ocio de lo que falta de diciembre y de enero
        assertEquals(bd("500.00"), r.recortable) // como máximo la mitad
        assertNull(r.veredicto)
        assertEquals(bd("4500.00"), r.mesPreguntado.gastoEstable)
        assertEquals(bd("7000.00"), r.mesPreguntado.gastosTipico)
        assertEquals(bd("7250.00"), r.mesPreguntado.gastosPrudente)
        assertEquals(YearMonth.of(2026, 9), r.desde)
        assertEquals(YearMonth.of(2026, 11), r.hasta)
    }

    @Test
    fun `lo ya registrado este mes no se cuenta dos veces`() {
        val registrado = mes(diciembre, ingresos = "10000", alimentacion = "0", ocio = "0", pagos = "900")
        val r = proyectar(h = historial(enCurso = registrado))
        assertEquals(bd("1900.00"), r.disponibleTipico) // 2800 - 3000 que faltan de gasto + 2100 de enero
        assertEquals(bd("1400.00"), r.disponiblePrudente)
    }

    @Test
    fun `si ya se registro mas de lo estimado, lo que falta es cero y nunca negativo`() {
        val registrado = mes(diciembre, ingresos = "50000", vivienda = "40000", alimentacion = "0", ocio = "9000", pagos = "5000")
        val r = proyectar(h = historial(enCurso = registrado))
        assertEquals(bd("4900.00"), r.disponibleTipico) // 2800 + 2100 de enero
        assertEquals(bd("500.00"), r.noEsencialEstimado) // solo enero
        assertEquals(bd("250.00"), r.recortable)
    }

    @Test
    fun `preguntar por este mes solo suma lo que falta de el`() {
        val r = proyectar(meses = 0)
        assertEquals(bd("4900.00"), r.disponibleTipico)
        assertEquals(bd("4650.00"), r.disponiblePrudente)
        assertEquals(bd("500.00"), r.noEsencialEstimado)
        assertEquals(bd("250.00"), r.recortable)
    }

    @Test
    fun `el recorte es como maximo la mitad y se redondea hacia abajo al centavo`() {
        val r = proyectar(meses = 0, h = historial(iguales(3) { mes(it, ocio = "500.01") }))
        assertEquals(bd("500.01"), r.noEsencialEstimado)
        assertEquals(bd("250.00"), r.recortable)
    }

    @Test
    fun `los pagos de deuda historicos no se suman a las cuotas`() {
        val conPagos = tresMeses.map { it.copy(pagosDeuda = bd("5000")) }
        assertEquals(proyectar().disponibleTipico, proyectar(h = historial(conPagos)).disponibleTipico)
    }

    @Test
    fun `la reserva nunca entra en lo disponible, ni para que algo quepa`() {
        val sinFlujo = iguales(3) { mes(it, ingresos = "7000", ocio = "500", alimentacion = "1600") } // 7000 - 6100 - 900 = 0
        val r = proyectar("2800.01", h = historial(sinFlujo))
        assertEquals(bd("2800.00"), r.disponibleTipico)
        assertEquals(VeredictoDeViabilidad.CABE_CON_AJUSTES, r.veredicto) // solo recortando; nunca tocando los 7200
        assertEquals(VeredictoDeViabilidad.CABE_CON_AJUSTES, proyectar("3300", h = historial(sinFlujo)).veredicto)
        assertEquals(VeredictoDeViabilidad.NO_CABE, proyectar("3300.01", h = historial(sinFlujo)).veredicto)
    }

    @Test
    fun `lo disponible puede ser negativo`() {
        val deficit = iguales(3) { mes(it, ingresos = "3000") }
        val r = proyectar("1", h = historial(deficit))
        assertTrue(r.disponibleTipico.signum() < 0)
        assertEquals(VeredictoDeViabilidad.NO_CABE, r.veredicto)
    }

    // ---- el veredicto: los bordes exactos ---------------------------------------------------------------------------------

    @Test
    fun `bordes del veredicto`() {
        val casos = listOf(
            "0.01" to VeredictoDeViabilidad.CABE,
            "6500" to VeredictoDeViabilidad.CABE,
            "6500.01" to VeredictoDeViabilidad.CABE_CON_AJUSTES,
            "7000" to VeredictoDeViabilidad.CABE_CON_AJUSTES,
            "7000.01" to VeredictoDeViabilidad.CABE_CON_AJUSTES,
            "7500" to VeredictoDeViabilidad.CABE_CON_AJUSTES,
            "7500.01" to VeredictoDeViabilidad.NO_CABE,
            "8000" to VeredictoDeViabilidad.NO_CABE, // con todo el gasto no esencial cabría; con la mitad, no
        )
        for ((importe, esperado) in casos) assertEquals(esperado, proyectar(importe).veredicto, importe)
    }

    // ---- confianza --------------------------------------------------------------------------------------------------------

    @Test
    fun `la confianza sube con los meses cerrados`() {
        val esperado = mapOf(
            3 to ConfianzaDeProyeccion.BAJA, 5 to ConfianzaDeProyeccion.BAJA, 6 to ConfianzaDeProyeccion.MEDIA,
            11 to ConfianzaDeProyeccion.MEDIA, 12 to ConfianzaDeProyeccion.ALTA, 24 to ConfianzaDeProyeccion.ALTA,
        )
        for ((n, c) in esperado) assertEquals(c, proyectar(h = historial(iguales(n))).confianza, "$n meses")
    }

    @Test
    fun `variacion intermedia deja doce meses en media y variacion alta baja un nivel`() {
        fun alterno(n: Int, bajo: String, alto: String) = historial(iguales(n) { mes(it, ingresos = if (it.monthValue % 2 == 0) bajo else alto) })
        val intermedia = proyectar(h = alterno(12, "9100", "10900")) // rango 1800 / 10000 = 0.18
        assertEquals(ConfianzaDeProyeccion.MEDIA, intermedia.confianza)
        assertTrue(intermedia.motivosDeConfianza.isEmpty())
        val alta = proyectar(h = alterno(12, "5000", "15000"))
        assertEquals(ConfianzaDeProyeccion.BAJA, alta.confianza)
        assertEquals(listOf(MotivoDeConfianza.VARIACION_ALTA), alta.motivosDeConfianza)
    }

    @Test
    fun `saldos de hace mas de 45 dias bajan un nivel`() {
        val hoy = LocalDate.of(2026, 12, 4)
        val justo = proyectar(h = historial(iguales(6), saldoDesde = hoy.minusDays(45)))
        assertEquals(ConfianzaDeProyeccion.MEDIA, justo.confianza)
        val viejo = proyectar(h = historial(iguales(6), saldoDesde = hoy.minusDays(46)))
        assertEquals(ConfianzaDeProyeccion.BAJA, viejo.confianza)
        assertEquals(listOf(MotivoDeConfianza.SALDO_ANTIGUO), viejo.motivosDeConfianza)
    }

    @Test
    fun `mas de dos meses de horizonte deja la confianza en baja`() {
        assertEquals(ConfianzaDeProyeccion.ALTA, proyectar(meses = 2, h = historial(iguales(24))).confianza)
        val lejos = proyectar(meses = 3, h = historial(iguales(24)))
        assertEquals(ConfianzaDeProyeccion.BAJA, lejos.confianza)
        assertEquals(listOf(MotivoDeConfianza.HORIZONTE_LARGO), lejos.motivosDeConfianza)
    }

    // ---- estacionalidad ---------------------------------------------------------------------------------------------------

    private fun conEneroCaro(n: Int) = iguales(n) { if (it.monthValue == 1) mes(it, alimentacion = "9000") else mes(it) }

    @Test
    fun `con once meses no se compara con el ano anterior`() {
        assertEquals(bd("7000.00"), evaluador.estimar(conEneroCaro(11), enero).gastosPrudente)
    }

    @Test
    fun `con doce meses el mismo mes del ano anterior entra en el escenario prudente y no en el tipico`() {
        val e = evaluador.estimar(conEneroCaro(12), enero)
        assertEquals(bd("13500.00"), e.gastosPrudente)
        assertEquals(bd("7000.00"), e.gastosTipico)
        // Otro mes no se contagia.
        assertEquals(bd("7000.00"), evaluador.estimar(conEneroCaro(12), YearMonth.of(2027, 2)).gastosPrudente)
    }

    @Test
    fun `con dos observaciones hacia el mismo lado el tipico es su promedio`() {
        assertEquals(bd("13500.00"), evaluador.estimar(conEneroCaro(24), enero).gastosTipico)
        val opuestas = iguales(24) {
            when (it) {
                YearMonth.of(2026, 1) -> mes(it, alimentacion = "9000")
                YearMonth.of(2025, 1) -> mes(it, alimentacion = "100")
                else -> mes(it)
            }
        }
        assertEquals(bd("7000.00"), evaluador.estimar(opuestas, enero).gastosTipico)
    }

    // ---- gastos estables --------------------------------------------------------------------------------------------------

    @Test
    fun `estable es aparecer todos los meses con una amplitud de hasta 15 por ciento de la mediana`() {
        fun estable(vararg valores: String) = evaluador.estimar(
            valores.mapIndexed { i, v -> mes(YearMonth.of(2026, 9 + i), vivienda = v, alimentacion = "0", ocio = "0") },
            enero,
        ).gastoEstable
        assertEquals(bd("100.00"), estable("100", "100", "115"))
        assertEquals(bd("0.00"), estable("100", "100", "115.01"))
        assertEquals(bd("0.00"), estable("100", "0", "100")) // falta un mes
    }

    // ---- lectura del historial --------------------------------------------------------------------------------------------

    private class PeriodosFalsos(private val cerrados: Set<YearMonth>, private val abiertos: Set<YearMonth> = emptySet()) :
        PeriodoRepositorio by io.mockk.mockk() {
        val usuarios = mutableListOf<Long>()
        override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> {
            usuarios += usuarioId
            return meses.mapNotNull {
                when (it) {
                    in cerrados -> it to EstadoPeriodo.CERRADO
                    in abiertos -> it to EstadoPeriodo.ABIERTO
                    else -> null
                }
            }.toMap()
        }
    }

    private class MovimientosFalsos : MovimientoRepositorio by io.mockk.mockk() {
        val consultas = mutableListOf<Pair<Long, LocalDate>>()
        override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> {
            consultas += usuarioId to desde
            return listOf(
                TotalMovimientos(TipoMovimiento.INGRESO, CategoriaMovimiento.SALARIO, Fixtures.bd("100"), 1),
                TotalMovimientos(TipoMovimiento.GASTO, VIVIENDA, Fixtures.bd("40"), 1),
                TotalMovimientos(TipoMovimiento.PAGO_DEUDA, null, Fixtures.bd("7"), 1),
            )
        }
    }

    private fun leer(periodos: PeriodosFalsos, desde: Instant? = Instant.parse("2026-11-01T03:00:00Z"), movimientos: MovimientosFalsos = MovimientosFalsos()) =
        HistorialDesdeRepositorios(
            movimientos,
            periodos,
            object : PosicionPatrimonialRepositorio {
                override fun actual(usuarioId: Long) = PosicionActual(posicion(), desde)
            },
            7L,
            ZoneId.of("America/Mazatlan"),
            TransaccionesDirectas,
        ).leer(diciembre)

    private fun anteriores(n: Int) = (1..n).map { diciembre.minusMonths(it.toLong()) }.toSet()

    @Test
    fun `un mes abierto corta la secuencia y se pide cerrarlo`() {
        val h = leer(PeriodosFalsos(setOf(YearMonth.of(2026, 11), YearMonth.of(2026, 9)), abiertos = setOf(YearMonth.of(2026, 10))))
        assertEquals(listOf(YearMonth.of(2026, 11)), h.cerrados.map { it.mes })
        assertEquals(listOf(YearMonth.of(2026, 10)), h.porCerrar)
    }

    @Test
    fun `sin el mes anterior cerrado no cuenta ninguno y un mes sin cabecera no es cero`() {
        val h = leer(PeriodosFalsos(anteriores(6) - YearMonth.of(2026, 11)))
        assertTrue(h.cerrados.isEmpty())
        assertEquals(listOf(YearMonth.of(2026, 11)), h.porCerrar)
    }

    @Test
    fun `lee como maximo 24 meses, del mas antiguo al mas reciente, siempre del usuario indicado`() {
        val periodos = PeriodosFalsos(anteriores(30))
        val movimientos = MovimientosFalsos()
        val h = leer(periodos, movimientos = movimientos)
        assertEquals(24, h.cerrados.size)
        assertEquals(YearMonth.of(2024, 12), h.cerrados.first().mes)
        assertEquals(YearMonth.of(2026, 11), h.cerrados.last().mes)
        assertTrue(h.porCerrar.isEmpty())
        assertEquals(listOf(7L), periodos.usuarios.distinct())
        assertEquals(listOf(7L), movimientos.consultas.map { it.first }.distinct())
        assertEquals(25, movimientos.consultas.size) // 24 cerrados y el mes en curso
        assertEquals(bd("100"), h.enCurso.ingresos)
        assertEquals(mapOf(VIVIENDA to bd("40")), h.enCurso.gastosPorCategoria)
        assertEquals(bd("7"), h.enCurso.pagosDeuda)
    }

    @Test
    fun `la fecha del saldo se toma en la zona de negocio y sin datos no hay posicion`() {
        assertEquals(LocalDate.of(2026, 10, 31), leer(PeriodosFalsos(emptySet())).saldoDesde)
        val sin = leer(PeriodosFalsos(emptySet()), desde = null)
        assertNull(sin.posicion)
        assertNull(sin.saldoDesde)
    }

    // ---- textos -----------------------------------------------------------------------------------------------------------

    private fun texto(importe: String? = null, h: HistorialParaProyeccion = historial(), meses: Int = 1) =
        plantillas.redactar(RespuestaDeHerramienta.ViabilidadEvaluada(evaluador.evaluar(h, importe?.let(::bd), fecha(meses))))

    @Test
    fun `sin costo informa lo disponible, lo pide y recuerda el mes ya resuelto`() {
        val t = texto()
        assertEquals(enero, t.pideCosto)
        assertTrue("\$6,500.00 en un escenario prudente y \$7,000.00 en uno típico" in t.lineas[0], t.lineas[0])
        assertTrue(t.lineas.any { it.startsWith("¿Cuánto calculas que costará?") })
        assertFalse(t.lineas.any { "cabría:" in it })
        assertTrue(t.lineas.any { it.startsWith("Confianza baja: 3 meses cerrados seguidos, de septiembre de 2026 a noviembre de 2026.") })
    }

    @Test
    fun `los tres veredictos usan la formula acordada y nunca puedes viajar`() {
        assertTrue(texto("5000").lineas[0].startsWith("Con tus datos, este gasto cabría: \$5,000.00 en enero de 2027"))
        assertEquals("En el escenario prudente quedarían \$1,500.00 después del gasto.", texto("5000").lineas[3])
        assertEquals("Cabe en el escenario típico, pero en el prudente faltarían \$300.00.", texto("6800").lineas[3])
        assertEquals(
            "En el escenario típico faltarían \$500.00: habría que recortar al menos eso del gasto no esencial " +
                "(estimado hasta ese mes: \$1,000.00).",
            texto("7500").lineas[3],
        )
        assertTrue(texto("9000").lineas[0].startsWith("Con tus datos, este gasto no cabría sin tocar tu reserva"))
        assertEquals("Aun recortando la mitad del gasto no esencial estimado (\$1,000.00), faltarían \$1,500.00.", texto("9000").lineas[3])
        for (importe in listOf(null, "5000", "6800", "7500", "9000")) {
            val t = texto(importe)
            // La advertencia va siempre como segunda línea del cuerpo, nunca en los supuestos plegados.
            assertEquals("Es una estimación con tu historial: no es un análisis ni una garantía.", t.lineas[1], "$importe")
            assertFalse("puedes viajar" in t.comoTexto().lowercase())
            assertEquals(PlantillasDeRespuesta.DESCARGO, t.descargo)
            assertEquals(SupuestoViabilidad.entries.map { it.mensaje }, t.supuestos)
        }
        assertNull(texto("5000").pideCosto)
    }

    @Test
    fun `sin dinero fuera de la reserva se dice, y sin gasto no esencial no se habla de recortar`() {
        val deficit = historial(iguales(3) { mes(it, ingresos = "3000") })
        assertTrue("Con tus datos, hoy no hay dinero disponible fuera de tu reserva para este gasto." in texto(h = deficit).lineas)
        val sinOcio = historial(iguales(3) { mes(it, ocio = "0") })
        assertTrue(texto("999999", sinOcio).lineas[3].startsWith("No hay gasto no esencial estimado que recortar"))
    }

    @Test
    fun `sin historial suficiente no hay veredicto ni cifras y se dice que cerrar`() {
        val t = texto("5000", historial(iguales(1), porCerrar = listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 10))))
        assertTrue("necesito al menos 3 meses seguidos cerrados y tienes 1" in t.lineas[0], t.lineas[0])
        assertTrue(t.lineas[1].startsWith("Falta cerrar: septiembre de 2026 y octubre de 2026."))
        assertFalse("\$" in t.comoTexto())
        assertFalse("cabría:" in t.comoTexto())
        assertNull(t.pideCosto)
    }

    @Test
    fun `sin saldos y sin ingresos se dice que dato falta`() {
        assertTrue("necesito tus saldos" in texto(h = historial(pos = null)).lineas[0])
        assertTrue("no hay ingresos registrados" in texto(h = historial(iguales(3) { mes(it, ingresos = "0") })).lineas[0])
    }

    // ---- la herramienta ---------------------------------------------------------------------------------------------------

    @Test
    fun `la herramienta valida importe y fecha antes de leer y pide el historial del mes actual`() {
        val leidos = mutableListOf<YearMonth>()
        val h = HerramientasDeLectura(resolutor, SimuladorDeGasto(), { leidos += it; historial() }) { null }
        fun ejecutar(importe: String?, meses: Int) = h.ejecutar(SolicitudDeHerramienta.ViabilidadDeGasto(importe?.let(::bd), EnMeses(meses)))
        assertEquals(MotivoHerramientaRechazada.IMPORTE_INVALIDO, assertIs<RespuestaDeHerramienta.Rechazada>(ejecutar("0", 1)).motivo)
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, assertIs<RespuestaDeHerramienta.Rechazada>(ejecutar(null, 25)).motivoDeFecha)
        assertTrue(leidos.isEmpty())
        val r = assertIs<RespuestaDeHerramienta.ViabilidadEvaluada>(ejecutar("100", 1)).resultado
        assertEquals(enero, r.fecha.mes)
        assertEquals(listOf(diciembre), leidos)
    }
}
