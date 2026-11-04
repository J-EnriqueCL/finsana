package com.finsana.api

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import kotlin.test.assertEquals

@Testcontainers(disabledWithoutDocker = true)
class MovimientosApiTest : ApiBase() {

    @BeforeEach
    fun relojPorDefecto() = fijarReloj() // 2026-11-03 12:00 en Mazatlán

    @AfterEach
    fun restaurarReloj() = fijarReloj()

    private fun cuerpo(r: ResultActions): String = r.andReturn().response.contentAsString

    private fun duenoDe(movimientoId: Long): Long =
        jdbc.queryForObject("SELECT usuario_id FROM movimiento WHERE id = ?", Long::class.javaObjectType, movimientoId)!!

    // --- CRUD

    @Test
    fun `crear devuelve 201 con Location, importes como cadena y sin exponer al propietario`() {
        val a = crearUsuario()

        val r = POST("/api/v1/movimientos", a, movimientoJson(concepto = "Super"))
            .andExpect(status().isCreated)
            .andExpect(header().string("Location", org.hamcrest.Matchers.matchesPattern(".*/api/v1/movimientos/\\d+")))
            .andExpect(jsonPath("$.id").isNumber)
            .andExpect(jsonPath("$.tipo").value("GASTO"))
            .andExpect(jsonPath("$.monto").value("150.50"))
            .andExpect(jsonPath("$.monto").isString)
            .andExpect(jsonPath("$.fecha").value("2026-11-03"))
            .andExpect(jsonPath("$.categoria").value("ALIMENTACION"))
            .andExpect(jsonPath("$.concepto").value("Super"))
            .andExpect(jsonPath("$.usuarioId").doesNotExist())
            .andExpect(jsonPath("$.creadoEn").exists())
        val id = Regex(""""id":(\d+)""").find(cuerpo(r))!!.groupValues[1].toLong()
        assertEquals(a, duenoDe(id))
    }

