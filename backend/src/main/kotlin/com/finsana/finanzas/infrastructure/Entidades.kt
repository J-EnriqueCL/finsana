package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoMovimiento
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/*
 * Entidades JPA. Solo existen en infraestructura; el dominio no depende de ellas. Los valores por defecto
 * son requisito del constructor sin argumentos que JPA necesita.
 */

@Entity
@Table(name = "movimiento")
class MovimientoEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "usuario_id", nullable = false)
    var usuarioId: Long = 0,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12)
    var tipo: TipoMovimiento = TipoMovimiento.GASTO,
    @Enumerated(EnumType.STRING) @Column(length = 30)
    var categoria: CategoriaMovimiento? = null,
    @Column(name = "deuda_id")
    var deudaId: Long? = null,
    @Column(nullable = false, precision = 14, scale = 2)
    var monto: BigDecimal = BigDecimal.ZERO,
    @Column(nullable = false)
    var fecha: LocalDate = LocalDate.EPOCH,
    @Column(length = 200)
    var concepto: String? = null,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)

/** Cabecera del periodo. La columna `periodo` es el primer día del mes. */
@Entity
@Table(name = "registro_mensual")
class RegistroMensualEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "usuario_id", nullable = false)
    var usuarioId: Long = 0,
    @Column(nullable = false)
    var periodo: LocalDate = LocalDate.EPOCH,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10)
    var estado: EstadoPeriodo = EstadoPeriodo.ABIERTO,
    @Column(name = "cerrado_en")
    var cerradoEn: Instant? = null,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)

/** Propiedad indirecta: `registro_id` → `registro_mensual.usuario_id`. */
@Entity
@Table(name = "saldo_periodo")
class SaldoPeriodoEntity(
    @Id @Column(name = "registro_id")
    var registroId: Long = 0,
    @Column(name = "fecha_saldo", nullable = false)
    var fechaSaldo: LocalDate = LocalDate.EPOCH,
    @Column(name = "capturado_en", nullable = false)
    var capturadoEn: Instant = Instant.EPOCH,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 25)
    var procedencia: ProcedenciaSaldos = ProcedenciaSaldos.DECLARADO_USUARIO,
    @Column(name = "requiere_reconfirmacion", nullable = false)
    var requiereReconfirmacion: Boolean = false,
    @Column(name = "activos_totales", nullable = false, precision = 14, scale = 2)
    var activosTotales: BigDecimal = BigDecimal.ZERO,
    @Column(name = "activos_liquidos", nullable = false, precision = 14, scale = 2)
    var activosLiquidos: BigDecimal = BigDecimal.ZERO,
    @Column(nullable = false, precision = 14, scale = 2)
    var inversiones: BigDecimal = BigDecimal.ZERO,
    @Column(name = "reserva_emergencia", nullable = false, precision = 14, scale = 2)
    var reservaEmergencia: BigDecimal = BigDecimal.ZERO,
    @Column(name = "saldo_deudas", nullable = false, precision = 14, scale = 2)
    var saldoDeudas: BigDecimal = BigDecimal.ZERO,
    @Column(name = "pasivos_registrados", nullable = false, precision = 14, scale = 2)
    var pasivosRegistrados: BigDecimal = BigDecimal.ZERO,
    @Column(name = "cuotas_previstas", nullable = false, precision = 14, scale = 2)
    var cuotasPrevistas: BigDecimal = BigDecimal.ZERO,
    @Column(name = "gasto_esencial_estimado", precision = 14, scale = 2)
    var gastoEsencialEstimado: BigDecimal? = null,
)

@Entity
@Table(name = "activo")
class ActivoEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "usuario_id", nullable = false)
    var usuarioId: Long = 0,
    @Column(nullable = false, length = 120)
    var nombre: String = "",
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20)
    var tipo: TipoActivo = TipoActivo.OTRO,
    @Column(nullable = false, precision = 14, scale = 2)
    var valor: BigDecimal = BigDecimal.ZERO,
    @Column(name = "es_reserva_emergencia", nullable = false)
    var esReservaEmergencia: Boolean = false,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)

@Entity
@Table(name = "deuda")
class DeudaEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "usuario_id", nullable = false)
    var usuarioId: Long = 0,
    @Column(nullable = false, length = 120)
    var nombre: String = "",
    @Column(nullable = false, length = 30)
    var tipo: String = "OTRA",
    @Column(name = "saldo_actual", nullable = false, precision = 14, scale = 2)
    var saldoActual: BigDecimal = BigDecimal.ZERO,
    @Column(name = "pago_mensual", nullable = false, precision = 14, scale = 2)
    var pagoMensual: BigDecimal = BigDecimal.ZERO,
    @Column(name = "tasa_interes_anual", precision = 6, scale = 2)
    var tasaInteresAnual: BigDecimal? = null,
    @Column(nullable = false)
    var activa: Boolean = true,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)

@Entity
@Table(name = "pasivo")
class PasivoEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(name = "usuario_id", nullable = false)
    var usuarioId: Long = 0,
    @Column(nullable = false, length = 120)
    var nombre: String = "",
    @Column(nullable = false, precision = 14, scale = 2)
    var monto: BigDecimal = BigDecimal.ZERO,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)
