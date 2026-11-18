package com.finsana.app.exportacion

import com.finsana.app.cuentas.CuentaId
import com.finsana.app.datos.Respaldo
import com.finsana.app.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.time.Instant

/** S2: exportación legible, cifrado opcional y recordatorios (lógica pura y almacén de archivo). */
class ExportacionTest {

    @get:Rule
    val carpeta = TemporaryFolder()

    private val t0 = Instant.parse("2026-11-18T12:00:00Z")

    private fun contenido() = Respaldo.Contenido(
        mapOf(
            "usuario" to listOf(mapOf("id" to 1L, "creado_en" to "2026-01-01T00:00:00Z")),
            "deuda" to listOf(mapOf("id" to 1L, "usuario_id" to 1L, "nombre" to "Tarjeta", "saldo" to "1500.00")),
            "activo" to listOf(mapOf("id" to 1L, "usuario_id" to 1L, "nombre" to "Ahorro", "valor" to "9000.00")),
            "pasivo" to emptyList(),
            "registro_mensual" to listOf(mapOf("id" to 1L, "usuario_id" to 1L, "periodo" to "2026-10-01")),
            "saldo_periodo" to listOf(mapOf("id" to 1L, "usuario_id" to 1L, "periodo" to "2026-10-01", "efectivo" to "500.00")),
            "movimiento" to listOf(mapOf("id" to 1L, "usuario_id" to 1L, "monto" to "100.00", "descripcion" to "Café «ñ»")),
            "analisis_financiero" to listOf(
                mapOf("id" to 10L, "usuario_id" to 1L, "periodo" to "2026-10-01", "excedente" to "300.00"),
                mapOf("id" to 11L, "usuario_id" to 1L, "periodo" to "2026-09-01", "excedente" to "-20.00"),
            ),
            "recomendacion" to listOf(
                mapOf("id" to 1L, "analisis_id" to 10L, "codigo" to "MANTENER_PLAN", "titulo" to "Sigue así"),
                mapOf("id" to 2L, "analisis_id" to 10L, "codigo" to "EXCEDENTE_BAJO", "titulo" to "Más ahorro"),
                mapOf("id" to 3L, "analisis_id" to 11L, "codigo" to "EXCEDENTE_NEGATIVO", "titulo" to "Cuidado"),
            ),
            "perfil_financiero" to listOf(mapOf("usuario_id" to 1L, "objetivo" to "AHORRAR")),
        ),
        emptyMap(),
    )

    // ------------------------------------------------------------------------------------------------ JSON legible
    @Test
    fun `el JSON legible trae las secciones pedidas y es un JSON valido`() {
        val bytes = ExportacionLegible.serializar(contenido(), 4, t0)
        val m = Json.leer(String(bytes, Charsets.UTF_8)) as Map<*, *>
        assertEquals("finsana-exportacion", m["formato"])
        assertEquals(t0.toString(), m["creadoEn"])
        for (s in listOf("deudas", "activos", "pasivos", "movimientos", "periodos", "saldos", "analisis", "perfil")) assertNotNull("falta $s", m[s])
        assertEquals(1, (m["deudas"] as List<*>).size)
        assertEquals(0, (m["pasivos"] as List<*>).size)
        assertEquals("Café «ñ»", ((m["movimientos"] as List<*>)[0] as Map<*, *>)["descripcion"])
    }

    @Test
    fun `cada analisis lleva su resultado y sus propias recomendaciones`() {
        val m = ExportacionLegible.construir(contenido(), 4, t0)
        val analisis = m["analisis"] as List<*>
        assertEquals(2, analisis.size)
        val a10 = analisis[0] as Map<*, *>
        assertEquals("300.00", a10["excedente"])
        assertEquals(listOf("MANTENER_PLAN", "EXCEDENTE_BAJO"), (a10["recomendaciones"] as List<*>).map { (it as Map<*, *>)["codigo"] })
        assertEquals(listOf("EXCEDENTE_NEGATIVO"), ((analisis[1] as Map<*, *>)["recomendaciones"] as List<*>).map { (it as Map<*, *>)["codigo"] })
        assertFalse("la clave interna analisis_id no se repite", (a10["recomendaciones"] as List<*>).any { (it as Map<*, *>).containsKey("analisis_id") })
    }

    @Test
    fun `no se exporta la tabla interna de usuario ni los identificadores de usuario`() {
        val m = ExportacionLegible.construir(contenido(), 4, t0)
        assertFalse(m.containsKey("usuario"))
        assertFalse(Json.escribir(m).contains("usuario_id"))
    }

    @Test
    fun `el JSON esta indentado para leerlo a simple vista y termina en salto de linea`() {
        val texto = String(ExportacionLegible.serializar(contenido(), 4, t0), Charsets.UTF_8)
        assertTrue(texto.lines().size > 30)
        assertTrue(texto.contains("\n  \"deudas\": ["))
        assertTrue(texto.endsWith("}\n"))
    }