    @Test
    fun `consultar, reemplazar y eliminar un movimiento propio`() {
        val a = crearUsuario()
        val id = crearMovimiento(a, movimientoJson())

        GET("/api/v1/movimientos/$id", a).andExpect(status().isOk).andExpect(jsonPath("$.monto").value("150.50"))

        PUT("/api/v1/movimientos/$id", a, movimientoJson(monto = "99.99", categoria = "SALUD", fecha = "2026-11-02", concepto = "Farmacia"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.monto").value("99.99"))
            .andExpect(jsonPath("$.categoria").value("SALUD"))
            .andExpect(jsonPath("$.fecha").value("2026-11-02"))
            .andExpect(jsonPath("$.concepto").value("Farmacia"))
        assertEquals(a, duenoDe(id)) // el propietario no cambia al editar

        DELETE("/api/v1/movimientos/$id", a).andExpect(status().isNoContent)
        GET("/api/v1/movimientos/$id", a).andExpect(status().isNotFound)
    }

    // --- Validación de formato (400)

    @Test
    fun `los datos mal formados se rechazan con 400 y detalle por campo`() {
        val a = crearUsuario()

        listOf(
            movimientoJson(monto = "0") to "monto",
            movimientoJson(monto = "-5") to "monto",
            movimientoJson(monto = "10.123") to "monto",
            movimientoJson(concepto = "x".repeat(201)) to "concepto",
        ).forEach { (json, campo) ->
            POST("/api/v1/movimientos", a, json)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
                .andExpect(jsonPath("$.detalles[?(@.campo=='$campo')]").exists())
        }
        POST("/api/v1/movimientos", a, """{"monto":"10","fecha":"2026-11-03","categoria":"SALUD"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
            .andExpect(jsonPath("$.detalles[?(@.campo=='tipo')]").exists())
        POST("/api/v1/movimientos", a, """{"tipo":"GASTO","fecha":"2026-11-03","categoria":"SALUD"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detalles[?(@.campo=='monto')]").exists())
        assertEquals(0L, GET("/api/v1/movimientos", a).andReturn().response.contentAsString.let { Regex(""""total":(\d+)""").find(it)!!.groupValues[1].toLong() })
    }

    @Test
    fun `un cuerpo ilegible, un enum desconocido o una fecha mal escrita son CUERPO_INVALIDO`() {
        val a = crearUsuario()

        listOf(
            "{ esto no es json",
            movimientoJson(tipo = "TRANSFERENCIA"),
            movimientoJson(categoria = "COMPRAS"),
            movimientoJson(fecha = "03/11/2026"),
            """{"tipo":"GASTO","monto":"abc","fecha":"2026-11-03","categoria":"SALUD"}""",
        ).forEach { json ->
            POST("/api/v1/movimientos", a, json)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        }
    }

    // --- Reglas de negocio (422)

    @Test
    fun `las combinaciones invalidas de tipo, categoria y deuda son MOVIMIENTO_INVALIDO`() {
        val a = crearUsuario()
        val deuda = crearDeuda(a, "5000", "500")

        listOf(
            movimientoJson(categoria = null), // gasto sin categoría
            movimientoJson(categoria = "SALARIO"), // gasto con categoría de ingreso
            movimientoJson(tipo = "INGRESO", categoria = "VIVIENDA"),
            movimientoJson(tipo = "PAGO_DEUDA", categoria = null, deudaId = null), // pago sin deuda
            movimientoJson(tipo = "PAGO_DEUDA", categoria = "VIVIENDA", deudaId = deuda), // pago con categoría
            movimientoJson(categoria = "VIVIENDA", deudaId = deuda), // gasto con deuda
        ).forEach { json ->
            POST("/api/v1/movimientos", a, json)
                .andExpect(status().isUnprocessableEntity)
                .andExpect(jsonPath("$.codigo").value("MOVIMIENTO_INVALIDO"))
        }
    }

    @Test
    fun `una fecha futura o demasiado antigua se rechaza sin tolerancia`() {
        val a = crearUsuario()

        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-04"))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.codigo").value("FECHA_FUTURA"))
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "1999-12-31"))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.codigo").value("FECHA_INVALIDA"))
        POST("/api/v1/movimientos", a, movimientoJson(concepto = "   "))
            .andExpect(status().isUnprocessableEntity)
            .andExpect(jsonPath("$.codigo").value("CONCEPTO_INVALIDO"))
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-03")).andExpect(status().isCreated) // hoy sí
    }

    @Test
    fun `el limite de fecha es la medianoche de la zona de negocio, no la de UTC`() {
        val a = crearUsuario()

        // 2026-11-04T06:59:59Z = 2026-11-03 23:59:59 en Mazatlán: el día 4 aún no empieza.
        fijarReloj("2026-11-04T06:59:59Z")
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-04")).andExpect(status().isUnprocessableEntity)
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-03")).andExpect(status().isCreated)

        // Un segundo después empieza el día 4 en Mazatlán.
        fijarReloj("2026-11-04T07:00:00Z")
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-04")).andExpect(status().isCreated)
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-11-05")).andExpect(status().isUnprocessableEntity)
    }

    // --- Mes cerrado (409)

    @Test
    fun `un mes cerrado no admite crear, editar ni borrar movimientos hasta reabrirlo`() {
        val a = crearUsuario()
        val id = crearMovimiento(a, movimientoJson(fecha = "2026-10-10", monto = "100.00"))
        POST("/api/v1/periodos/2026-10/cerrar", a).andExpect(status().isOk)

        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2026-10-11"))
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_CERRADO"))
        PUT("/api/v1/movimientos/$id", a, movimientoJson(fecha = "2026-10-10", monto = "999.00"))
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_CERRADO"))
        DELETE("/api/v1/movimientos/$id", a)
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_CERRADO"))
        // Mover un movimiento de un mes abierto hacia el mes cerrado también se rechaza.
        val deNoviembre = crearMovimiento(a, movimientoJson(fecha = "2026-11-02"))
        PUT("/api/v1/movimientos/$deNoviembre", a, movimientoJson(fecha = "2026-10-20"))
            .andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_CERRADO"))

        // Se puede consultar y el dato quedó intacto.
        GET("/api/v1/movimientos/$id", a).andExpect(status().isOk).andExpect(jsonPath("$.monto").value("100.00"))
        GET("/api/v1/movimientos/$deNoviembre", a).andExpect(jsonPath("$.fecha").value("2026-11-02"))

        POST("/api/v1/periodos/2026-10/reabrir", a).andExpect(status().isOk)
        PUT("/api/v1/movimientos/$id", a, movimientoJson(fecha = "2026-10-10", monto = "120.00")).andExpect(status().isOk)
    }

