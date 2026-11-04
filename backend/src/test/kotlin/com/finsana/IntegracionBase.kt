package com.finsana

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.MovimientoService
import com.finsana.finanzas.domain.PeriodoService
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.shared.infrastructure.PostgresContainer
import java.time.LocalDate
import java.time.YearMonth
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Reloj de pruebas con instante modificable, en la zona de negocio. */
class RelojPrueba(var instante: Instant, private val zona: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zona
    override fun withZone(zone: ZoneId): Clock = RelojPrueba(instante, zone)
    override fun instant(): Instant = instante
}

@TestConfiguration
class RelojPruebaConfig {
    /** 2026-11-03 12:00 en Mazatlán. */
    @Bean
    @Primary
    fun relojPrueba(): RelojPrueba = RelojPrueba(Instant.parse(MEDIODIA_3_NOV_2026), ZoneId.of("America/Mazatlan"))

    companion object {
        const val MEDIODIA_3_NOV_2026 = "2026-11-03T19:00:00Z"
    }
}

/**
 * Base de las pruebas de integración: contexto Spring completo contra un PostgreSQL 16 real y único para
 * toda la suite (Testcontainers). Sin Docker, las clases se OMITEN con mensaje, no fallan.
 *
 * Cada prueba crea sus propios usuarios (correos únicos), así que no hay que limpiar tablas ni hay
 * dependencia entre pruebas.
 */
@SpringBootTest(properties = ["finsana.seguridad.registro-habilitado=true"])
@Import(RelojPruebaConfig::class, GanchosPruebasConfig::class)
@Testcontainers(disabledWithoutDocker = true)
abstract class IntegracionBase {

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    @Autowired
    protected lateinit var reloj: RelojPrueba

    @Autowired
    protected lateinit var movimientoServiceBase: MovimientoService

    @Autowired
    protected lateinit var periodoServiceBase: PeriodoService

