package com.finsana.finanzas.domain

import com.finsana.finanzas.domain.ExpresionDeFecha.EnMeses
import com.finsana.finanzas.domain.ExpresionDeFecha.MesCalendario
import com.finsana.finanzas.domain.Fixtures.bd
import com.finsana.finanzas.domain.Fixtures.posicion
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Tipos de apoyo de la prueba de exposición: de primer nivel, porque la reflexión de firmas falla con clases locales.
data class IntermedioDePrueba(val posicion: PosicionPatrimonial)

data class RespuestaFalsaDePrueba(val lista: List<IntermedioDePrueba>)

class HerramientasDeLecturaTest {

    private val reloj = Clock.fixed(Instant.parse("2026-11-29T20:00:00Z"), ZoneOffset.UTC)
    private val resolutor = ResolutorDeFechas(reloj, ZoneId.of("America/Mazatlan"))

    /** Estas pruebas no usan el historial: leerlo es un fallo. La viabilidad se prueba en `ViabilidadDeGastoTest`. */
    private val sinHistorial = FuenteDeHistorial { error("no debía leerse el historial") }

    private fun herramientas(pos: PosicionPatrimonial? = posicion()) =
        HerramientasDeLectura(resolutor, SimuladorDeGasto(), sinHistorial) { pos }

