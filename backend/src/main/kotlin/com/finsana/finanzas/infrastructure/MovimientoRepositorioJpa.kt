package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.TotalMovimientos
import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

@Repository
class MovimientoRepositorioJpa(
    private val jpa: MovimientoJpaRepository,
    private val em: EntityManager,
) : MovimientoRepositorio {

    override fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento {
        val entidad = MovimientoEntity(usuarioId = usuarioId, creadoEn = ahora, actualizadoEn = ahora)
        entidad.aplicar(datos)
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun buscar(usuarioId: Long, id: Long): Movimiento? =
        jpa.findByIdAndUsuarioId(id, usuarioId)?.aDominio()

    override fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento? {
        // El propietario no se toca: solo cambian los datos del movimiento.
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return null
        entidad.aplicar(datos)
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return false
        jpa.delete(entidad)
        jpa.flush()
        return true
    }

    override fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento> {
        val especificacion = Specification<MovimientoEntity> { raiz, _, cb ->
            cb.and(*condiciones(cb, raiz, usuarioId, filtro).toTypedArray())
        }
        // Orden fijo y estable: fecha e id descendentes.
        val orden = Sort.by(Sort.Order.desc("fecha"), Sort.Order.desc("id"))
        val resultado = jpa.findAll(especificacion, PageRequest.of(pagina, tamano, orden))
        return Pagina(resultado.content.map { it.aDominio() }, resultado.totalElements, pagina, tamano)
    }

    override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> =
        jpa.totales(usuarioId, desde, hastaExclusivo)
            .map { TotalMovimientos(it.tipo, it.categoria, it.total, it.cantidad) }

    override fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos> {
        // Mismas condiciones que `listar`, pero agregadas sobre TODO el conjunto, sin paginar.
        val cb = em.criteriaBuilder
        val consulta = cb.createQuery(TotalFila::class.java)
        val raiz = consulta.from(MovimientoEntity::class.java)
        consulta
            .select(
                cb.construct(
                    TotalFila::class.java,
                    raiz.get<Any>("tipo"),
                    raiz.get<Any>("categoria"),
                    cb.sum(raiz.get<BigDecimal>("monto")),
                    cb.count(raiz),
                ),
            )
            .where(*condiciones(cb, raiz, usuarioId, filtro).toTypedArray())
            .groupBy(raiz.get<Any>("tipo"), raiz.get<Any>("categoria"))
        return em.createQuery(consulta).resultList.map { TotalMovimientos(it.tipo, it.categoria, it.total, it.cantidad) }
    }

    /** Condiciones compartidas por el listado y los totales: siempre incluyen al propietario. */
    private fun condiciones(
        cb: CriteriaBuilder,
        raiz: Root<MovimientoEntity>,
        usuarioId: Long,
        filtro: FiltroMovimientos,
    ): List<Predicate> {
        val condiciones = mutableListOf<Predicate>(cb.equal(raiz.get<Long>("usuarioId"), usuarioId))
        filtro.mes?.let {
            condiciones += cb.greaterThanOrEqualTo(raiz.get<LocalDate>("fecha"), it.atDay(1))
            condiciones += cb.lessThan(raiz.get<LocalDate>("fecha"), it.plusMonths(1).atDay(1))
        }
        filtro.tipo?.let { condiciones += cb.equal(raiz.get<Any>("tipo"), it) }
        filtro.categoria?.let { condiciones += cb.equal(raiz.get<Any>("categoria"), it) }
        return condiciones
    }

    private fun MovimientoEntity.aplicar(datos: DatosMovimiento) {
        tipo = datos.tipo
        categoria = datos.categoria
        deudaId = datos.deudaId
        monto = datos.monto.setScale(2)
        fecha = datos.fecha
        concepto = datos.concepto
    }

    private fun MovimientoEntity.aDominio() = Movimiento(
        id = id!!,
        usuarioId = usuarioId,
        datos = DatosMovimiento(
            tipo = tipo,
            monto = monto,
            fecha = fecha,
            categoria = categoria,
            deudaId = deudaId,
            concepto = concepto,
        ),
        creadoEn = creadoEn,
        actualizadoEn = actualizadoEn,
    )
}
