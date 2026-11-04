package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.ActivoRepositorio
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoRepositorio
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import org.springframework.stereotype.Repository
import java.math.BigDecimal
import java.time.Instant

@Repository
class PosicionPatrimonialRepositorioJpa(
    private val activos: ActivoJpaRepository,
    private val deudas: DeudaJpaRepository,
    private val pasivos: PasivoJpaRepository,
) : PosicionPatrimonialRepositorio {

    override fun actual(usuarioId: Long): PosicionActual {
        val posicion = PosicionPatrimonial(
            activosTotales = activos.sumaTotal(usuarioId).orCero(),
            activosLiquidos = activos.sumaPorTipo(usuarioId, TipoActivo.LIQUIDO).orCero(),
            inversiones = activos.sumaPorTipo(usuarioId, TipoActivo.INVERSION).orCero(),
            // La reserva es parte de los activos líquidos y de los totales: no se suma otra vez.
            reservaEmergencia = activos.sumaReserva(usuarioId).orCero(),
            saldoDeudas = deudas.sumaSaldoActivas(usuarioId).orCero(),
            pasivosRegistrados = pasivos.suma(usuarioId).orCero(),
            cuotasPrevistas = deudas.sumaCuotasActivas(usuarioId).orCero(),
        )
        val masAntiguo = listOfNotNull(
            activos.actualizadoMasAntiguo(usuarioId),
            deudas.actualizadoMasAntiguoActivas(usuarioId),
            pasivos.actualizadoMasAntiguo(usuarioId),
        ).minOrNull()
        return PosicionActual(posicion, masAntiguo)
    }

    private fun BigDecimal?.orCero(): BigDecimal = this ?: BigDecimal.ZERO
}

@Repository
class DeudaRepositorioJpa(private val jpa: DeudaJpaRepository) : DeudaRepositorio {

    override fun buscar(usuarioId: Long, id: Long): Deuda? = jpa.findByIdAndUsuarioId(id, usuarioId)?.aDominio()

    override fun listar(usuarioId: Long, activa: Boolean?): List<Deuda> =
        (if (activa == null) jpa.findByUsuarioIdOrderByNombreAscIdAsc(usuarioId)
        else jpa.findByUsuarioIdAndActivaOrderByNombreAscIdAsc(usuarioId, activa)).map { it.aDominio() }

    override fun crear(usuarioId: Long, datos: DatosDeuda, ahora: Instant): Deuda {
        val entidad = DeudaEntity(
            usuarioId = usuarioId,
            nombre = datos.nombre,
            tipo = datos.tipo.name,
            saldoActual = datos.saldoActual.setScale(2),
            pagoMensual = datos.pagoMensual.setScale(2),
            tasaInteresAnual = datos.tasaInteresAnual?.setScale(2),
            activa = datos.activa,
            creadoEn = ahora,
            actualizadoEn = ahora,
        )
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun editar(usuarioId: Long, id: Long, edicion: EdicionDeuda, ahora: Instant): Deuda? {
        // Se localiza por (id, propietario) y nunca se reasigna `usuarioId`; el saldo no se toca aquí.
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return null
        entidad.nombre = edicion.nombre
        entidad.tipo = edicion.tipo.name
        entidad.pagoMensual = edicion.pagoMensual.setScale(2)
        entidad.tasaInteresAnual = edicion.tasaInteresAnual?.setScale(2)
        entidad.activa = edicion.activa
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun actualizarSaldo(usuarioId: Long, id: Long, nuevoSaldo: BigDecimal, ahora: Instant): Boolean {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return false
        entidad.saldoActual = nuevoSaldo.setScale(2)
        entidad.actualizadoEn = ahora
        jpa.saveAndFlush(entidad)
        return true
    }

    private fun DeudaEntity.aDominio() = Deuda(
        id = id!!,
        usuarioId = usuarioId,
        saldoActual = saldoActual,
        pagoMensual = pagoMensual,
        activa = activa,
        nombre = nombre,
        tipo = TipoDeuda.valueOf(tipo),
        tasaInteresAnual = tasaInteresAnual,
    )
}

@Repository
class ActivoRepositorioJpa(private val jpa: ActivoJpaRepository) : ActivoRepositorio {

    override fun buscar(usuarioId: Long, id: Long): Activo? = jpa.findByIdAndUsuarioId(id, usuarioId)?.aDominio()

    override fun listar(usuarioId: Long): List<Activo> =
        jpa.findByUsuarioIdOrderByNombreAscIdAsc(usuarioId).map { it.aDominio() }

    override fun crear(usuarioId: Long, datos: DatosActivo, ahora: Instant): Activo {
        val entidad = ActivoEntity(
            usuarioId = usuarioId,
            nombre = datos.nombre,
            tipo = datos.tipo,
            valor = datos.valor.setScale(2),
            esReservaEmergencia = false,
            creadoEn = ahora,
            actualizadoEn = ahora,
        )
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun editar(usuarioId: Long, id: Long, edicion: EdicionActivo, ahora: Instant): Activo? {
        // Solo nombre y valor: ni el propietario ni el tipo cambian.
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return null
        entidad.nombre = edicion.nombre
        entidad.valor = edicion.valor.setScale(2)
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return false
        jpa.delete(entidad)
        jpa.flush()
        return true
    }

    override fun definirReservaEmergencia(usuarioId: Long, id: Long, esReserva: Boolean, ahora: Instant): Boolean {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return false
        entidad.esReservaEmergencia = esReserva
        entidad.actualizadoEn = ahora
        jpa.saveAndFlush(entidad)
        return true
    }

    private fun ActivoEntity.aDominio() = Activo(
        id = id!!,
        usuarioId = usuarioId,
        tipo = tipo,
        valor = valor,
        esReservaEmergencia = esReservaEmergencia,
        nombre = nombre,
    )
}

@Repository
class PasivoRepositorioJpa(private val jpa: PasivoJpaRepository) : PasivoRepositorio {

    override fun buscar(usuarioId: Long, id: Long): Pasivo? = jpa.findByIdAndUsuarioId(id, usuarioId)?.aDominio()

    override fun listar(usuarioId: Long): List<Pasivo> =
        jpa.findByUsuarioIdOrderByNombreAscIdAsc(usuarioId).map { it.aDominio() }

    override fun crear(usuarioId: Long, datos: DatosPasivo, ahora: Instant): Pasivo {
        val entidad = PasivoEntity(
            usuarioId = usuarioId,
            nombre = datos.nombre,
            monto = datos.monto.setScale(2),
            creadoEn = ahora,
            actualizadoEn = ahora,
        )
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun editar(usuarioId: Long, id: Long, datos: DatosPasivo, ahora: Instant): Pasivo? {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return null
        entidad.nombre = datos.nombre
        entidad.monto = datos.monto.setScale(2)
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean {
        val entidad = jpa.findByIdAndUsuarioId(id, usuarioId) ?: return false
        jpa.delete(entidad)
        jpa.flush()
        return true
    }

    private fun PasivoEntity.aDominio() = Pasivo(id!!, usuarioId, nombre, monto)
}
