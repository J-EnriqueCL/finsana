package com.finsana.app.compras

import android.app.Activity
import com.finsana.app.derechos.DatosDeDerecho
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/*
 * S8 (alcance B): compras con Google Play. La compra la hace el cliente de Play (real o, en el gemelo de depuración, uno falso); el DERECHO lo decide el
 * servicio de derechos con Google Play como fuente de verdad. Nada de esto toca los datos financieros, y el derecho solo gobierna crear análisis nuevos.
 */

enum class TipoDeCompra { COMPRA_INICIAL, SUSCRIPCION }

/** Un producto a la venta. [precio] viene localizado de Google Play (`null` si no se pudo consultar). */
class ProductoDePlay(val tipo: TipoDeCompra, val idDeProducto: String, val precio: String?)

enum class EstadoDeCompraDePlay { COMPRADA, PENDIENTE }

/** Una compra tal como la entrega Google Play. El token NUNCA se imprime ni se guarda. */
class CompraDePlay(
    val token: String,
    val producto: String,
    val tipo: TipoDeCompra,
    val estado: EstadoDeCompraDePlay,
    val reconocida: Boolean,
    /** El identificador ofuscado con el que se hizo la compra (`null` si no lo trae). */
    val cuentaOfuscada: String?,
    val compradaEnMs: Long,
    /** El JSON firmado por Google y su firma (base64), para validarlos localmente. */
    val datosFirmados: String,
    val firma: String,
) {
    override fun toString() = "CompraDePlay($tipo, $estado)"
}

sealed interface ResultadoDeCompra {
    class Exitosa(val compra: CompraDePlay) : ResultadoDeCompra
    object Pendiente : ResultadoDeCompra
    object Cancelada : ResultadoDeCompra
    class Error(val codigo: String) : ResultadoDeCompra
}

/**
 * El cliente de compras. Las implementaciones llaman a [alTerminar] desde cualquier hilo (Billing responde en el principal); quien las usa pasa el trabajo
 * pesado (la red) a otro hilo.
 */
interface ClienteDeCompras {
    fun productos(alTerminar: (List<ProductoDePlay>) -> Unit)

    /** Lanza la compra con el identificador ofuscado de la cuenta (nunca el correo ni el UID). [actividad] es la pantalla desde la que se compra. */
    fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit)

    /** Las compras que Google Play conoce de esta cuenta de Google en este teléfono; `null` si Play no está disponible. */
    fun comprasExistentes(alTerminar: (List<CompraDePlay>?) -> Unit)

    /** Reconoce la compra (Google la reembolsa sola si no se reconoce en 3 días). */
    fun reconocer(compra: CompraDePlay, alTerminar: (Boolean) -> Unit)

    fun cerrar()
}

/** Validación LOCAL de la firma de una compra con la clave pública de la aplicación en Play Console (RSA, SHA-1 con RSA, como firma Google). */
class ValidadorDeFirmaPlay(clavePublicaBase64: String?) {
    private val clave = try {
        clavePublicaBase64?.takeIf { it.isNotBlank() }?.let { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(it.trim()))) }
    } catch (e: Exception) {
        null
    }

    /** Falla CERRADO: sin clave configurada, o ante cualquier error, la firma no es válida. */
    fun validar(datosFirmados: String, firmaBase64: String): Boolean {
        val k = clave ?: return false
        return try {
            Signature.getInstance("SHA1withRSA").run {
                initVerify(k)
                update(datosFirmados.toByteArray(Charsets.UTF_8))
                verify(Base64.getDecoder().decode(firmaBase64))
            }
        } catch (e: Exception) {
            false
        }
    }

    val configurado: Boolean get() = clave != null
}

/** Lo que responde el servicio de derechos al verificar o consultar. */
sealed interface ResultadoDelServicio {
    /** Compra verificada: el derecho completo de la cuenta. */
    class Concedido(val datos: DatosDeDerecho) : ResultadoDelServicio

    /** La compra aún está pendiente de pago: no concede nada. */
    object Pendiente : ResultadoDelServicio

    /** El servicio la rechazó (por ejemplo, una compra ya atada a OTRA cuenta). [codigo] es fijo. */
    class Rechazada(val estado: Int, val codigo: String) : ResultadoDelServicio

    /** El servicio no responde (red, 5xx, límite): no es un rechazo. */
    object NoDisponible : ResultadoDelServicio

    /** No hay una sesión de Supabase utilizable para llamar al servicio. */
    object SinSesion : ResultadoDelServicio
}

/** Lo que responde el servicio al borrar la cuenta de Supabase. */
sealed interface ResultadoDeBorrado {
    object Borrada : ResultadoDeBorrado

    /** El servicio la rechazó ([codigo] es fijo). */
    class Rechazada(val estado: Int, val codigo: String) : ResultadoDeBorrado

    /** Red, 5xx o límite: no se sabe si se borró, así que la app NO cambia nada y se puede reintentar. */
    object NoDisponible : ResultadoDeBorrado

    object SinSesion : ResultadoDeBorrado
}