    /**
     * Prepara por los servicios reales un periodo listo para analizar (por defecto octubre de 2026):
     * - historial de los 3 meses anteriores (julio a septiembre), cerrados, con gasto esencial `esencialesHistorial`;
     * - el mes con sus ingresos, consumo (esencial y otro) y pago real de deuda;
     * - cierre del mes y saldos declarados al último día del mes (o en `fechaSaldo`).
     * Con los valores por defecto: gasto esencial promedio 1100.00, referencia 2000.00, tasa de excedente 20.00,
     * carga 30.00 y cobertura 3.60. Devuelve el id de la deuda creada.
     */
    protected fun prepararPeriodoValido(
        usuario: Long,
        mes: YearMonth = YearMonth.of(2026, 10),
        ingresos: String = "3000.00",
        consumoEsencial: String = "1200.00",
        consumoOtro: String = "300.00",
        pagos: String = "900.00",
        cuotas: String = "900.00",
        reserva: String = "7200.00",
        saldoDeudas: String = "5000.00",
        estimado: String? = null,
        historial: Boolean = true,
        esencialesHistorial: List<String> = listOf("1000.00", "1100.00", "1200.00"),
        cerrar: Boolean = true,
        declararSaldos: Boolean = true,
        fechaSaldo: LocalDate? = null,
    ): Long {
        val deuda = crearDeuda(usuario, saldoDeudas, cuotas)
        if (historial) {
            (3 downTo 1).forEachIndexed { i, atras ->
                val m = mes.minusMonths(atras.toLong())
                movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.INGRESO, BigDecimal("3000.00"), m.atDay(5), CategoriaMovimiento.SALARIO))
                movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal(esencialesHistorial[i]), m.atDay(6), CategoriaMovimiento.VIVIENDA))
                movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal("300.00"), m.atDay(7), CategoriaMovimiento.ENTRETENIMIENTO))
                periodoServiceBase.cerrar(usuario, m)
            }
        }
        if (BigDecimal(ingresos).signum() > 0) {
            movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.INGRESO, BigDecimal(ingresos), mes.atDay(5), CategoriaMovimiento.SALARIO))
        }
        movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal(consumoEsencial), mes.atDay(6), CategoriaMovimiento.VIVIENDA))
        movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.GASTO, BigDecimal(consumoOtro), mes.atDay(7), CategoriaMovimiento.ENTRETENIMIENTO))
        if (BigDecimal(pagos).signum() > 0) {
            movimientoServiceBase.crear(usuario, DatosMovimiento(TipoMovimiento.PAGO_DEUDA, BigDecimal(pagos), mes.atDay(15), deudaId = deuda))
        }
        if (cerrar) periodoServiceBase.cerrar(usuario, mes)
        if (declararSaldos) declararSaldosDe(usuario, mes, reserva, cuotas, saldoDeudas, estimado, fechaSaldo ?: mes.atEndOfMonth())
        return deuda
    }

    protected fun declararSaldosDe(
        usuario: Long, mes: YearMonth, reserva: String, cuotas: String, saldoDeudas: String, estimado: String?, fecha: LocalDate,
        procedencia: ProcedenciaSaldos = ProcedenciaSaldos.CONFIRMADO_USUARIO,
    ) = periodoServiceBase.declararSaldos(
        usuario, mes,
        DeclaracionSaldos(
            fecha, procedencia,
            PosicionPatrimonial(
                BigDecimal("12200.00"), BigDecimal("7200.00"), BigDecimal("5000.00"), BigDecimal(reserva),
                BigDecimal(saldoDeudas), BigDecimal("0.00"), BigDecimal(cuotas),
            ),
            estimado?.let { BigDecimal(it) },
        ),
    )

    protected fun fijarReloj(instanteUtc: String = RelojPruebaConfig.MEDIODIA_3_NOV_2026) {
        reloj.instante = Instant.parse(instanteUtc)
    }

    protected fun crearUsuario(): Long = jdbc.queryForObject(
        "INSERT INTO usuario (email, password_hash, nombre) VALUES (?, 'h', 'Test') RETURNING id",
        Long::class.javaObjectType,
        "u-${UUID.randomUUID()}@finsana.test",
    )!!

    protected fun crearActivo(usuarioId: Long, tipo: String, valor: String, reserva: Boolean = false): Long =
        jdbc.queryForObject(
            "INSERT INTO activo (usuario_id, nombre, tipo, valor, es_reserva_emergencia) VALUES (?, 'a', ?, ?, ?) RETURNING id",
            Long::class.javaObjectType, usuarioId, tipo, BigDecimal(valor), reserva,
        )!!

    protected fun crearDeuda(usuarioId: Long, saldo: String, cuota: String, activa: Boolean = true): Long =
        jdbc.queryForObject(
            "INSERT INTO deuda (usuario_id, nombre, tipo, saldo_actual, pago_mensual, activa) " +
                "VALUES (?, 'd', 'OTRA', ?, ?, ?) RETURNING id",
            Long::class.javaObjectType, usuarioId, BigDecimal(saldo), BigDecimal(cuota), activa,
        )!!

    protected fun crearPasivo(usuarioId: Long, monto: String): Long = jdbc.queryForObject(
        "INSERT INTO pasivo (usuario_id, nombre, monto) VALUES (?, 'p', ?) RETURNING id",
        Long::class.javaObjectType, usuarioId, BigDecimal(monto),
    )!!

    protected fun saldoDeuda(deudaId: Long): BigDecimal =
        jdbc.queryForObject("SELECT saldo_actual FROM deuda WHERE id = ?", BigDecimal::class.java, deudaId)!!

    companion object {
        // Un único contenedor, arrancado la primera vez que se construye el contexto de Spring.
        private val postgres: PostgresContainer by lazy { PostgresContainer("postgres:16").also { it.start() } }

        @JvmStatic
        @DynamicPropertySource
        fun propiedades(registro: DynamicPropertyRegistry) {
            registro.add("spring.datasource.url") { postgres.jdbcUrl }
            registro.add("spring.datasource.username") { postgres.username }
            registro.add("spring.datasource.password") { postgres.password }
        }
    }
}
