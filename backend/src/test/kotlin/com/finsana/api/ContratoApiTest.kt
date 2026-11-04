package com.finsana.api

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.testcontainers.junit.jupiter.Testcontainers
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Testcontainers(disabledWithoutDocker = true)
class ContratoApiTest : ApiBase() {

    @BeforeEach
    fun relojPorDefecto() = fijarReloj()

    @AfterEach
    fun restaurarReloj() = fijarReloj()

    // --- Contexto y catálogos

    @Test
    fun `el contexto devuelve la fecha de negocio en la zona de negocio`() {
        val a = crearUsuario()

        GET("/api/v1/contexto", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.fechaNegocio").value("2026-11-03"))
            .andExpect(jsonPath("$.zonaHoraria").value("America/Mazatlan"))

        fijarReloj("2026-11-04T06:59:59Z") // aún 3 de noviembre en Mazatlán, ya 4 en UTC
        GET("/api/v1/contexto", a).andExpect(jsonPath("$.fechaNegocio").value("2026-11-03"))
        fijarReloj("2026-11-04T07:00:00Z")
        GET("/api/v1/contexto", a).andExpect(jsonPath("$.fechaNegocio").value("2026-11-04"))
    }

    @Test
    fun `el catalogo expone tipos, categorias con su bandera esencial y los pagos sin categoria`() {
        val a = crearUsuario()

        GET("/api/v1/categorias", a)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tiposMovimiento.length()").value(3))
            .andExpect(jsonPath("$.categorias.length()").value(11))
            .andExpect(jsonPath("$.categorias[?(@.codigo=='VIVIENDA')].esencial").value(true))
            .andExpect(jsonPath("$.categorias[?(@.codigo=='ENTRETENIMIENTO')].esencial").value(false))
            .andExpect(jsonPath("$.categorias[?(@.codigo=='SALARIO')].tipo").value("INGRESO"))
            .andExpect(jsonPath("$.categorias[?(@.tipo=='PAGO_DEUDA')]").isEmpty)
            .andExpect(jsonPath("$.tiposActivo.length()").value(5))
            .andExpect(jsonPath("$.tiposDeuda.length()").value(6))
    }

    // --- Formato: importes como cadena, el resto como número

    @Test
    fun `los importes viajan como cadena y los demas numeros siguen siendo numeros`() {
        val a = crearUsuario()
        crearMovimiento(a, movimientoJson(monto = "10.00"))

        GET("/api/v1/movimientos", a)
            .andExpect(jsonPath("$.elementos[0].monto").isString)
            .andExpect(jsonPath("$.elementos[0].id").isNumber)
            .andExpect(jsonPath("$.total").isNumber)
            .andExpect(jsonPath("$.pagina").isNumber)
            .andExpect(jsonPath("$.tamano").isNumber)
            .andExpect(jsonPath("$.totalPaginas").isNumber)
            .andExpect(jsonPath("$.resumenFiltrado.gastosConsumo").isString)
            .andExpect(jsonPath("$.resumenFiltrado.cantidad").isNumber)
        GET("/api/v1/periodos/2026-11/resumen", a)
            .andExpect(jsonPath("$.egresosTotales").isString)
            .andExpect(jsonPath("$.tasaExcedente.valor").isEmpty) // sin ingresos: null con motivo
            .andExpect(jsonPath("$.cantidadMovimientos").isNumber)
    }

    @Test
    fun `los importes cero se escriben con dos decimales`() {
        val a = crearUsuario()

        GET("/api/v1/movimientos", a).andExpect(jsonPath("$.resumenFiltrado.ingresosNetos").value("0.00"))
        GET("/api/v1/periodos/2026-11/resumen", a).andExpect(jsonPath("$.excedente").value("0.00"))
    }

    // --- Errores: formato único, sin filtrar detalles internos

    @Test
    fun `todo error tiene codigo, mensaje y detalles, sin trazas ni nombres de clases`() {
        val a = crearUsuario()
        val respuestas = listOf(
            GET("/api/v1/no-existe", a),
            GET("/api/v1/movimientos/abc", a),
            GET("/api/v1/movimientos/999999999", a),
            POST("/api/v1/movimientos", a, "{ roto"),
            POST("/api/v1/movimientos", a, """{"tipo":"GASTO"}"""),
            POST("/api/v1/movimientos", a, movimientoJson(fecha = "2027-01-01")),
            GET("/api/v1/periodos/xx", a),
            POST("/api/v1/periodos/2026-11/cerrar", a),
            DELETE("/api/v1/categorias", a),
            GET("/api/v1/contexto", usuario = null),
        ).map { it.andReturn().response }

        respuestas.forEach { r ->
            val cuerpo = r.contentAsString
            assertTrue(r.status in 400..499, "estado inesperado ${r.status}: $cuerpo")
            assertTrue(Regex(""""codigo":"[A-Z_]+"""").containsMatchIn(cuerpo), "sin codigo: $cuerpo")
            assertTrue(""""mensaje":""" in cuerpo && """"detalles":""" in cuerpo, "formato incompleto: $cuerpo")
            listOf("Exception", "com.finsana", "org.springframework", "kotlin.", "java.", "\tat ", "stackTrace", "jakarta").forEach {
                assertFalse(it in cuerpo, "el error filtra '$it': $cuerpo")
            }
        }
    }

    @Test
    fun `un tipo de contenido incorrecto es 415 y un metodo inexistente es 405`() {
        val a = crearUsuario()

        mvc.perform(
            post("/api/v1/movimientos").with(sesionDe(a)).cookie(jakarta.servlet.http.Cookie("XSRF-TOKEN", TOKEN_CSRF_PRUEBA)).header("X-XSRF-TOKEN", TOKEN_CSRF_PRUEBA).contentType(MediaType.TEXT_PLAIN).content("hola"),
        ).andExpect(status().isUnsupportedMediaType).andExpect(jsonPath("$.codigo").value("TIPO_DE_CONTENIDO_NO_SOPORTADO"))
        POST("/api/v1/categorias", a, "{}").andExpect(status().isMethodNotAllowed).andExpect(jsonPath("$.codigo").value("METODO_NO_PERMITIDO"))
    }

    @Test
    fun `los codigos de error de negocio y de conflicto son estables`() {
        val a = crearUsuario()

        POST("/api/v1/periodos/2026-11/cerrar", a).andExpect(status().isConflict).andExpect(jsonPath("$.codigo").value("PERIODO_NO_TERMINADO"))
        POST("/api/v1/movimientos", a, movimientoJson(fecha = "2027-01-01")).andExpect(status().isUnprocessableEntity).andExpect(jsonPath("$.codigo").value("FECHA_FUTURA"))
        GET("/api/v1/movimientos/999999999", a).andExpect(status().isNotFound).andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"))
        GET("/api/v1/movimientos?tamano=0", a).andExpect(status().isBadRequest).andExpect(jsonPath("$.codigo").value("PARAMETRO_INVALIDO"))
    }
}
