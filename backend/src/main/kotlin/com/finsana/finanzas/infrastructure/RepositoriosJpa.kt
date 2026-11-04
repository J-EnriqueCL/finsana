package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoMovimiento
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.JpaSpecificationExecutor
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/*
 * Repositorios Spring Data. Son detalle de infraestructura: ningún servicio de dominio los usa
 * directamente, solo los adaptadores que implementan los puertos del dominio. Cada consulta por
 * identificador incluye al propietario.
 */

/** Fila agregada de totales; la usa la expresión de constructor de [MovimientoJpaRepository.totales]. */
class TotalFila(
    val tipo: TipoMovimiento,
    val categoria: CategoriaMovimiento?,
    val total: BigDecimal,
    val cantidad: Long,
)

interface MovimientoJpaRepository : JpaRepository<MovimientoEntity, Long>, JpaSpecificationExecutor<MovimientoEntity> {

    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): MovimientoEntity?

    @Query(
        "select new com.finsana.finanzas.infrastructure.TotalFila(m.tipo, m.categoria, sum(m.monto), count(m)) " +
            "from MovimientoEntity m " +
            "where m.usuarioId = :usuarioId and m.fecha >= :desde and m.fecha < :hasta " +
            "group by m.tipo, m.categoria",
    )
    fun totales(
        @Param("usuarioId") usuarioId: Long,
        @Param("desde") desde: LocalDate,
        @Param("hasta") hasta: LocalDate,
    ): List<TotalFila>
}

interface RegistroMensualJpaRepository : JpaRepository<RegistroMensualEntity, Long> {

    fun findByUsuarioIdAndPeriodo(usuarioId: Long, periodo: LocalDate): RegistroMensualEntity?

    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): RegistroMensualEntity?

    fun findByUsuarioIdAndPeriodoIn(usuarioId: Long, periodos: Collection<LocalDate>): List<RegistroMensualEntity>

    /** Bloqueo de escritura (`SELECT ... FOR UPDATE`) hasta que termine la transacción. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RegistroMensualEntity r where r.usuarioId = :usuarioId and r.periodo = :periodo")
    fun buscarParaActualizar(
        @Param("usuarioId") usuarioId: Long,
        @Param("periodo") periodo: LocalDate,
    ): RegistroMensualEntity?

    /** Crea la cabecera abierta si no existe. Concurrente-seguro: la segunda inserción simplemente no hace nada. */
    @Modifying(flushAutomatically = true)
    @Query(
        nativeQuery = true,
        value = "INSERT INTO registro_mensual (usuario_id, periodo, estado, creado_en, actualizado_en) " +
            "VALUES (:usuarioId, :periodo, 'ABIERTO', :ahora, :ahora) ON CONFLICT (usuario_id, periodo) DO NOTHING",
    )
    fun crearSiNoExiste(
        @Param("usuarioId") usuarioId: Long,
        @Param("periodo") periodo: LocalDate,
        @Param("ahora") ahora: Instant,
    ): Int
}

interface SaldoPeriodoJpaRepository : JpaRepository<SaldoPeriodoEntity, Long> {

    /** Acceso indirecto: el propietario se resuelve por la cabecera. */
    @Query(
        "select s from SaldoPeriodoEntity s, RegistroMensualEntity r " +
            "where s.registroId = r.id and r.usuarioId = :usuarioId and r.periodo = :periodo",
    )
    fun buscarPorUsuarioYPeriodo(
        @Param("usuarioId") usuarioId: Long,
        @Param("periodo") periodo: LocalDate,
    ): SaldoPeriodoEntity?

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update SaldoPeriodoEntity s set s.requiereReconfirmacion = true where s.registroId = :registroId")
    fun marcarReconfirmacion(@Param("registroId") registroId: Long): Int
}

interface ActivoJpaRepository : JpaRepository<ActivoEntity, Long> {
    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): ActivoEntity?

    fun findByUsuarioIdOrderByNombreAscIdAsc(usuarioId: Long): List<ActivoEntity>

    @Query("select sum(a.valor) from ActivoEntity a where a.usuarioId = :usuarioId")
    fun sumaTotal(@Param("usuarioId") usuarioId: Long): BigDecimal?

    @Query("select sum(a.valor) from ActivoEntity a where a.usuarioId = :usuarioId and a.tipo = :tipo")
    fun sumaPorTipo(@Param("usuarioId") usuarioId: Long, @Param("tipo") tipo: TipoActivo): BigDecimal?

    @Query("select sum(a.valor) from ActivoEntity a where a.usuarioId = :usuarioId and a.esReservaEmergencia = true")
    fun sumaReserva(@Param("usuarioId") usuarioId: Long): BigDecimal?

    @Query("select min(a.actualizadoEn) from ActivoEntity a where a.usuarioId = :usuarioId")
    fun actualizadoMasAntiguo(@Param("usuarioId") usuarioId: Long): Instant?
}

interface DeudaJpaRepository : JpaRepository<DeudaEntity, Long> {
    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): DeudaEntity?

    fun findByUsuarioIdOrderByNombreAscIdAsc(usuarioId: Long): List<DeudaEntity>

    fun findByUsuarioIdAndActivaOrderByNombreAscIdAsc(usuarioId: Long, activa: Boolean): List<DeudaEntity>

    @Query("select sum(d.saldoActual) from DeudaEntity d where d.usuarioId = :usuarioId and d.activa = true")
    fun sumaSaldoActivas(@Param("usuarioId") usuarioId: Long): BigDecimal?

    @Query("select sum(d.pagoMensual) from DeudaEntity d where d.usuarioId = :usuarioId and d.activa = true")
    fun sumaCuotasActivas(@Param("usuarioId") usuarioId: Long): BigDecimal?

    @Query("select min(d.actualizadoEn) from DeudaEntity d where d.usuarioId = :usuarioId and d.activa = true")
    fun actualizadoMasAntiguoActivas(@Param("usuarioId") usuarioId: Long): Instant?
}

interface PasivoJpaRepository : JpaRepository<PasivoEntity, Long> {
    fun findByIdAndUsuarioId(id: Long, usuarioId: Long): PasivoEntity?

    fun findByUsuarioIdOrderByNombreAscIdAsc(usuarioId: Long): List<PasivoEntity>

    @Query("select sum(p.monto) from PasivoEntity p where p.usuarioId = :usuarioId")
    fun suma(@Param("usuarioId") usuarioId: Long): BigDecimal?

    @Query("select min(p.actualizadoEn) from PasivoEntity p where p.usuarioId = :usuarioId")
    fun actualizadoMasAntiguo(@Param("usuarioId") usuarioId: Long): Instant?
}