    @Test
    fun `sin datos la exportacion tiene todas las secciones vacias`() {
        val vacio = Respaldo.Contenido(emptyMap(), emptyMap())
        val m = ExportacionLegible.construir(vacio, 4, t0)
        for (s in listOf("deudas", "activos", "pasivos", "movimientos", "periodos", "saldos", "analisis", "perfil")) assertEquals(0, (m[s] as List<*>).size)
    }

    @Test
    fun `el resumen cuenta cada seccion`() {
        val r = ExportacionLegible.resumen(contenido())
        assertEquals(1, r["deudas"]); assertEquals(2, r["analisis"]); assertEquals(3, r["recomendaciones"]); assertEquals(0, r["pasivos"])
    }

    // ------------------------------------------------------------------------------------------------ cifrado
    private val claro = "{\"dato\":\"financiero\"}".toByteArray()

    @Test
    fun `cifrar y descifrar con la misma contrasena devuelve exactamente el original`() {
        val c = CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000)
        assertTrue(CifradoExportacion.esCifrado(c))
        assertFalse(String(c, Charsets.UTF_8).contains("financiero"))
        assertArrayEquals(claro, CifradoExportacion.descifrar(c, "una-contraseña-larga"))
    }

    @Test
    fun `una contrasena incorrecta no descifra`() {
        val c = CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000)
        try {
            CifradoExportacion.descifrar(c, "otra-contraseña-larga")
            fail("debía rechazar la contraseña")
        } catch (e: CifradoExportacion.ContrasenaIncorrecta) {
            // esperado
        }
    }

    @Test
    fun `un archivo alterado no descifra`() {
        val c = String(CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000), Charsets.UTF_8)
        val m = (Json.leer(c) as Map<*, *>).toMutableMap()
        val datos = java.util.Base64.getDecoder().decode(m["datos"] as String)
        datos[0] = (datos[0] + 1).toByte()
        m["datos"] = java.util.Base64.getEncoder().encodeToString(datos)
        try {
            CifradoExportacion.descifrar(Json.escribir(m).toByteArray(), "una-contraseña-larga")
            fail("debía detectar la alteración")
        } catch (e: CifradoExportacion.ContrasenaIncorrecta) {
            // esperado
        }
    }

    @Test
    fun `lo que no es una exportacion cifrada se rechaza con un error propio`() {
        for (basura in listOf("", "hola", "{}", "{\"formato\":\"otro\"}", "[1]", "{\"formato\":\"finsana-exportacion-cifrada\",\"version\":1}")) {
            assertFalse(CifradoExportacion.esCifrado(basura.toByteArray()) && basura.length < 10)
            try {
                CifradoExportacion.descifrar(basura.toByteArray(), "una-contraseña-larga")
                fail("debía rechazar «$basura»")
            } catch (e: CifradoExportacion.ArchivoNoValido) {
                // esperado
            }
        }
    }

    @Test
    fun `cada cifrado usa sal y nonce nuevos`() {
        val a = CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000)
        val b = CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000)
        assertNotEquals(String(a), String(b))
    }

    @Test
    fun `la contrasena debe tener entre 8 y 128 caracteres`() {
        assertFalse(CifradoExportacion.contrasenaValida("corta"))
        assertTrue(CifradoExportacion.contrasenaValida("12345678"))
        assertTrue(CifradoExportacion.contrasenaValida("x".repeat(128)))
        assertFalse(CifradoExportacion.contrasenaValida("x".repeat(129)))
        try {
            CifradoExportacion.cifrar(claro, "corta")
            fail("debía rechazar la contraseña corta")
        } catch (e: IllegalArgumentException) {
            // esperado
        }
    }

    @Test
    fun `cifrado con los parametros por omision tambien es reversible`() {
        val c = CifradoExportacion.cifrar(claro, "una-contraseña-larga")
        assertArrayEquals(claro, CifradoExportacion.descifrar(c, "una-contraseña-larga"))
        assertEquals(CifradoExportacion.ITERACIONES.toLong(), ((Json.leer(String(c)) as Map<*, *>)["iteraciones"] as java.math.BigDecimal).toLong())
    }

    @Test
    fun `un numero de iteraciones absurdo en el archivo se rechaza antes de gastar tiempo`() {
        val c = (Json.leer(String(CifradoExportacion.cifrar(claro, "una-contraseña-larga", iteraciones = 2_000))) as Map<*, *>).toMutableMap()
        c["iteraciones"] = 2_000_000_000
        try {
            CifradoExportacion.descifrar(Json.escribir(c).toByteArray(), "una-contraseña-larga")
            fail("debía rechazarlo")
        } catch (e: CifradoExportacion.ArchivoNoValido) {
            // esperado
        }
    }

    // ------------------------------------------------------------------------------------------------ recordatorios
    private fun nuevo(primer: Instant = t0) = EstadoDeExportacion(primerAcceso = primer)

    @Test
    fun `al primer acceso se recuerda una vez, mientras nunca se haya exportado`() {
        val e = nuevo()
        assertEquals(MotivoRecordatorio.PRIMER_ACCESO, RecordatorioExportacion.motivo(e, t0))
        val visto = RecordatorioExportacion.pospuesto(e, t0)
        assertNull(RecordatorioExportacion.motivo(visto, t0.plus(Duration.ofDays(1))))
    }

    @Test
    fun `tras 90 dias sin exportar se recuerda y antes no`() {
        val e = RecordatorioExportacion.pospuesto(nuevo(), t0).copy(avisoPospuestoHasta = null)
        assertNull(RecordatorioExportacion.motivo(e, t0.plus(Duration.ofDays(89))))
        assertEquals(MotivoRecordatorio.PERIODICO, RecordatorioExportacion.motivo(e, t0.plus(Duration.ofDays(90))))
    }

    @Test
    fun `exportar reinicia la cuenta de 90 dias y anota cuando y como`() {
        val e = RecordatorioExportacion.exportada(nuevo(), t0.plus(Duration.ofDays(100)), "legible", true)
        assertNull(RecordatorioExportacion.motivo(e, t0.plus(Duration.ofDays(100))))
        assertNull(RecordatorioExportacion.motivo(e, t0.plus(Duration.ofDays(189))))
        assertEquals(MotivoRecordatorio.PERIODICO, RecordatorioExportacion.motivo(e, t0.plus(Duration.ofDays(190))))
        assertEquals("legible", e.ultimoTipo)
        assertEquals(true, e.ultimaCifrada)
        assertEquals(0L, RecordatorioExportacion.diasDesdeUltima(e, t0.plus(Duration.ofDays(100))))
        assertEquals(10L, RecordatorioExportacion.diasDesdeUltima(e, t0.plus(Duration.ofDays(110))))
    }

    @Test
    fun `Mas tarde pospone el aviso periodico una semana y vuelve`() {
        val vencido = EstadoDeExportacion(primerAcceso = t0, primerAvisoVisto = true)
        val ahora = t0.plus(Duration.ofDays(95))
        assertEquals(MotivoRecordatorio.PERIODICO, RecordatorioExportacion.motivo(vencido, ahora))
        val pospuesto = RecordatorioExportacion.pospuesto(vencido, ahora)
        assertNull(RecordatorioExportacion.motivo(pospuesto, ahora.plus(Duration.ofDays(6))))
        assertEquals(MotivoRecordatorio.PERIODICO, RecordatorioExportacion.motivo(pospuesto, ahora.plus(Duration.ofDays(7))))
    }

    @Test
    fun `sin ninguna exportacion nunca se dice cuantos dias`() {
        assertNull(RecordatorioExportacion.diasDesdeUltima(nuevo(), t0))
    }

    // ------------------------------------------------------------------------------------------------ almacen por cuenta
    private val cuenta = CuentaId.de("eeeeeeee-0000-4000-8000-000000000001")
    private val otra = CuentaId.de("ffffffff-0000-4000-8000-000000000002")

    @Test
    fun `el almacen crea el registro del primer acceso y lo conserva`() {
        val a = AlmacenDeExportacion(carpeta.root, cuenta)
        assertEquals(t0, a.leer(t0).primerAcceso)
        assertEquals("el primer acceso no cambia con el tiempo", t0, a.leer(t0.plus(Duration.ofDays(30))).primerAcceso)
        assertTrue(File(carpeta.root, "exportacion-${cuenta.huella}.json").exists())
    }

    @Test
    fun `lo guardado se lee igual y cada cuenta tiene el suyo`() {
        val a = AlmacenDeExportacion(carpeta.root, cuenta)
        val e = EstadoDeExportacion(t0, t0.plusSeconds(60), "respaldo", false, true, t0.plusSeconds(120))
        a.guardar(e)
        assertEquals(e, a.leer(t0))
        assertEquals(t0.plus(Duration.ofDays(2)), AlmacenDeExportacion(carpeta.root, otra).leer(t0.plus(Duration.ofDays(2))).primerAcceso)
        assertEquals(e, a.leer(t0))
    }

    @Test
    fun `un archivo danado se reemplaza por uno nuevo sin lanzar`() {
        val a = AlmacenDeExportacion(carpeta.root, cuenta)
        a.guardar(EstadoDeExportacion(t0, t0, "legible", true, true, null))
        File(carpeta.root, "exportacion-${cuenta.huella}.json").writeText("{ esto no es json")
        val e = a.leer(t0.plus(Duration.ofDays(1)))
        assertEquals(t0.plus(Duration.ofDays(1)), e.primerAcceso)
        assertNull(e.ultimaExportacion)
    }

    @Test
    fun `el almacen no guarda contrasenas ni datos financieros`() {
        val a = AlmacenDeExportacion(carpeta.root, cuenta)
        a.guardar(RecordatorioExportacion.exportada(nuevo(), t0, "legible", true))
        val texto = File(carpeta.root, "exportacion-${cuenta.huella}.json").readText()
        assertFalse(texto.contains("contrasena", ignoreCase = true) || texto.contains(cuenta.uid) || texto.contains("@"))
    }
}