    @Test
    fun `resuelve una fecha`() {
        val r = herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(EnMeses(2)))
        assertEquals(YearMonth.of(2027, 1), assertIs<RespuestaDeHerramienta.FechaDeterminada>(r).fecha.mes)
    }

    @Test
    fun `simula un gasto con la posicion actual`() {
        val r = herramientas().ejecutar(SolicitudDeHerramienta.SimularGasto(bd("3000"), EnMeses(2)))
        val s = assertIs<RespuestaDeHerramienta.GastoSimulado>(r).simulacion
        assertEquals(bd("7000"), s.liquidoDespues)
        assertEquals(YearMonth.of(2027, 1), s.fecha.mes)
    }

    @Test
    fun `sin saldos declarados no inventa un cero`() {
        val r = herramientas(pos = null).ejecutar(SolicitudDeHerramienta.SimularGasto(bd("3000"), EnMeses(1)))
        assertEquals(MotivoHerramientaRechazada.SIN_SALDOS, assertIs<RespuestaDeHerramienta.Rechazada>(r).motivo)
    }

    @Test
    fun `importe cero se rechaza antes de leer saldos`() {
        var consultas = 0
        val h = HerramientasDeLectura(resolutor, SimuladorDeGasto(), sinHistorial) { consultas++; posicion() }
        val r = h.ejecutar(SolicitudDeHerramienta.SimularGasto(bd("0"), EnMeses(1)))
        assertEquals(MotivoHerramientaRechazada.IMPORTE_INVALIDO, assertIs<RespuestaDeHerramienta.Rechazada>(r).motivo)
        assertEquals(0, consultas)
    }

    @Test
    fun `fecha fuera de horizonte o pasada se rechaza con su motivo`() {
        val lejos = herramientas().ejecutar(SolicitudDeHerramienta.SimularGasto(bd("100"), EnMeses(25)))
        val rl = assertIs<RespuestaDeHerramienta.Rechazada>(lejos)
        assertEquals(MotivoHerramientaRechazada.FECHA_NO_RESUELTA, rl.motivo)
        assertEquals(MotivoFechaNoResuelta.FUERA_DE_HORIZONTE, rl.motivoDeFecha)

        val pasada = herramientas().ejecutar(SolicitudDeHerramienta.ResolverFecha(MesCalendario(2026, 1)))
        assertEquals(MotivoFechaNoResuelta.MES_PASADO, assertIs<RespuestaDeHerramienta.Rechazada>(pasada).motivoDeFecha)
    }

    @Test
    fun `las herramientas no leen saldos si la fecha no se resuelve`() {
        var consultas = 0
        val h = HerramientasDeLectura(resolutor, SimuladorDeGasto(), sinHistorial) { consultas++; posicion() }
        h.ejecutar(SolicitudDeHerramienta.SimularGasto(bd("100"), EnMeses(99)))
        assertEquals(0, consultas)
    }

    // ---- Prueba de exposición -------------------------------------------------------------------------------------------

    /** Los únicos tipos que pueden aparecer en lo que entra y sale de las herramientas. Cualquier otro es una exposición. */
    private val tiposPermitidos: Set<Class<*>> = setOf(
        // valores
        BigDecimal::class.java, YearMonth::class.java, LocalDate::class.java, String::class.java,
        Int::class.javaPrimitiveType!!, Long::class.javaPrimitiveType!!, Boolean::class.javaPrimitiveType!!,
        List::class.java,
        // tipos propios de la feature
        SolicitudDeHerramienta::class.java, SolicitudDeHerramienta.ResolverFecha::class.java,
        SolicitudDeHerramienta.SimularGasto::class.java, SolicitudDeHerramienta.ViabilidadDeGasto::class.java,
        ExpresionDeFecha::class.java, ExpresionDeFecha.EnMeses::class.java, ExpresionDeFecha.MesCalendario::class.java,
        RespuestaDeHerramienta::class.java, RespuestaDeHerramienta.FechaDeterminada::class.java,
        RespuestaDeHerramienta.GastoSimulado::class.java, RespuestaDeHerramienta.Rechazada::class.java,
        FechaResuelta::class.java, ResultadoSimulacion::class.java, SupuestoSimulacion::class.java,
        MotivoHerramientaRechazada::class.java, MotivoFechaNoResuelta::class.java,
        // viabilidad: solo agregados proyectados; ni movimientos, ni posición, ni historial
        RespuestaDeHerramienta.ViabilidadEvaluada::class.java, ResultadoViabilidad::class.java,
        ResultadoViabilidad.SinSaldos::class.java, ResultadoViabilidad.HistorialInsuficiente::class.java,
        ResultadoViabilidad.SinIngresos::class.java, ResultadoViabilidad.Proyectada::class.java, EstimacionDeMes::class.java,
        VeredictoDeViabilidad::class.java, ConfianzaDeProyeccion::class.java, MotivoDeConfianza::class.java,
        SupuestoViabilidad::class.java,
    )

    private fun clasesDe(tipo: Type, salida: MutableSet<Class<*>>) {
        when (tipo) {
            is Class<*> -> salida += tipo
            is ParameterizedType -> {
                clasesDe(tipo.rawType, salida)
                tipo.actualTypeArguments.forEach { clasesDe(it, salida) }
            }
            is WildcardType -> (tipo.upperBounds + tipo.lowerBounds).forEach { clasesDe(it, salida) }
            else -> salida += Any::class.java // variable de tipo u otra forma que no se puede acotar: se marcará como violación
        }
    }

    /** Recorre, con tipos anidados y subclases selladas, todo lo alcanzable desde [raices] y devuelve las clases fuera de [permitidos]. */
    private fun violaciones(raices: List<Class<*>>, permitidos: Set<Class<*>>): Set<Class<*>> {
        val vistas = LinkedHashSet<Class<*>>()
        val pendientes = ArrayDeque(raices)
        while (pendientes.isNotEmpty()) {
            val c = pendientes.removeFirst()
            if (!vistas.add(c)) continue
            if (c !in permitidos) continue // ya es una violación; no se sigue por dentro
            if (c.isPrimitive || c.name.startsWith("java.")) continue
            c.permittedSubclasses?.forEach { pendientes += it }
            if (!c.isEnum) {
                for (campo in c.declaredFields) {
                    if (Modifier.isStatic(campo.modifiers)) continue
                    val encontradas = LinkedHashSet<Class<*>>()
                    clasesDe(campo.genericType, encontradas)
                    pendientes += encontradas
                }
            }
        }
        return vistas.filterTo(LinkedHashSet()) { it !in permitidos }
    }

    @Test
    fun `solo la lista cerrada de tipos entra y sale de las herramientas`() {
        val v = violaciones(
            listOf(SolicitudDeHerramienta::class.java, RespuestaDeHerramienta::class.java),
            tiposPermitidos,
        )
        assertTrue(v.isEmpty(), "Tipos expuestos fuera de la lista cerrada: ${v.map { it.name }}")
    }

    @Test
    fun `la prueba de exposicion detecta un tipo anidado que no debe salir`() {
        // Si alguien añade PosicionPatrimonial o un Movimiento a una respuesta, aunque sea dentro de otro tipo, la prueba debe fallar.
        val v = violaciones(
            listOf(RespuestaFalsaDePrueba::class.java),
            tiposPermitidos + RespuestaFalsaDePrueba::class.java + IntermedioDePrueba::class.java,
        )
        assertTrue(PosicionPatrimonial::class.java in v)
        assertTrue(Movimiento::class.java !in v)
    }

    @Test
    fun `una unica puerta publica de ejecucion y ninguna dependencia de escritura`() {
        val publicos = HerramientasDeLectura::class.java.declaredMethods
            .filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }
            .map { it.name }
        assertEquals(listOf("ejecutar"), publicos)

        val dependencias = HerramientasDeLectura::class.java.declaredConstructors
            .flatMap { it.parameterTypes.toList() }
            .filter { it.name != "kotlin.jvm.internal.DefaultConstructorMarker" }
            .toSet()
        assertEquals(
            setOf(
                ResolutorDeFechas::class.java, SimuladorDeGasto::class.java, FuenteDeHistorial::class.java,
                FuenteDePosicionActual::class.java,
            ),
            dependencias,
        )
        // La fuente de posición solo lee.
        assertEquals(listOf("posicionActual"), FuenteDePosicionActual::class.java.declaredMethods.map { it.name })
        // La del historial, también.
        assertEquals(listOf("leer"), FuenteDeHistorial::class.java.declaredMethods.map { it.name })
    }

    @Test
    fun `ninguna solicitud posible apunta a un repositorio o servicio`() {
        val nombres = SolicitudDeHerramienta::class.java.permittedSubclasses!!.map { it.simpleName }.toSet()
        assertEquals(setOf("ResolverFecha", "SimularGasto", "ViabilidadDeGasto"), nombres)
        assertNull(SolicitudDeHerramienta::class.java.declaredFields.firstOrNull { !Modifier.isStatic(it.modifiers) })
    }
}
