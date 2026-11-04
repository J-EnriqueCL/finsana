package com.finsana.api

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertEquals

@Testcontainers(disabledWithoutDocker = true)
class PatrimonioApiTest : ApiBase() {

    @BeforeEach
    fun relojPorDefecto() = fijarReloj()

    private fun idDe(r: ResultActions): Long =
        Regex(""""id":(\d+)""").find(r.andReturn().response.contentAsString)!!.groupValues[1].toLong()

    private fun cuerpo(r: ResultActions): String = r.andReturn().response.contentAsString

    private fun duenoDe(tabla: String, id: Long): Long =
        jdbc.queryForObject("SELECT usuario_id FROM $tabla WHERE id = ?", Long::class.javaObjectType, id)!!

    private fun deudaJson(nombre: String = "Tarjeta", saldo: String = "5000.00", pago: String = "500.00", extra: String = "") =
        """{"nombre":"$nombre","tipo":"TARJETA_CREDITO","saldoActual":"$saldo","pagoMensual":"$pago","tasaInteresAnual":"45.50"$extra}"""

    private fun crearDeudaApi(usuario: Long, json: String = deudaJson()): Long =
        idDe(POST("/api/v1/deudas", usuario, json).andExpect(status().isCreated))

    // ------------------------------------------------------------------------------------------ deudas

    @Test
    fun `crear y consultar una deuda con importes como cadena`() {
        val a = crearUsuario()

        val r = POST("/api/v1/deudas", a, deudaJson())
            .andExpect(status().isCreated)
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.nombre").value("Tarjeta"))
            .andExpect(jsonPath("$.tipo").value("TARJETA_CREDITO"))
            .andExpect(jsonPath("$.saldoActual").value("5000.00"))
            .andExpect(jsonPath("$.pagoMensual").value("500.00"))
            .andExpect(jsonPath("$.tasaInteresAnual").value("45.50"))
            .andExpect(jsonPath("$.activa").value(true))
            .andExpect(jsonPath("$.usuarioId").doesNotExist())
        val id = idDe(r)

        assertEquals(a, duenoDe("deuda", id))
        GET("/api/v1/deudas/$id", a).andExpect(status().isOk).andExpect(jsonPath("$.id").value(id))
    }

