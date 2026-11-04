package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.DeclaracionSaldos
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.SaldoPeriodoRepositorio
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.YearMonth

@Repository
class PeriodoRepositorioJpa(private val jpa: RegistroMensualJpaRepository) : PeriodoRepositorio {

    override fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo {
        jpa.crearSiNoExiste(usuarioId, mes.atDay(1), ahora)
        val entidad = jpa.buscarParaActualizar(usuarioId, mes.atDay(1))
            ?: error("La cabecera del periodo $mes debería existir tras crearla")
        return entidad.aDominio()
    }

    override fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo? =
        jpa.buscarParaActualizar(usuarioId, mes.atDay(1))?.aDominio()

    override fun buscar(usuarioId: Long, mes: YearMonth): Periodo? =
        jpa.findByUsuarioIdAndPeriodo(usuarioId, mes.atDay(1))?.aDominio()

    override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> =
        jpa.findByUsuarioIdAndPeriodoIn(usuarioId, meses.map { it.atDay(1) })
            .associate { YearMonth.from(it.periodo) to it.estado }

    override fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo {
        val entidad = jpa.findByIdAndUsuarioId(periodo.id, periodo.usuarioId)
            ?: error("La cabecera ${periodo.id} desapareció durante la transacción")
        entidad.estado = estado
        entidad.cerradoEn = cerradoEn
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    private fun RegistroMensualEntity.aDominio() = Periodo(
        id = id!!,
        usuarioId = usuarioId,
        mes = YearMonth.from(periodo),
        estado = estado,
        cerradoEn = cerradoEn,
    )
}

@Repository
class SaldoPeriodoRepositorioJpa(private val jpa: SaldoPeriodoJpaRepository) : SaldoPeriodoRepositorio {

    override fun buscar(usuarioId: Long, mes: YearMonth): SaldoPeriodo? =
        jpa.buscarPorUsuarioYPeriodo(usuarioId, mes.atDay(1))?.aDominio()

    override fun guardar(periodo: Periodo, declaracion: DeclaracionSaldos, ahora: Instant): SaldoPeriodo {
        // `periodo` proviene de una consulta ya filtrada por propietario.
        val entidad = jpa.findById(periodo.id).orElseGet { SaldoPeriodoEntity(registroId = periodo.id) }
        val p = declaracion.posicion
        entidad.fechaSaldo = declaracion.fechaSaldo
        entidad.capturadoEn = ahora
        entidad.procedencia = declaracion.procedencia
        entidad.requiereReconfirmacion = false
        entidad.activosTotales = p.activosTotales.setScale(2)
        entidad.activosLiquidos = p.activosLiquidos.setScale(2)
        entidad.inversiones = p.inversiones.setScale(2)
        entidad.reservaEmergencia = p.reservaEmergencia.setScale(2)
        entidad.saldoDeudas = p.saldoDeudas.setScale(2)
        entidad.pasivosRegistrados = p.pasivosRegistrados.setScale(2)
        entidad.cuotasPrevistas = p.cuotasPrevistas.setScale(2)
        entidad.gastoEsencialEstimado = declaracion.gastoEsencialEstimado?.setScale(2)
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun marcarReconfirmacion(periodo: Periodo) {
        jpa.marcarReconfirmacion(periodo.id)
    }

    private fun SaldoPeriodoEntity.aDominio() = SaldoPeriodo(
        periodoId = registroId,
        fechaSaldo = fechaSaldo,
        capturadoEn = capturadoEn,
        procedencia = procedencia,
        posicion = PosicionPatrimonial(
            activosTotales = activosTotales,
            activosLiquidos = activosLiquidos,
            inversiones = inversiones,
            reservaEmergencia = reservaEmergencia,
            saldoDeudas = saldoDeudas,
            pasivosRegistrados = pasivosRegistrados,
            cuotasPrevistas = cuotasPrevistas,
        ),
        gastoEsencialEstimado = gastoEsencialEstimado,
        requiereReconfirmacion = requiereReconfirmacion,
    )
}
