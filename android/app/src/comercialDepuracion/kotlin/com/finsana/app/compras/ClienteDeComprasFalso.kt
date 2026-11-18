package com.finsana.app.compras

import android.app.Activity
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Google Play SIMULADO para las pruebas del gemelo de depuración (`comercialDepuracion`, que nunca se publica). No hay Play, ni cuenta, ni cobro: cada compra se
 * FIRMA con un par de claves RSA de prueba (la variante valida esa firma con su clave pública, igual que validaría la de Google). Las pruebas lo controlan con
 * `AutopruebasDerechosActivity` (modo `configurar`).
 *
 * El token de una compra simulada es `tok-<TIPO>-<milisegundos>-<n>`: el servicio simulado (TransporteFalso) lee de él el tipo y la hora de la compra.
 */
object ClienteDeComprasFalso : ClienteDeCompras {
    enum class Modo {
        /** Compra completada. */
        EXITOSA,

        /** Pendiente de pago: no concede nada. */
        PENDIENTE,

        /** La persona cancela. */
        CANCELADA,

        /** Error de Play. */
        ERROR,

        /** Compra completada pero con una firma que no es de Google: debe rechazarse. */
        FIRMA_INVALIDA,

        /** Entrega el token de la ÚLTIMA compra (ya atado a otra cuenta en el servicio simulado) con el identificador de la cuenta actual. */
        REUTILIZAR_TOKEN,
    }

    @Volatile
    var modo: Modo = Modo.EXITOSA

    /** Play no disponible (sin conexión con Play). */
    @Volatile
    var sinPlay = false

    /** Solo eventos y tipos (nunca tokens ni identificadores completos). */
    val registro = CopyOnWriteArrayList<String>()

    private val pares by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair() }
    val clavePublicaBase64: String by lazy { Base64.getEncoder().encodeToString(pares.public.encoded) }

    private val poseidas = CopyOnWriteArrayList<CompraDePlay>()
    private var contador = 0

    fun reiniciar() {
        modo = Modo.EXITOSA
        sinPlay = false
        registro.clear()
        poseidas.clear()
    }

    private fun firmar(datos: String, valida: Boolean): String {
        val bytes = Signature.getInstance("SHA1withRSA").run {
            initSign(pares.private)
            update(datos.toByteArray(Charsets.UTF_8))
            sign()
        }
        if (!valida) bytes[0] = (bytes[0] + 1).toByte()
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun fabricar(tipo: TipoDeCompra, cuenta: String, estado: EstadoDeCompraDePlay, token: String? = null, firmaValida: Boolean = true): CompraDePlay {
        val ahora = System.currentTimeMillis()
        val t = token ?: "tok-${tipo.name}-$ahora-${++contador}"
        val producto = if (tipo == TipoDeCompra.COMPRA_INICIAL) Productos.COMPRA_INICIAL else Productos.SUSCRIPCION
        val json = """{"orderId":"GPA.simulado","packageName":"com.finsana.app.comercial","productId":"$producto","purchaseTime":$ahora,"purchaseState":${if (estado == EstadoDeCompraDePlay.COMPRADA) 0 else 4},"purchaseToken":"$t","acknowledged":false}"""
        return CompraDePlay(t, producto, tipo, estado, false, cuenta, ahora, json, firmar(json, firmaValida))
    }

    override fun productos(alTerminar: (List<ProductoDePlay>) -> Unit) {
        registro += "productos"
        alTerminar(if (sinPlay) emptyList() else TipoDeCompra.values().map { ProductoDePlay(it, if (it == TipoDeCompra.COMPRA_INICIAL) Productos.COMPRA_INICIAL else Productos.SUSCRIPCION, "Precio de prueba") })
    }

    override fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit) {
        registro += "comprar:$tipo:${if (cuentaOfuscada.length == 64) "id64" else "id-raro"}"
        if (sinPlay) return alTerminar(ResultadoDeCompra.Error("PLAY_NO_DISPONIBLE"))
        when (modo) {
            Modo.EXITOSA -> fabricar(tipo, cuentaOfuscada, EstadoDeCompraDePlay.COMPRADA).also { poseidas += it; alTerminar(ResultadoDeCompra.Exitosa(it)) }
            Modo.PENDIENTE -> alTerminar(ResultadoDeCompra.Pendiente)
            Modo.CANCELADA -> alTerminar(ResultadoDeCompra.Cancelada)
            Modo.ERROR -> alTerminar(ResultadoDeCompra.Error("ERROR_DE_PLAY"))
            Modo.FIRMA_INVALIDA -> alTerminar(ResultadoDeCompra.Exitosa(fabricar(tipo, cuentaOfuscada, EstadoDeCompraDePlay.COMPRADA, firmaValida = false)))
            Modo.REUTILIZAR_TOKEN -> {
                val anterior = poseidas.lastOrNull() ?: return alTerminar(ResultadoDeCompra.Error("SIN_COMPRA_ANTERIOR"))
                alTerminar(ResultadoDeCompra.Exitosa(fabricar(anterior.tipo, cuentaOfuscada, EstadoDeCompraDePlay.COMPRADA, token = anterior.token)))
            }
        }
    }

    override fun comprasExistentes(alTerminar: (List<CompraDePlay>?) -> Unit) {
        registro += "existentes"
        alTerminar(if (sinPlay) null else poseidas.toList())
    }

    override fun reconocer(compra: CompraDePlay, alTerminar: (Boolean) -> Unit) {
        registro += "reconocer:${compra.tipo}"
        alTerminar(true)
    }

    override fun cerrar() = Unit
}
