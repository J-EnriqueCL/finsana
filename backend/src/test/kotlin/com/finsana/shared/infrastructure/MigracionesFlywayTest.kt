package com.finsana.shared.infrastructure

import org.flywaydb.core.Flyway
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Aplica las migraciones Flyway sobre un PostgreSQL 16 real (Testcontainers) y comprueba las
 * restricciones del esquema.
 *
 * `disabledWithoutDocker = true`: si Docker no está disponible la clase se OMITE (aparece como
 * "skipped" con el motivo), no hace fallar el build.
 */
@Testcontainers(disabledWithoutDocker = true)
class MigracionesFlywayTest {

    companion object {
        // Estático: un único contenedor compartido por todos los tests de la clase.
        @Container
        @JvmStatic
        private val postgres = PostgresContainer("postgres:16")

        @BeforeAll
        @JvmStatic
        fun migrar() {
            val resultado = Flyway.configure()
                .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            assertEquals(7, resultado.migrationsExecuted)
            assertTrue(resultado.success)
        }
    }

    private fun conexion(): Connection =
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password)

    private fun ejecutar(sql: String) = conexion().use { c -> c.createStatement().use { it.execute(sql) } }

    private fun consultarEntero(sql: String): Int = conexion().use { c ->
        c.createStatement().use { s -> s.executeQuery(sql).use { rs -> rs.next(); rs.getInt(1) } }
    }

    private fun insertarYObtenerId(sql: String): Long = conexion().use { c ->
        c.createStatement().use { s -> s.executeQuery("$sql RETURNING id").use { rs -> rs.next(); rs.getLong(1) } }
    }

    private fun crearUsuario(email: String): Long =
        insertarYObtenerId("INSERT INTO usuario (email, password_hash, nombre) VALUES ('$email', 'hash', 'Test')")

    private fun insertarActivo(usuarioId: Long, tipo: String): Long =
        insertarYObtenerId("INSERT INTO activo (usuario_id, nombre, tipo, valor) VALUES ($usuarioId, 'x', '$tipo', 1000)")

    private fun insertarDeuda(usuarioId: Long): Long = insertarYObtenerId(
        "INSERT INTO deuda (usuario_id, nombre, tipo, saldo_actual, pago_mensual) VALUES ($usuarioId, 'd', 'OTRA', 5000, 500)",
    )

    private fun insertarRegistro(usuarioId: Long, periodo: String): Long =
        insertarYObtenerId("INSERT INTO registro_mensual (usuario_id, periodo) VALUES ($usuarioId, '$periodo')")

    private fun movimiento(
        usuarioId: Long, tipo: String, monto: String = "100", categoria: String? = null, deudaId: Long? = null,
        concepto: String? = null,
    ): String {
        val cat = categoria?.let { "'$it'" } ?: "NULL"
        val deuda = deudaId?.toString() ?: "NULL"
        val con = concepto?.let { "'$it'" } ?: "NULL"
        return "INSERT INTO movimiento (usuario_id, tipo, categoria, deuda_id, monto, fecha, concepto) " +
            "VALUES ($usuarioId, '$tipo', $cat, $deuda, $monto, '2026-10-15', $con)"
    }

    // --- V1 a V3 (esquema original)

    @Test
    fun `se crean todas las tablas`() {
        val esperadas = listOf(
            "usuario", "registro_mensual", "deuda", "activo", "pasivo", "inversion",
            "analisis_financiero", "recomendacion", "movimiento", "saldo_periodo",
        )
        esperadas.forEach { tabla ->
            val n = consultarEntero(
                "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = '$tabla'",
            )
            assertEquals(1, n, "Falta la tabla $tabla")
        }
    }

    @Test
    fun `el correo es unico sin distinguir mayusculas`() {
        crearUsuario("unico@finsana.test")
        assertFailsWith<SQLException> { crearUsuario("UNICO@finsana.test") }
    }

    @Test
    fun `activo solo admite los tipos definidos`() {
        val u = crearUsuario("activo@finsana.test")
        listOf("LIQUIDO", "INVERSION", "INMUEBLE", "VEHICULO", "OTRO").forEach { insertarActivo(u, it) }
        assertFailsWith<SQLException> { insertarActivo(u, "CRIPTO") }
    }

    @Test
    fun `inversion solo cuelga de un activo de tipo INVERSION y valida el porcentaje`() {
        val u = crearUsuario("inversion@finsana.test")
        val inversion = insertarActivo(u, "INVERSION")
        val liquido = insertarActivo(u, "LIQUIDO")

        ejecutar("INSERT INTO inversion (activo_id, tipo_instrumento, perfil_riesgo, porcentaje_del_activo) VALUES ($inversion, 'ACCIONES', 'ALTO', 60)")
        assertFailsWith<SQLException> {
            ejecutar("INSERT INTO inversion (activo_id, tipo_instrumento, perfil_riesgo, porcentaje_del_activo) VALUES ($liquido, 'ACCIONES', 'ALTO', 60)")
        }
        assertFailsWith<SQLException> {
            ejecutar("INSERT INTO inversion (activo_id, tipo_instrumento, perfil_riesgo, porcentaje_del_activo) VALUES ($inversion, 'BONOS', 'BAJO', 0)")
        }
        assertFailsWith<SQLException> {
            ejecutar("INSERT INTO inversion (activo_id, tipo_instrumento, perfil_riesgo, porcentaje_del_activo) VALUES ($inversion, 'BONOS', 'BAJO', 100.01)")
        }
        // No se puede cambiar el tipo de un activo que ya tiene inversiones.
        assertFailsWith<SQLException> { ejecutar("UPDATE activo SET tipo = 'OTRO' WHERE id = $inversion") }
    }

    // --- V6: fotografía del análisis y recomendaciones

    private val huellaValida = "a".repeat(64)

    /** Fila válida de `analisis_financiero` (octubre 2026); `cambios` reemplaza el valor SQL de columnas concretas. */
    private fun analisisSql(usuarioId: Long, cambios: Map<String, String> = emptyMap(), periodo: String = "2026-10-01"): String {
        val columnas = linkedMapOf(
            "usuario_id" to "$usuarioId", "periodo" to "'$periodo'",
            "ingresos_netos" to "3000", "gastos_consumo" to "1500", "pagos_deuda_reales" to "900",
            "egresos_totales" to "2400", "excedente" to "600",
            "activos_totales" to "12200", "activos_liquidos" to "7200", "inversiones" to "5000", "reserva_emergencia" to "7200",
            "saldo_deudas" to "20000", "pasivos_registrados" to "0", "pasivos_totales" to "20000", "patrimonio" to "-7800",
            "cuotas_previstas" to "900", "gasto_esencial_mensual" to "1100", "gasto_referencia_mensual" to "2000",
            "metodo_gasto_referencia" to "'PROMEDIO_TRES_MESES_CERRADOS'", "meses_historial" to "'2026-07,2026-08,2026-09'",
            "tasa_excedente" to "20", "carga_deuda" to "30", "cobertura_emergencia" to "3.6", "deuda_activos" to "163.93",
            "deuda_activos_motivo" to "NULL",
            "tasa_excedente_evaluada" to "20", "carga_deuda_evaluada" to "30", "cobertura_emergencia_evaluada" to "3.6",
            "salud_puntaje" to "50", "salud_puntaje_original" to "50.000000", "salud_nivel" to "'MEDIA'",
            "riesgo_puntaje" to "40", "riesgo_puntaje_original" to "40.000000", "riesgo_nivel" to "'MEDIO'",
            "version_modelo" to "'formulas=1'", "huella_modelo" to "'$huellaValida'",
            "periodo_cerrado_en" to "now()", "fecha_saldo" to "'2026-10-31'", "saldo_capturado_en" to "now()",
            "saldo_procedencia" to "'CONFIRMADO_USUARIO'",
        )
        columnas.putAll(cambios)
        return "INSERT INTO analisis_financiero (${columnas.keys.joinToString()}) VALUES (${columnas.values.joinToString()})"
    }

    private fun recomendacionSql(analisisId: Long, codigo: String = "EXCEDENTE_NEGATIVO", prioridad: Int = 1, categoria: String = "FLUJO_DE_CAJA") =
        "INSERT INTO recomendacion (analisis_id, codigo, tipo, categoria, prioridad, titulo, explicacion, evidencia) " +
            "VALUES ($analisisId, '$codigo', 'ALERTA', '$categoria', $prioridad, 't', 'e', '{\"excedente\":\"-1.00\"}'::jsonb)"

    @Test
    fun `V6 renombra las columnas por su significado`() {
        fun columnas(tabla: String) = conexion().use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT column_name FROM information_schema.columns WHERE table_name = '$tabla'").use { rs ->
                    generateSequence { if (rs.next()) rs.getString(1) else null }.toSet()
                }
            }
        }
        val analisis = columnas("analisis_financiero")

        assertTrue(
            analisis.containsAll(
                listOf(
                    "ingresos_netos", "gastos_consumo", "pagos_deuda_reales", "egresos_totales", "excedente", "cuotas_previstas",
                    "activos_liquidos", "reserva_emergencia", "patrimonio", "tasa_excedente", "carga_deuda", "cobertura_emergencia",
                    "tasa_excedente_evaluada", "carga_deuda_evaluada", "cobertura_emergencia_evaluada", "huella_modelo", "traza_inferencia",
                ),
            ),
        )
        listOf("ingreso_neto", "gastos", "pago_mensual_deudas", "ahorro_liquido", "tasa_ahorro", "deuda_ingreso", "meses_emergencia")
            .forEach { assertTrue(it !in analisis, "la columna antigua $it no debería existir") }
        assertTrue("explicacion" in columnas("recomendacion") && "descripcion" !in columnas("recomendacion"))
    }

    @Test
    fun `un analisis valido se guarda con su traza y sus recomendaciones`() {
        val u = crearUsuario("analisis-ok@finsana.test")

        val id = insertarYObtenerId(analisisSql(u, mapOf("traza_inferencia" to """'[{"bloque":"salud","numero":14,"grado":0.667}]'::jsonb""")))
        ejecutar(recomendacionSql(id, "EXCEDENTE_NEGATIVO", 1))
        ejecutar(recomendacionSql(id, "CARGA_DEUDA_ELEVADA", 2, "REDUCIR_DEUDA"))

        assertEquals(2, consultarEntero("SELECT count(*) FROM recomendacion WHERE analisis_id = $id"))
        // Varios análisis del mismo periodo son válidos: cada cálculo es una evaluación nueva.
        ejecutar(analisisSql(u))
        assertEquals(2, consultarEntero("SELECT count(*) FROM analisis_financiero WHERE usuario_id = $u AND periodo = '2026-10-01'"))
    }

    @Test
    fun `un analisis incoherente aritmeticamente se rechaza`() {
        val u = crearUsuario("analisis-aritmetica@finsana.test")

        listOf(
            mapOf("egresos_totales" to "2300"), // egresos != consumo + pagos
            mapOf("excedente" to "700"), // excedente != ingresos - egresos
            mapOf("pasivos_totales" to "19999"), // pasivos != deudas + registrados
            mapOf("patrimonio" to "-7000"), // patrimonio != activos - pasivos
            mapOf("reserva_emergencia" to "7300"), // reserva > líquidos
            mapOf("activos_liquidos" to "8000"), // líquidos + inversiones > total
            mapOf("gasto_referencia_mensual" to "2100"), // referencia != esencial + cuotas
            mapOf("pagos_deuda_reales" to "-1", "egresos_totales" to "1499", "excedente" to "1501"), // negativos
        ).forEach { cambios ->
            assertFailsWith<SQLException>("debía rechazar $cambios") { ejecutar(analisisSql(u, cambios)) }
        }
    }

    @Test
    fun `lo evaluado es exactamente el original recortado al universo del FCL`() {
        val u = crearUsuario("analisis-recorte@finsana.test")

        // Original fuera del universo: la fila válida guarda el original Y el recortado.
        ejecutar(analisisSql(u, mapOf("tasa_excedente" to "-400", "tasa_excedente_evaluada" to "0")))
        ejecutar(analisisSql(u, mapOf("tasa_excedente" to "80", "tasa_excedente_evaluada" to "50")))
        ejecutar(analisisSql(u, mapOf("carga_deuda" to "150", "carga_deuda_evaluada" to "100")))
        ejecutar(analisisSql(u, mapOf("cobertura_emergencia" to "0", "cobertura_emergencia_evaluada" to "0"))) // cero válido
        ejecutar(analisisSql(u, mapOf("cobertura_emergencia" to "20", "cobertura_emergencia_evaluada" to "12")))
        // Sin el recorte correcto, se rechaza.
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("tasa_excedente" to "80", "tasa_excedente_evaluada" to "80"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("tasa_excedente" to "-5", "tasa_excedente_evaluada" to "-5"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("carga_deuda" to "150", "carga_deuda_evaluada" to "150"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("cobertura_emergencia" to "20", "cobertura_emergencia_evaluada" to "20"))) }
    }

    @Test
    fun `los resultados y las tres entradas son obligatorios, el indicador complementario no`() {
        val u = crearUsuario("analisis-obligatorios@finsana.test")

        listOf("salud_nivel", "riesgo_nivel", "salud_puntaje", "riesgo_puntaje", "tasa_excedente", "carga_deuda", "cobertura_emergencia", "huella_modelo")
            .forEach { assertFailsWith<SQLException>("$it es obligatorio") { ejecutar(analisisSql(u, mapOf(it to "NULL"))) } }
        // deuda_activos puede ser nulo, pero solo junto con su motivo.
        ejecutar(analisisSql(u, mapOf("deuda_activos" to "NULL", "deuda_activos_motivo" to "'ACTIVOS_TOTALES_CERO'")))
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("deuda_activos" to "NULL"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("deuda_activos_motivo" to "'ACTIVOS_TOTALES_CERO'"))) }
    }

    @Test
    fun `la fecha de los saldos, el metodo de referencia y la huella se validan`() {
        val u = crearUsuario("analisis-origen@finsana.test")

        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("fecha_saldo" to "'2026-11-02'"))) } // no es el último día del mes
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("fecha_saldo" to "'2026-10-30'"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("saldo_procedencia" to "'AUTOMATICO'"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("metodo_gasto_referencia" to "'OTRO'"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("meses_historial" to "NULL"))) } // el promedio exige sus meses
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("huella_modelo" to "'xyz'"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("huella_modelo" to "'${"A".repeat(64)}'"))) } // solo minúsculas
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("salud_puntaje_original" to "100.5"))) }
        assertFailsWith<SQLException> { ejecutar(analisisSql(u, mapOf("salud_puntaje" to "150"))) }
        // El estimado del usuario no tiene meses históricos.
        ejecutar(analisisSql(u, mapOf("metodo_gasto_referencia" to "'ESTIMADO_USUARIO'", "meses_historial" to "NULL")))
        assertFailsWith<SQLException> {
            ejecutar(analisisSql(u, mapOf("metodo_gasto_referencia" to "'ESTIMADO_USUARIO'", "meses_historial" to "'2026-07,2026-08,2026-09'")))
        }
    }

    @Test
    fun `las recomendaciones tienen codigo y prioridad unicos por analisis y se eliminan con su analisis`() {
        val u = crearUsuario("recomendacion-v6@finsana.test")
        val id = insertarYObtenerId(analisisSql(u))

        ejecutar(recomendacionSql(id, "EXCEDENTE_NEGATIVO", 1))
        assertFailsWith<SQLException> { ejecutar(recomendacionSql(id, "EXCEDENTE_NEGATIVO", 2)) } // código repetido
        assertFailsWith<SQLException> { ejecutar(recomendacionSql(id, "CARGA_DEUDA_ELEVADA", 1, "REDUCIR_DEUDA")) } // prioridad repetida
        assertFailsWith<SQLException> { ejecutar(recomendacionSql(id, "DIVERSIFICACION_GENERAL", 3)) } // código fuera del catálogo
        assertFailsWith<SQLException> { ejecutar(recomendacionSql(id, "CARGA_DEUDA_ELEVADA", 3, "AUMENTAR_AHORRO")) } // categoría antigua
        assertFailsWith<SQLException> {
            ejecutar("INSERT INTO recomendacion (analisis_id, codigo, tipo, categoria, prioridad, titulo, explicacion, evidencia) " +
                "VALUES ($id, 'MANTENER_PLAN', 'ALERTA2', 'MANTENER_PLAN', 3, 't', 'e', '{}'::jsonb)")
        }
        ejecutar(recomendacionSql(id, "MANTENER_PLAN", 3, "MANTENER_PLAN"))

        ejecutar("DELETE FROM analisis_financiero WHERE id = $id")
        assertEquals(0, consultarEntero("SELECT count(*) FROM recomendacion WHERE analisis_id = $id"))
    }

    // --- V5: registro_mensual como cabecera del periodo

    @Test
    fun `registro mensual ya no tiene totales manuales`() {
        val columnas = conexion().use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT column_name FROM information_schema.columns WHERE table_name = 'registro_mensual'").use { rs ->
                    generateSequence { if (rs.next()) rs.getString(1) else null }.toList()
                }
            }
        }

        assertEquals(
            setOf("id", "usuario_id", "periodo", "estado", "cerrado_en", "creado_en", "actualizado_en"),
            columnas.toSet(),
        )
    }

    @Test
    fun `la cabecera del periodo valida primer dia, unicidad y coherencia entre estado y cierre`() {
        val u = crearUsuario("cabecera@finsana.test")
        insertarRegistro(u, "2026-01-01") // nace ABIERTO
        assertEquals(1, consultarEntero("SELECT count(*) FROM registro_mensual WHERE usuario_id = $u AND estado = 'ABIERTO' AND cerrado_en IS NULL"))

        assertFailsWith<SQLException> { insertarRegistro(u, "2026-01-01") } // un registro por mes
        assertFailsWith<SQLException> { insertarRegistro(u, "2026-02-15") } // debe ser día 1
        assertFailsWith<SQLException> { ejecutar("INSERT INTO registro_mensual (usuario_id, periodo, estado) VALUES ($u, '2026-03-01', 'CERRADO')") } // cerrado sin cerrado_en
        assertFailsWith<SQLException> { ejecutar("INSERT INTO registro_mensual (usuario_id, periodo, cerrado_en) VALUES ($u, '2026-03-01', now())") } // abierto con cerrado_en
        assertFailsWith<SQLException> { ejecutar("INSERT INTO registro_mensual (usuario_id, periodo, estado) VALUES ($u, '2026-03-01', 'PENDIENTE')") }
        ejecutar("INSERT INTO registro_mensual (usuario_id, periodo, estado, cerrado_en) VALUES ($u, '2026-04-01', 'CERRADO', now())")
    }

    // --- V4: movimiento

    @Test
    fun `movimiento acepta las tres combinaciones validas de tipo, categoria y deuda`() {
        val u = crearUsuario("mov-ok@finsana.test")
        val deuda = insertarDeuda(u)

        ejecutar(movimiento(u, "INGRESO", categoria = "SALARIO", concepto = "Quincena"))
        ejecutar(movimiento(u, "GASTO", "120.50", categoria = "ALIMENTACION"))
        ejecutar(movimiento(u, "PAGO_DEUDA", deudaId = deuda))
    }

    @Test
    fun `movimiento rechaza combinaciones invalidas de tipo, categoria y deuda`() {
        val u = crearUsuario("mov-mal@finsana.test")
        val deuda = insertarDeuda(u)

        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO")) } // sin categoría
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", categoria = "SALARIO")) } // categoría de ingreso
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "INGRESO", categoria = "VIVIENDA")) } // categoría de gasto
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "PAGO_DEUDA")) } // sin deuda
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "PAGO_DEUDA", categoria = "VIVIENDA", deudaId = deuda)) } // con categoría
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", categoria = "VIVIENDA", deudaId = deuda)) } // gasto con deuda
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "TRANSFERENCIA", categoria = "VIVIENDA")) } // tipo inexistente
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", categoria = "COMPRAS")) } // categoría inexistente
    }

    @Test
    fun `movimiento exige monto positivo y concepto no vacio`() {
        val u = crearUsuario("mov-monto@finsana.test")

        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", "0", categoria = "VIVIENDA")) }
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", "-1", categoria = "VIVIENDA")) }
        assertFailsWith<SQLException> { ejecutar(movimiento(u, "GASTO", categoria = "VIVIENDA", concepto = "  ")) }
    }

    @Test
    fun `un pago no puede asociarse a la deuda de otro usuario`() {
        val a = crearUsuario("fk-a@finsana.test")
        val b = crearUsuario("fk-b@finsana.test")
        val deudaDeA = insertarDeuda(a)

        ejecutar(movimiento(a, "PAGO_DEUDA", deudaId = deudaDeA))
        assertFailsWith<SQLException> { ejecutar(movimiento(b, "PAGO_DEUDA", deudaId = deudaDeA)) }
    }

    @Test
    fun `no se puede borrar una deuda con pagos pero si borrar al usuario con todo su historial`() {
        val u = crearUsuario("borrado@finsana.test")
        val deuda = insertarDeuda(u)
        ejecutar(movimiento(u, "PAGO_DEUDA", deudaId = deuda))

        assertFailsWith<SQLException> { ejecutar("DELETE FROM deuda WHERE id = $deuda") }

        ejecutar("DELETE FROM usuario WHERE id = $u")
        assertEquals(0, consultarEntero("SELECT count(*) FROM movimiento WHERE usuario_id = $u"))
        assertEquals(0, consultarEntero("SELECT count(*) FROM deuda WHERE usuario_id = $u"))
    }

    // --- V5: saldo_periodo y reserva de emergencia

    private fun saldo(
        registroId: Long, totales: String = "10000", liquidos: String = "4000", inversiones: String = "2000",
        reserva: String = "3000", procedencia: String = "DECLARADO_USUARIO",
    ) = "INSERT INTO saldo_periodo (registro_id, fecha_saldo, procedencia, activos_totales, activos_liquidos, inversiones, " +
        "reserva_emergencia, saldo_deudas, pasivos_registrados, cuotas_previstas) " +
        "VALUES ($registroId, '2026-10-31', '$procedencia', $totales, $liquidos, $inversiones, $reserva, 0, 0, 0)"

    @Test
    fun `saldo_periodo no cuenta dos veces el mismo dinero`() {
        val u = crearUsuario("saldo@finsana.test")
        val registro = insertarRegistro(u, "2026-10-01")

        ejecutar(saldo(registro)) // reserva dentro de líquidos; líquidos + inversiones dentro del total
        assertFailsWith<SQLException> { ejecutar(saldo(insertarRegistro(u, "2026-09-01"), reserva = "4001")) } // reserva > líquidos
        assertFailsWith<SQLException> { ejecutar(saldo(insertarRegistro(u, "2026-08-01"), liquidos = "8001")) } // líquidos + inversiones > total
        assertFailsWith<SQLException> { ejecutar(saldo(insertarRegistro(u, "2026-07-01"), totales = "-1")) }
        assertFailsWith<SQLException> { ejecutar(saldo(insertarRegistro(u, "2026-06-01"), procedencia = "AUTOMATICO")) } // solo declarado/confirmado
        assertFailsWith<SQLException> { ejecutar(saldo(registro)) } // un saldo por periodo
    }

    @Test
    fun `los saldos desaparecen solo si desaparece su cabecera`() {
        val u = crearUsuario("saldo-cascada@finsana.test")
        val registro = insertarRegistro(u, "2026-10-01")
        ejecutar(saldo(registro))

        ejecutar("UPDATE registro_mensual SET estado = 'CERRADO', cerrado_en = now() WHERE id = $registro")
        ejecutar("UPDATE registro_mensual SET estado = 'ABIERTO', cerrado_en = NULL WHERE id = $registro")
        assertEquals(1, consultarEntero("SELECT count(*) FROM saldo_periodo WHERE registro_id = $registro"))

        ejecutar("DELETE FROM registro_mensual WHERE id = $registro")
        assertEquals(0, consultarEntero("SELECT count(*) FROM saldo_periodo WHERE registro_id = $registro"))
    }

    @Test
    fun `solo un activo liquido puede ser reserva de emergencia`() {
        val u = crearUsuario("reserva@finsana.test")

        ejecutar("INSERT INTO activo (usuario_id, nombre, tipo, valor, es_reserva_emergencia) VALUES ($u, 'Cuenta', 'LIQUIDO', 1000, TRUE)")
        assertFailsWith<SQLException> {
            ejecutar("INSERT INTO activo (usuario_id, nombre, tipo, valor, es_reserva_emergencia) VALUES ($u, 'Fondo', 'INVERSION', 1000, TRUE)")
        }
        val inversion = insertarActivo(u, "INVERSION")
        assertFailsWith<SQLException> { ejecutar("UPDATE activo SET es_reserva_emergencia = TRUE WHERE id = $inversion") }
        assertEquals(0, consultarEntero("SELECT count(*) FROM activo WHERE id = $inversion AND es_reserva_emergencia"))
    }

    // --- Guarda de V5

    @Test
    fun `V5 aborta sin borrar nada si registro_mensual contiene filas`() {
        ejecutar("CREATE DATABASE guarda_v5")
        val url = postgres.jdbcUrl.replace("/${postgres.databaseName}", "/guarda_v5")

        fun flyway(destino: String? = null) = Flyway.configure()
            .dataSource(url, postgres.username, postgres.password)
            .locations("classpath:db/migration")
            .apply { destino?.let { target(it) } }
            .load()

        // 1) Esquema en V4: aún existen los totales manuales.
        assertEquals(4, flyway("4").migrate().migrationsExecuted)
        DriverManager.getConnection(url, postgres.username, postgres.password).use { c ->
            c.createStatement().use { s ->
                s.execute("INSERT INTO usuario (email, password_hash, nombre) VALUES ('g@finsana.test', 'h', 'G')")
                s.execute(
                    "INSERT INTO registro_mensual (usuario_id, periodo, ingreso_neto, gastos) " +
                        "VALUES ((SELECT id FROM usuario LIMIT 1), '2026-01-01', 3000, 2000)",
                )
            }
        }

        // 2) V5 debe abortar.
        val error = assertFailsWith<FlywayException> { flyway().migrate() }
        val causas = generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue(causas.any { "V5 abortada" in it }, "Se esperaba el mensaje de la guarda, pero fue: $causas")

        // 3) No se perdió nada: la fila y las columnas siguen ahí y el esquema sigue en V4.
        DriverManager.getConnection(url, postgres.username, postgres.password).use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT count(*), max(ingreso_neto), max(gastos) FROM registro_mensual").use { rs ->
                    rs.next()
                    assertEquals(1, rs.getInt(1))
                    assertEquals(3000, rs.getInt(2))
                    assertEquals(2000, rs.getInt(3))
                }
                s.executeQuery("SELECT max(version::int) FROM flyway_schema_history WHERE success").use { rs ->
                    rs.next()
                    assertEquals(4, rs.getInt(1))
                }
            }
        }
    }

    // --- Guarda de V6

    @Test
    fun `V6 aborta sin convertir ni borrar nada si existen analisis anteriores`() {
        ejecutar("CREATE DATABASE guarda_v6")
        val url = postgres.jdbcUrl.replace("/${postgres.databaseName}", "/guarda_v6")

        fun flyway(destino: String? = null) = Flyway.configure()
            .dataSource(url, postgres.username, postgres.password)
            .locations("classpath:db/migration")
            .apply { destino?.let { target(it) } }
            .load()

        // 1) Esquema en V5: el análisis todavía tiene las columnas de V3.
        assertEquals(5, flyway("5").migrate().migrationsExecuted)
        DriverManager.getConnection(url, postgres.username, postgres.password).use { c ->
            c.createStatement().use { s ->
                s.execute("INSERT INTO usuario (email, password_hash, nombre) VALUES ('g6@finsana.test', 'h', 'G')")
                s.execute(
                    "INSERT INTO analisis_financiero (usuario_id, periodo, ingreso_neto, gastos, pago_mensual_deudas, saldo_deudas, " +
                        "pasivos_registrados, pasivos_totales, ahorro_liquido, inversiones, activos_totales, version_modelo) " +
                        "VALUES ((SELECT id FROM usuario LIMIT 1), '2026-01-01', 3000, 2000, 500, 10000, 0, 10000, 6000, 0, 20000, 'v1')",
                )
            }
        }

        // 2) V6 debe abortar y avisar.
        val error = assertFailsWith<FlywayException> { flyway().migrate() }
        val causas = generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue(causas.any { "V6 abortada" in it }, "Se esperaba el mensaje de la guarda, pero fue: $causas")

        // 3) Nada cambió: la fila y las columnas antiguas siguen ahí y el esquema sigue en V5.
        DriverManager.getConnection(url, postgres.username, postgres.password).use { c ->
            c.createStatement().use { s ->
                s.executeQuery("SELECT count(*), max(ingreso_neto), max(gastos), max(version_modelo) FROM analisis_financiero").use { rs ->
                    rs.next()
                    assertEquals(1, rs.getInt(1))
                    assertEquals(3000, rs.getInt(2))
                    assertEquals(2000, rs.getInt(3))
                    assertEquals("v1", rs.getString(4))
                }
                s.executeQuery("SELECT max(version::int) FROM flyway_schema_history WHERE success").use { rs ->
                    rs.next()
                    assertEquals(5, rs.getInt(1))
                }
            }
        }
    }

    // --- V7: perfil financiero

    private fun perfilSql(usuarioId: Long, gastos: Boolean = true, deudas: Boolean = true, reserva: Boolean = true, analisis: Boolean = true) =
        "INSERT INTO perfil_financiero (usuario_id, enfoque, vista, explicacion, mod_gastos, mod_deudas, mod_reserva, mod_inversiones, " +
            "mod_analisis, creado_en, actualizado_en) VALUES ($usuarioId, 'COMPLETO', 'DETALLADA', 'UNA_ACCION', $gastos, $deudas, $reserva, false, " +
            "$analisis, now(), now())"

    @Test
    fun `V7 el perfil es uno por usuario, defiende sus reglas y se borra con el usuario`() {
        val u = crearUsuario("perfil-v7@finsana.test")
        ejecutar(perfilSql(u))
        assertFailsWith<SQLException> { ejecutar(perfilSql(u)) } // una fila por usuario
        val sinReglas = crearUsuario("perfil-v7-reglas@finsana.test")
        assertFailsWith<SQLException> { ejecutar(perfilSql(sinReglas, gastos = false, analisis = false)) } // gastos siempre activo
        assertFailsWith<SQLException> { ejecutar(perfilSql(sinReglas, deudas = false)) } // análisis requiere deudas
        assertFailsWith<SQLException> { ejecutar(perfilSql(sinReglas, reserva = false)) } // y reserva
        ejecutar(perfilSql(sinReglas, deudas = false, reserva = false, analisis = false))
        assertFailsWith<SQLException> { ejecutar(perfilSql(999_999)) } // usuario inexistente
        ejecutar("DELETE FROM usuario WHERE id = $u")
        assertEquals(0, consultarEntero("SELECT count(*) FROM perfil_financiero WHERE usuario_id = $u"))
    }
}