    // --- Propiedad (404) y pagos a deudas ajenas

    @Test
    fun `un usuario recibe 404 idéntico al de un recurso inexistente en los movimientos de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val delA = crearMovimiento(a, movimientoJson(monto = "100.00"))
        val inexistente = delA + 100_000

        val esperado = cuerpo(GET("/api/v1/movimientos/$inexistente", b).andExpect(status().isNotFound))
        assertEquals(esperado, cuerpo(GET("/api/v1/movimientos/$delA", b).andExpect(status().isNotFound)))
        assertEquals(esperado, cuerpo(PUT("/api/v1/movimientos/$delA", b, movimientoJson(monto = "1.00")).andExpect(status().isNotFound)))
        assertEquals(esperado, cuerpo(DELETE("/api/v1/movimientos/$delA", b).andExpect(status().isNotFound)))

        // El movimiento de A no cambió ni de dueño ni de valor.
        assertEquals(a, duenoDe(delA))
        GET("/api/v1/movimientos/$delA", a).andExpect(status().isOk).andExpect(jsonPath("$.monto").value("100.00"))
    }

    @Test
    fun `las listas y los resumenes de un usuario no incluyen datos de otro`() {
        val a = crearUsuario()
        val b = crearUsuario()
        crearMovimiento(a, movimientoJson(monto = "100.00"))

        GET("/api/v1/movimientos", b)
            .andExpect(jsonPath("$.total").value(0))
            .andExpect(jsonPath("$.elementos.length()").value(0))
            .andExpect(jsonPath("$.resumenFiltrado.gastosConsumo").value("0.00"))
        GET("/api/v1/periodos/2026-11/resumen", b)
            .andExpect(jsonPath("$.gastosConsumo").value("0.00"))
            .andExpect(jsonPath("$.cantidadMovimientos").value(0))
        GET("/api/v1/periodos/2026-11/resumen", a).andExpect(jsonPath("$.gastosConsumo").value("100.00"))
    }

    @Test
    fun `un pago asociado a la deuda de otro usuario se rechaza igual que a una deuda inexistente`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val deudaDeA = crearDeuda(a, "5000", "500")
        val pagoAjeno = movimientoJson(tipo = "PAGO_DEUDA", monto = "500", categoria = null, deudaId = deudaDeA)

        val esperado = cuerpo(
            POST("/api/v1/movimientos", b, movimientoJson(tipo = "PAGO_DEUDA", monto = "500", categoria = null, deudaId = deudaDeA + 100_000))
                .andExpect(status().isNotFound),
        )
        assertEquals(esperado, cuerpo(POST("/api/v1/movimientos", b, pagoAjeno).andExpect(status().isNotFound)))
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM movimiento WHERE usuario_id = ?", Int::class.javaObjectType, b))

        // El dueño sí puede registrar el pago.
        POST("/api/v1/movimientos", a, pagoAjeno).andExpect(status().isCreated).andExpect(jsonPath("$.deudaId").value(deudaDeA))
    }

    // --- El propietario no se elige ni se cambia

    @Test
    fun `no se acepta usuarioId en el cuerpo al crear ni al editar`() {
        val a = crearUsuario()
        val b = crearUsuario()

        POST("/api/v1/movimientos", a, movimientoJson(extra = ""","usuarioId":$b"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
            .andExpect(jsonPath("$.detalles[0].campo").value("usuarioId"))
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM movimiento WHERE usuario_id IN (?, ?)", Int::class.javaObjectType, a, b))

        val id = crearMovimiento(a, movimientoJson())
        PUT("/api/v1/movimientos/$id", a, movimientoJson(extra = ""","usuarioId":$b"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        assertEquals(a, duenoDe(id))
    }

    // --- Lista: filtros, orden, paginación y resumen del conjunto filtrado

    private fun sembrar(a: Long): Long {
        val deuda = crearDeuda(a, "5000", "500")
        crearMovimiento(a, movimientoJson(fecha = "2026-10-31", monto = "999.00", categoria = "VIVIENDA"))
        crearMovimiento(a, movimientoJson(fecha = "2026-11-01", monto = "10.00", categoria = "ALIMENTACION"))
        crearMovimiento(a, movimientoJson(tipo = "INGRESO", fecha = "2026-11-01", monto = "1000.00", categoria = "SALARIO"))
        crearMovimiento(a, movimientoJson(fecha = "2026-11-02", monto = "20.00", categoria = "ALIMENTACION"))
        crearMovimiento(a, movimientoJson(tipo = "PAGO_DEUDA", fecha = "2026-11-02", monto = "50.00", categoria = null, deudaId = deuda))
        crearMovimiento(a, movimientoJson(fecha = "2026-11-03", monto = "30.00", categoria = "TRANSPORTE"))
        return deuda
    }

    @Test
    fun `el resumen filtrado cubre todo el conjunto filtrado y no solo la pagina`() {
        val a = crearUsuario()
        sembrar(a)

        // Noviembre tiene 5 movimientos; se pide una página de 2.
        GET("/api/v1/movimientos?mes=2026-11&pagina=0&tamano=2", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.elementos.length()").value(2))
            .andExpect(jsonPath("$.total").value(5))
            .andExpect(jsonPath("$.totalPaginas").value(3))
            .andExpect(jsonPath("$.pagina").value(0))
            .andExpect(jsonPath("$.tamano").value(2))
            .andExpect(jsonPath("$.resumenFiltrado.ingresosNetos").value("1000.00"))
            .andExpect(jsonPath("$.resumenFiltrado.gastosConsumo").value("60.00")) // 10 + 20 + 30, no solo lo de la página
            .andExpect(jsonPath("$.resumenFiltrado.pagosDeudaReales").value("50.00"))
            .andExpect(jsonPath("$.resumenFiltrado.cantidad").value(5))
        // La última página tiene 1 elemento y el resumen sigue siendo el del conjunto completo.
        GET("/api/v1/movimientos?mes=2026-11&pagina=2&tamano=2", a)
            .andExpect(jsonPath("$.elementos.length()").value(1))
            .andExpect(jsonPath("$.resumenFiltrado.gastosConsumo").value("60.00"))
            .andExpect(jsonPath("$.resumenFiltrado.cantidad").value(5))
    }

    @Test
    fun `el resumen filtrado coincide con la suma de todas las paginas bajo cada filtro`() {
        val a = crearUsuario()
        sembrar(a)

        val filtros = listOf("", "?mes=2026-11", "?tipo=GASTO", "?categoria=ALIMENTACION", "?mes=2026-11&tipo=GASTO", "?mes=2026-10")
        filtros.forEach { filtro ->
            val sep = if (filtro.isEmpty()) "?" else "&"
            var gastos = BigDecimal.ZERO
            var ingresos = BigDecimal.ZERO
            var pagos = BigDecimal.ZERO
            var cantidad = 0
            var resumenGastos = ""
            for (pagina in 0..6) {
                val json = cuerpo(GET("/api/v1/movimientos$filtro${sep}pagina=$pagina&tamano=2", a).andExpect(status().isOk))
                resumenGastos = Regex(""""gastosConsumo":"([\d.]+)"""").find(json)!!.groupValues[1]
                val elementos = Regex("""\{"id":\d+,"tipo":"(\w+)","monto":"([\d.]+)"""").findAll(json).toList()
                if (elementos.isEmpty()) break
                elementos.forEach {
                    val monto = BigDecimal(it.groupValues[2])
                    when (it.groupValues[1]) { "GASTO" -> gastos += monto; "INGRESO" -> ingresos += monto; else -> pagos += monto }
                    cantidad++
                }
            }
            val completo = cuerpo(GET("/api/v1/movimientos$filtro${sep}tamano=100", a))
            assertEquals(0, gastos.compareTo(BigDecimal(Regex(""""gastosConsumo":"([\d.]+)"""").find(completo)!!.groupValues[1])), "gastos con filtro '$filtro'")
            assertEquals(0, ingresos.compareTo(BigDecimal(Regex(""""ingresosNetos":"([\d.]+)"""").find(completo)!!.groupValues[1])), "ingresos con filtro '$filtro'")
            assertEquals(0, pagos.compareTo(BigDecimal(Regex(""""pagosDeudaReales":"([\d.]+)"""").find(completo)!!.groupValues[1])), "pagos con filtro '$filtro'")
            assertEquals(cantidad.toLong(), Regex(""""cantidad":(\d+)""").find(completo)!!.groupValues[1].toLong(), "cantidad con filtro '$filtro'")
            assertEquals(resumenGastos, Regex(""""gastosConsumo":"([\d.]+)"""").find(completo)!!.groupValues[1])
        }
    }

    @Test
    fun `filtra por mes, tipo y categoria`() {
        val a = crearUsuario()
        sembrar(a)

        GET("/api/v1/movimientos?mes=2026-10", a).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.elementos[0].monto").value("999.00"))
        GET("/api/v1/movimientos?mes=2026-11&tipo=GASTO", a).andExpect(jsonPath("$.total").value(3))
        GET("/api/v1/movimientos?mes=2026-11&tipo=INGRESO", a).andExpect(jsonPath("$.total").value(1))
        GET("/api/v1/movimientos?tipo=PAGO_DEUDA", a).andExpect(jsonPath("$.total").value(1))
        GET("/api/v1/movimientos?categoria=ALIMENTACION", a)
            .andExpect(jsonPath("$.total").value(2))
            .andExpect(jsonPath("$.resumenFiltrado.gastosConsumo").value("30.00"))
        GET("/api/v1/movimientos?categoria=ALIMENTACION&mes=2026-10", a).andExpect(jsonPath("$.total").value(0))
        GET("/api/v1/movimientos", a).andExpect(jsonPath("$.total").value(6))
    }

    @Test
    fun `el orden es estable con fecha descendente y luego id descendente, sin repetir ni omitir`() {
        val a = crearUsuario()
        val ids = (1..7).map { crearMovimiento(a, movimientoJson(fecha = "2026-11-02", monto = "$it.00")) }
        val ultimo = crearMovimiento(a, movimientoJson(fecha = "2026-11-03", monto = "9.00"))

        val vistos = (0..3).flatMap { pagina ->
            val json = cuerpo(GET("/api/v1/movimientos?pagina=$pagina&tamano=3", a))
            Regex("""\{"id":(\d+),""").findAll(json).map { it.groupValues[1].toLong() }.toList()
        }

        assertEquals(listOf(ultimo) + ids.reversed(), vistos)
        assertEquals(vistos.size, vistos.toSet().size)
    }

    @Test
    fun `los parametros de lista invalidos son PARAMETRO_INVALIDO`() {
        val a = crearUsuario()

        listOf(
            "tamano=0", "tamano=101", "pagina=-1", "mes=2026-13", "mes=octubre", "tipo=FOO", "categoria=FOO", "pagina=abc",
        ).forEach { consulta ->
            GET("/api/v1/movimientos?$consulta", a)
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
        }
    }
}