    @Test
    fun `la lista de deudas tiene orden estable y admite filtrar por activa`() {
        val a = crearUsuario()
        crearDeudaApi(a, deudaJson(nombre = "Banco B"))
        val inactiva = crearDeudaApi(a, deudaJson(nombre = "Banco A"))
        crearDeudaApi(a, deudaJson(nombre = "Banco C"))
        PUT("/api/v1/deudas/$inactiva", a, """{"nombre":"Banco A","tipo":"OTRA","pagoMensual":"100.00","activa":false}""").andExpect(status().isOk)

        GET("/api/v1/deudas", a)
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].nombre").value("Banco A"))
            .andExpect(jsonPath("$[2].nombre").value("Banco C"))
        GET("/api/v1/deudas?activa=false", a).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(inactiva))
        GET("/api/v1/deudas?activa=true", a).andExpect(jsonPath("$.length()").value(2))
        GET("/api/v1/deudas?activa=quizas", a).andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
    }

    @Test
    fun `editar una deuda no toca el saldo y las deudas se desactivan, no se borran`() {
        val a = crearUsuario()
        val id = crearDeudaApi(a, deudaJson(saldo = "5000.00"))

        PUT("/api/v1/deudas/$id", a, """{"nombre":"Tarjeta Oro","tipo":"TARJETA_CREDITO","pagoMensual":"750.00","tasaInteresAnual":"30.00","activa":false}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.nombre").value("Tarjeta Oro"))
            .andExpect(jsonPath("$.pagoMensual").value("750.00"))
            .andExpect(jsonPath("$.activa").value(false))
            .andExpect(jsonPath("$.saldoActual").value("5000.00"))
        // El saldo no es editable por esta vía.
        PUT("/api/v1/deudas/$id", a, """{"nombre":"X","tipo":"OTRA","pagoMensual":"1.00","activa":true,"saldoActual":"1.00"}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        // No existe borrado de deudas.
        DELETE("/api/v1/deudas/$id", a).andExpect(status().isMethodNotAllowed).andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"))
        GET("/api/v1/deudas/$id", a).andExpect(status().isOk)
    }

    @Test
    fun `registrar un pago no cambia el saldo, que solo cambia con la operacion explicita`() {
        val a = crearUsuario()
        val deuda = crearDeudaApi(a, deudaJson(saldo = "5000.00", pago = "500.00"))

        POST("/api/v1/movimientos", a, movimientoJson(tipo = "PAGO_DEUDA", monto = "500.00", categoria = null, deudaId = deuda))
            .andExpect(status().isCreated)
        GET("/api/v1/deudas/$deuda", a).andExpect(jsonPath("$.saldoActual").value("5000.00"))

        PATCH("/api/v1/deudas/$deuda/saldo", a, """{"saldo":"4650.25"}""")
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.saldoActual").value("4650.25"))
        GET("/api/v1/deudas/$deuda", a).andExpect(jsonPath("$.saldoActual").value("4650.25"))
        PATCH("/api/v1/deudas/$deuda/saldo", a, """{"saldo":"-1"}""").andExpect(status().isBadRequest)
        PATCH("/api/v1/deudas/$deuda/saldo", a, """{"saldo":"10.123"}""").andExpect(status().isBadRequest)
        PATCH("/api/v1/deudas/$deuda/saldo", a, """{}""").andExpect(status().isBadRequest)
    }

    @Test
    fun `una deuda ajena es un 404 identico al de una inexistente y no cambia`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val deudaDeA = crearDeudaApi(a, deudaJson(saldo = "5000.00"))
        val esperado = cuerpo(GET("/api/v1/deudas/${deudaDeA + 100_000}", b).andExpect(status().isNotFound))

        assertEquals(esperado, cuerpo(GET("/api/v1/deudas/$deudaDeA", b).andExpect(status().isNotFound)))
        assertEquals(
            esperado,
            cuerpo(PUT("/api/v1/deudas/$deudaDeA", b, """{"nombre":"Hack","tipo":"OTRA","pagoMensual":"1.00","activa":false}""").andExpect(status().isNotFound)),
        )
        assertEquals(esperado, cuerpo(PATCH("/api/v1/deudas/$deudaDeA/saldo", b, """{"saldo":"1.00"}""").andExpect(status().isNotFound)))
        GET("/api/v1/deudas", b).andExpect(jsonPath("$.length()").value(0))

        GET("/api/v1/deudas/$deudaDeA", a)
            .andExpect(jsonPath("$.nombre").value("Tarjeta"))
            .andExpect(jsonPath("$.saldoActual").value("5000.00"))
            .andExpect(jsonPath("$.activa").value(true))
        assertEquals(a, duenoDe("deuda", deudaDeA))
    }

    @Test
    fun `los datos de deuda invalidos se rechazan y no se acepta usuarioId`() {
        val a = crearUsuario()
        val b = crearUsuario()

        POST("/api/v1/deudas", a, deudaJson(nombre = ""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("VALIDACION_FALLIDA"))
        POST("/api/v1/deudas", a, deudaJson(saldo = "-1.00")).andExpect(status().isBadRequest)
        POST("/api/v1/deudas", a, deudaJson(nombre = "x".repeat(121))).andExpect(status().isBadRequest)
        POST("/api/v1/deudas", a, """{"nombre":"X","tipo":"CRIPTO","saldoActual":"1","pagoMensual":"1"}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        POST("/api/v1/deudas", a, deudaJson(extra = ""","usuarioId":$b"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.detalles[0].campo").value("usuarioId"))
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM deuda WHERE usuario_id IN (?, ?)", Int::class.javaObjectType, a, b))
    }

    // ------------------------------------------------------------------------------------------ activos

    private fun activoJson(nombre: String = "Cuenta", tipo: String = "LIQUIDO", valor: String = "7200.00", extra: String = "") =
        """{"nombre":"$nombre","tipo":"$tipo","valor":"$valor"$extra}"""

    private fun crearActivoApi(usuario: Long, json: String = activoJson()): Long =
        idDe(POST("/api/v1/activos", usuario, json).andExpect(status().isCreated))

    @Test
    fun `crear, listar, editar y eliminar un activo propio`() {
        val a = crearUsuario()

        val id = idDe(
            POST("/api/v1/activos", a, activoJson(nombre = "Cuenta"))
                .andExpect(status().isCreated)
                .andExpect(jsonPath("$.valor").value("7200.00"))
                .andExpect(jsonPath("$.esReservaEmergencia").value(false))
                .andExpect(jsonPath("$.usuarioId").doesNotExist()),
        )
        crearActivoApi(a, activoJson(nombre = "Auto", tipo = "VEHICULO", valor = "90000.00"))

        GET("/api/v1/activos", a).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].nombre").value("Auto"))
        PUT("/api/v1/activos/$id", a, """{"nombre":"Cuenta principal","valor":"8000.50"}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.nombre").value("Cuenta principal")).andExpect(jsonPath("$.valor").value("8000.50"))
        DELETE("/api/v1/activos/$id", a).andExpect(status().isNoContent)
        GET("/api/v1/activos/$id", a).andExpect(status().isNotFound)
    }

    @Test
    fun `el tipo de un activo es inmutable`() {
        val a = crearUsuario()
        val id = crearActivoApi(a)

        PUT("/api/v1/activos/$id", a, """{"nombre":"Cuenta","valor":"1.00","tipo":"INVERSION"}""")
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        GET("/api/v1/activos/$id", a).andExpect(jsonPath("$.tipo").value("LIQUIDO")).andExpect(jsonPath("$.valor").value("7200.00"))
    }

    @Test
    fun `la reserva de emergencia solo aplica a activos liquidos`() {
        val a = crearUsuario()
        val liquido = crearActivoApi(a, activoJson(tipo = "LIQUIDO"))
        val inversion = crearActivoApi(a, activoJson(nombre = "Fondo", tipo = "INVERSION", valor = "5000.00"))

        PUT("/api/v1/activos/$liquido/reserva-emergencia", a, """{"esReserva":true}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.esReservaEmergencia").value(true))
        PUT("/api/v1/activos/$inversion/reserva-emergencia", a, """{"esReserva":true}""")
            .andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("RESERVA_NO_LIQUIDA"))
        GET("/api/v1/activos/$inversion", a).andExpect(jsonPath("$.esReservaEmergencia").value(false))
        PUT("/api/v1/activos/$liquido/reserva-emergencia", a, """{}""").andExpect(status().isBadRequest)

        // La reserva se refleja en los saldos sugeridos, dentro de los totales (no se suma dos veces).
        GET("/api/v1/periodos/2026-10/saldos/sugeridos", a)
            .andExpect(jsonPath("$.posicion.reservaEmergencia").value("7200.00"))
            .andExpect(jsonPath("$.posicion.activosTotales").value("12200.00"))

        PUT("/api/v1/activos/$liquido/reserva-emergencia", a, """{"esReserva":false}""")
            .andExpect(status().isOk).andExpect(jsonPath("$.esReservaEmergencia").value(false))
    }

    @Test
    fun `un activo ajeno es 404 en todas las operaciones y no cambia`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val delA = crearActivoApi(a)
        val esperado = cuerpo(GET("/api/v1/activos/${delA + 100_000}", b).andExpect(status().isNotFound))

        assertEquals(esperado, cuerpo(GET("/api/v1/activos/$delA", b).andExpect(status().isNotFound)))
        assertEquals(esperado, cuerpo(PUT("/api/v1/activos/$delA", b, """{"nombre":"Hack","valor":"1.00"}""").andExpect(status().isNotFound)))
        assertEquals(esperado, cuerpo(DELETE("/api/v1/activos/$delA", b).andExpect(status().isNotFound)))
        assertEquals(esperado, cuerpo(PUT("/api/v1/activos/$delA/reserva-emergencia", b, """{"esReserva":true}""").andExpect(status().isNotFound)))
        GET("/api/v1/activos", b).andExpect(jsonPath("$.length()").value(0))

        GET("/api/v1/activos/$delA", a)
            .andExpect(jsonPath("$.nombre").value("Cuenta"))
            .andExpect(jsonPath("$.valor").value("7200.00"))
            .andExpect(jsonPath("$.esReservaEmergencia").value(false))
        assertEquals(a, duenoDe("activo", delA))
    }

    @Test
    fun `los datos de activo invalidos se rechazan y no se acepta usuarioId`() {
        val a = crearUsuario()
        val b = crearUsuario()

        POST("/api/v1/activos", a, activoJson(valor = "-1.00")).andExpect(status().isBadRequest)
        POST("/api/v1/activos", a, activoJson(nombre = "   ")).andExpect(status().isBadRequest)
        POST("/api/v1/activos", a, activoJson(tipo = "ORO")).andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("CUERPO_INVALIDO"))
        POST("/api/v1/activos", a, activoJson(extra = ""","usuarioId":$b"""))
            .andExpect(status().isBadRequest).andExpect(jsonPath("$.detalles[0].campo").value("usuarioId"))
        POST("/api/v1/activos", a, activoJson(extra = ""","esReservaEmergencia":true"""))
            .andExpect(status().isBadRequest) // la marca solo se cambia con su endpoint
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM activo WHERE usuario_id IN (?, ?)", Int::class.javaObjectType, a, b))
    }

    // ------------------------------------------------------------------------------------------ pasivos

    private fun pasivoJson(nombre: String = "Cuenta por pagar", monto: String = "400.00") = """{"nombre":"$nombre","monto":"$monto"}"""

    @Test
    fun `crear, listar, editar y eliminar un pasivo propio`() {
        val a = crearUsuario()

        val id = idDe(
            POST("/api/v1/pasivos", a, pasivoJson())
                .andExpect(status().isCreated)
                .andExpect(jsonPath("$.monto").value("400.00"))
                .andExpect(jsonPath("$.usuarioId").doesNotExist()),
        )
        GET("/api/v1/pasivos", a).andExpect(jsonPath("$.length()").value(1))
        PUT("/api/v1/pasivos/$id", a, pasivoJson(nombre = "Cuenta", monto = "10.50"))
            .andExpect(status().isOk).andExpect(jsonPath("$.monto").value("10.50"))
        assertEquals(a, duenoDe("pasivo", id))
        DELETE("/api/v1/pasivos/$id", a).andExpect(status().isNoContent)
        GET("/api/v1/pasivos/$id", a).andExpect(status().isNotFound)
    }

    @Test
    fun `un pasivo ajeno es 404 y los datos invalidos se rechazan`() {
        val a = crearUsuario()
        val b = crearUsuario()
        val id = idDe(POST("/api/v1/pasivos", a, pasivoJson()).andExpect(status().isCreated))

        GET("/api/v1/pasivos/$id", b).andExpect(status().isNotFound).andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"))
        PUT("/api/v1/pasivos/$id", b, pasivoJson(monto = "1.00")).andExpect(status().isNotFound)
        DELETE("/api/v1/pasivos/$id", b).andExpect(status().isNotFound)
        GET("/api/v1/pasivos/$id", a).andExpect(jsonPath("$.monto").value("400.00"))
        assertEquals(a, duenoDe("pasivo", id))

        POST("/api/v1/pasivos", a, pasivoJson(monto = "-5")).andExpect(status().isBadRequest)
        POST("/api/v1/pasivos", a, pasivoJson(nombre = "")).andExpect(status().isBadRequest)
        POST("/api/v1/pasivos", a, """{"nombre":"X","monto":"1","usuarioId":$b}""").andExpect(status().isBadRequest)
    }
}
