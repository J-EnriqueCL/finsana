package com.finsana.usuario.infrastructure

import com.finsana.shared.domain.ConflictoException
import com.finsana.usuario.domain.Usuario
import com.finsana.usuario.domain.UsuarioConHash
import com.finsana.usuario.domain.UsuarioRepositorio
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.Clock
import java.time.Instant

/**
 * Usuario. No se edita desde la aplicación (`@Immutable`): el alta crea la fila y cualquier cambio (p. ej. desactivar
 * una cuenta) es una operación administrativa fuera del MVP. El hash solo se lee en [UsuarioJpaRepository.buscarActivoPorCorreo].
 */
@Entity
@Table(name = "usuario")
@Immutable
class UsuarioEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    @Column(nullable = false, length = 255)
    var email: String = "",
    @Column(name = "password_hash", nullable = false, length = 255)
    var passwordHash: String = "",
    @Column(nullable = false, length = 120)
    var nombre: String = "",
    @Column(nullable = false)
    var activo: Boolean = true,
    @Column(name = "creado_en", nullable = false)
    var creadoEn: Instant = Instant.EPOCH,
    @Column(name = "actualizado_en", nullable = false)
    var actualizadoEn: Instant = Instant.EPOCH,
)

interface UsuarioJpaRepository : JpaRepository<UsuarioEntity, Long> {
    @Query("select count(u) > 0 from UsuarioEntity u where u.id = :id and u.activo = true")
    fun existeActivo(@Param("id") id: Long): Boolean

    @Query("select u from UsuarioEntity u where lower(u.email) = :correo and u.activo = true")
    fun buscarActivoPorCorreo(@Param("correo") correo: String): UsuarioEntity?

    @Query("select count(u) > 0 from UsuarioEntity u where lower(u.email) = :correo")
    fun existePorCorreo(@Param("correo") correo: String): Boolean
}

@Repository
class UsuarioRepositorioJpa(
    private val jpa: UsuarioJpaRepository,
    private val reloj: Clock,
) : UsuarioRepositorio {

    override fun existeActivo(id: Long): Boolean = jpa.existeActivo(id)

    override fun buscarActivoConHash(correo: String): UsuarioConHash? =
        jpa.buscarActivoPorCorreo(correo)?.let { UsuarioConHash(it.aDominio(), it.passwordHash) }

    override fun existePorCorreo(correo: String): Boolean = jpa.existePorCorreo(correo)

    override fun crear(correo: String, passwordHash: String, nombre: String): Usuario {
        val ahora = Instant.now(reloj)
        val entidad = UsuarioEntity(
            email = correo, passwordHash = passwordHash, nombre = nombre, activo = true,
            creadoEn = ahora, actualizadoEn = ahora,
        )
        try {
            return jpa.saveAndFlush(entidad).aDominio()
        } catch (e: DataIntegrityViolationException) {
            // Único índice único de la tabla además de la clave primaria: lower(email).
            throw ConflictoException("CORREO_YA_REGISTRADO", "Ya existe una cuenta con ese correo")
        }
    }

    private fun UsuarioEntity.aDominio() = Usuario(id!!, email, nombre)
}
