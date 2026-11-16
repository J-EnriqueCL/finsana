package com.finsana.finanzas.infrastructure

import com.finsana.finanzas.domain.DatosPerfil
import com.finsana.finanzas.domain.EnfoqueFinanciero
import com.finsana.finanzas.domain.NivelExplicacion
import com.finsana.finanzas.domain.PerfilFinanciero
import com.finsana.finanzas.domain.PerfilRepositorio
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.VistaPreferida
import com.finsana.shared.domain.Transacciones
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.time.Clock
import java.time.Instant

/** Una fila por usuario: la clave primaria es el propio usuario, así que no hay consulta por un identificador ajeno. */
@Entity
@Table(name = "perfil_financiero")
class PerfilEntity(
    @Id @Column(name = "usuario_id") var usuarioId: Long = 0,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) var enfoque: EnfoqueFinanciero = EnfoqueFinanciero.COMPLETO,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) var vista: VistaPreferida = VistaPreferida.DETALLADA,
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) var explicacion: NivelExplicacion = NivelExplicacion.VARIAS_OPCIONES,
    @Column(name = "mod_gastos", nullable = false) var modGastos: Boolean = true,
    @Column(name = "mod_deudas", nullable = false) var modDeudas: Boolean = false,
    @Column(name = "mod_reserva", nullable = false) var modReserva: Boolean = false,
    @Column(name = "mod_inversiones", nullable = false) var modInversiones: Boolean = false,
    @Column(name = "mod_analisis", nullable = false) var modAnalisis: Boolean = false,
    @Column(name = "creado_en", nullable = false) var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false) var actualizadoEn: Instant = Instant.EPOCH,
)

interface PerfilJpaRepository : JpaRepository<PerfilEntity, Long>

@Repository
class PerfilRepositorioJpa(private val jpa: PerfilJpaRepository) : PerfilRepositorio {

    override fun buscar(usuarioId: Long): PerfilFinanciero? = jpa.findById(usuarioId).map { it.aDominio() }.orElse(null)

    override fun guardar(usuarioId: Long, datos: DatosPerfil, ahora: Instant): PerfilFinanciero {
        val entidad = jpa.findById(usuarioId).orElseGet { PerfilEntity(usuarioId = usuarioId, creadoEn = ahora) }
        entidad.enfoque = datos.enfoque
        entidad.vista = datos.vista
        entidad.explicacion = datos.explicacion
        entidad.modGastos = datos.gastos
        entidad.modDeudas = datos.deudas
        entidad.modReserva = datos.reserva
        entidad.modInversiones = datos.inversiones
        entidad.modAnalisis = datos.analisis
        entidad.actualizadoEn = ahora
        return jpa.saveAndFlush(entidad).aDominio()
    }

    private fun PerfilEntity.aDominio() = PerfilFinanciero(
        usuarioId,
        DatosPerfil(enfoque, vista, explicacion, modGastos, modDeudas, modReserva, modInversiones, modAnalisis),
        creadoEn,
        actualizadoEn,
    )
}

@Configuration
class ServiciosPerfilConfig {
    @Bean
    fun perfilService(perfiles: PerfilRepositorio, reloj: Clock, transacciones: Transacciones) = PerfilService(perfiles, reloj, transacciones)
}
