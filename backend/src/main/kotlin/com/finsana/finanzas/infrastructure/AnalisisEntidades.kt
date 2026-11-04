package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.CategoriaRecomendacion
import com.finsana.finanzas.domain.CodigoRecomendacion
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.MotivoNoCalculo
import com.finsana.finanzas.domain.NivelRiesgo
import com.finsana.finanzas.domain.NivelSalud
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.TipoRecomendacion
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/*
 * Fotografía de un análisis. Ambas entidades son @Immutable: Hibernate nunca emite un UPDATE sobre ellas, ni
 * siquiera si el código modificara una instancia cargada. Solo se insertan. Además no existe ningún endpoint de
 * modificación y el análisis y sus recomendaciones se escriben en una misma transacción.
 */

@Entity
@Table(name = "analisis_financiero")
@Immutable
class AnalisisEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "usuario_id", nullable = false) var usuarioId: Long = 0
    @Column(nullable = false) var periodo: LocalDate = LocalDate.EPOCH
    @Column(name = "creado_en", nullable = false) var creadoEn: Instant = Instant.EPOCH
    @Column(name = "version_modelo", nullable = false, length = 120) var versionModelo: String = ""
    @Column(name = "huella_modelo", nullable = false, length = 64) var huellaModelo: String = ""
    @Column(name = "periodo_cerrado_en", nullable = false) var periodoCerradoEn: Instant = Instant.EPOCH

    // saldos usados
    @Column(name = "fecha_saldo", nullable = false) var fechaSaldo: LocalDate = LocalDate.EPOCH
    @Column(name = "saldo_capturado_en", nullable = false) var saldoCapturadoEn: Instant = Instant.EPOCH
    @Enumerated(EnumType.STRING) @Column(name = "saldo_procedencia", nullable = false, length = 25)
    var saldoProcedencia: ProcedenciaSaldos = ProcedenciaSaldos.DECLARADO_USUARIO

    // flujo del periodo
    @Column(name = "ingresos_netos", nullable = false) var ingresosNetos: BigDecimal = BigDecimal.ZERO
    @Column(name = "gastos_consumo", nullable = false) var gastosConsumo: BigDecimal = BigDecimal.ZERO
    @Column(name = "pagos_deuda_reales", nullable = false) var pagosDeudaReales: BigDecimal = BigDecimal.ZERO
    @Column(name = "egresos_totales", nullable = false) var egresosTotales: BigDecimal = BigDecimal.ZERO
    @Column(nullable = false) var excedente: BigDecimal = BigDecimal.ZERO

    // patrimonio
    @Column(name = "activos_totales", nullable = false) var activosTotales: BigDecimal = BigDecimal.ZERO
    @Column(name = "activos_liquidos", nullable = false) var activosLiquidos: BigDecimal = BigDecimal.ZERO
    @Column(nullable = false) var inversiones: BigDecimal = BigDecimal.ZERO
    @Column(name = "reserva_emergencia", nullable = false) var reservaEmergencia: BigDecimal = BigDecimal.ZERO
    @Column(name = "saldo_deudas", nullable = false) var saldoDeudas: BigDecimal = BigDecimal.ZERO
    @Column(name = "pasivos_registrados", nullable = false) var pasivosRegistrados: BigDecimal = BigDecimal.ZERO
    @Column(name = "pasivos_totales", nullable = false) var pasivosTotales: BigDecimal = BigDecimal.ZERO
    @Column(nullable = false) var patrimonio: BigDecimal = BigDecimal.ZERO
    @Column(name = "cuotas_previstas", nullable = false) var cuotasPrevistas: BigDecimal = BigDecimal.ZERO

    // referencia de gasto
    @Column(name = "gasto_esencial_mensual", nullable = false) var gastoEsencialMensual: BigDecimal = BigDecimal.ZERO
    @Column(name = "gasto_referencia_mensual", nullable = false) var gastoReferenciaMensual: BigDecimal = BigDecimal.ZERO
    @Enumerated(EnumType.STRING) @Column(name = "metodo_gasto_referencia", nullable = false, length = 40)
    var metodoGastoReferencia: MetodoGastoReferencia = MetodoGastoReferencia.ESTIMADO_USUARIO
    @Column(name = "meses_historial", length = 30) var mesesHistorial: String? = null

    // indicadores originales
    @Column(name = "tasa_excedente", nullable = false) var tasaExcedente: BigDecimal = BigDecimal.ZERO
    @Column(name = "carga_deuda", nullable = false) var cargaDeuda: BigDecimal = BigDecimal.ZERO
    @Column(name = "cobertura_emergencia", nullable = false) var coberturaEmergencia: BigDecimal = BigDecimal.ZERO
    @Column(name = "deuda_activos") var deudaActivos: BigDecimal? = null
    @Enumerated(EnumType.STRING) @Column(name = "deuda_activos_motivo", length = 40)
    var deudaActivosMotivo: MotivoNoCalculo? = null

    // entradas recortadas (lo que recibió el FCL)
    @Column(name = "tasa_excedente_evaluada", nullable = false) var tasaExcedenteEvaluada: BigDecimal = BigDecimal.ZERO
    @Column(name = "carga_deuda_evaluada", nullable = false) var cargaDeudaEvaluada: BigDecimal = BigDecimal.ZERO
    @Column(name = "cobertura_emergencia_evaluada", nullable = false) var coberturaEmergenciaEvaluada: BigDecimal = BigDecimal.ZERO

    // resultados
    @Column(name = "salud_puntaje", nullable = false) var saludPuntaje: BigDecimal = BigDecimal.ZERO
    @Column(name = "salud_puntaje_original", nullable = false) var saludPuntajeOriginal: BigDecimal = BigDecimal.ZERO
    @Enumerated(EnumType.STRING) @Column(name = "salud_nivel", nullable = false, length = 10)
    var saludNivel: NivelSalud = NivelSalud.CRITICA
    @Column(name = "riesgo_puntaje", nullable = false) var riesgoPuntaje: BigDecimal = BigDecimal.ZERO
    @Column(name = "riesgo_puntaje_original", nullable = false) var riesgoPuntajeOriginal: BigDecimal = BigDecimal.ZERO
    @Enumerated(EnumType.STRING) @Column(name = "riesgo_nivel", nullable = false, length = 10)
    var riesgoNivel: NivelRiesgo = NivelRiesgo.ALTO

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "traza_inferencia")
    var trazaInferencia: List<Map<String, Any?>>? = null
}

/** Propiedad indirecta: `analisis_id` → `analisis_financiero.usuario_id`. */
@Entity
@Table(name = "recomendacion")
@Immutable
class RecomendacionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "analisis_id", nullable = false) var analisisId: Long = 0
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 40) var codigo: CodigoRecomendacion = CodigoRecomendacion.MANTENER_PLAN
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) var tipo: TipoRecomendacion = TipoRecomendacion.INFORMATIVA
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) var categoria: CategoriaRecomendacion = CategoriaRecomendacion.MANTENER_PLAN
    @Column(nullable = false) var prioridad: Short = 0
    @Column(nullable = false, length = 150) var titulo: String = ""
    @Column(nullable = false) var explicacion: String = ""
    @Column(name = "creado_en", nullable = false) var creadoEn: Instant = Instant.EPOCH

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    var evidencia: Map<String, String> = emptyMap()
}
