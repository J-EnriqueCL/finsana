package com.finsana.app.compras

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * El cliente REAL de Google Play Billing (billing-ktx; solo se usa su API de retrollamadas). Solo existe en las variantes comerciales.
 *
 * NO PROBADO contra Google Play: esta clase se compila y se revisa, pero hasta que exista la cuenta de desarrollador, los productos y un canal de pruebas
 * (docs/suscripcion.md §7), su comportamiento real (precios, flujo de compra, estados pendientes) está sin verificar. Toda la lógica de decisión vive en
 * [ServicioDeCompras], que sí está probada con un cliente falso.
 *
 * La compra se lanza con `setObfuscatedAccountId`: un identificador de un solo sentido (SHA-256 del UID, 64 caracteres), nunca el correo.
 */
class ClienteDePlayBilling(
    private val contexto: Context,
    private val productoCompraInicial: String,
    private val productoSuscripcion: String,
) : ClienteDeCompras {

    private var alComprar: ((ResultadoDeCompra) -> Unit)? = null
    private var detalles: Map<TipoDeCompra, ProductDetails> = emptyMap()

    private val escucha = PurchasesUpdatedListener { resultado, compras ->
        val devolver = alComprar
        alComprar = null
        if (devolver != null) devolver(interpretar(resultado, compras))
    }

    private val cliente: BillingClient by lazy {
        BillingClient.newBuilder(contexto.applicationContext)
            .setListener(escucha)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().enablePrepaidPlans().build())
            .enableAutoServiceReconnection()
            .build()
    }

    /** Conecta (una sola vez) y entrega el cliente listo, o `null` si Play no está disponible. */
    private fun conectado(luego: (BillingClient?) -> Unit) {
        if (cliente.isReady) return luego(cliente)
        cliente.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(resultado: BillingResult) {
                luego(if (resultado.responseCode == BillingClient.BillingResponseCode.OK) cliente else null)
            }

            override fun onBillingServiceDisconnected() = Unit // la reconexión automática lo reintenta
        })
    }

    private fun idDe(tipo: TipoDeCompra) = if (tipo == TipoDeCompra.COMPRA_INICIAL) productoCompraInicial else productoSuscripcion
    private fun tipoDeProducto(tipo: TipoDeCompra) = if (tipo == TipoDeCompra.COMPRA_INICIAL) BillingClient.ProductType.INAPP else BillingClient.ProductType.SUBS

    override fun productos(alTerminar: (List<ProductoDePlay>) -> Unit) {
        conectado { c ->
            if (c == null) return@conectado alTerminar(emptyList())
            val consultados = HashMap<TipoDeCompra, ProductDetails>()
            val pendientes = intArrayOf(TipoDeCompra.values().size)
            for (tipo in TipoDeCompra.values()) {
                val producto = QueryProductDetailsParams.Product.newBuilder().setProductId(idDe(tipo)).setProductType(tipoDeProducto(tipo)).build()
                c.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(producto)).build()) { _, resultado ->
                    resultado.productDetailsList.firstOrNull()?.let { synchronized(consultados) { consultados[tipo] = it } }
                    val faltan = synchronized(pendientes) { --pendientes[0] }
                    if (faltan == 0) {
                        detalles = synchronized(consultados) { HashMap(consultados) }
                        alTerminar(TipoDeCompra.values().map { t -> ProductoDePlay(t, idDe(t), precioDe(detalles[t])) })
                    }
                }
            }
        }
    }

    private fun precioDe(d: ProductDetails?): String? =
        d?.oneTimePurchaseOfferDetails?.formattedPrice
            ?: d?.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice

    override fun comprar(actividad: Activity?, tipo: TipoDeCompra, cuentaOfuscada: String, alTerminar: (ResultadoDeCompra) -> Unit) {
        if (actividad == null) return alTerminar(ResultadoDeCompra.Error("SIN_PANTALLA"))
        if (alComprar != null) return alTerminar(ResultadoDeCompra.Error("COMPRA_EN_CURSO"))
        conectado { c ->
            if (c == null) return@conectado alTerminar(ResultadoDeCompra.Error("PLAY_NO_DISPONIBLE"))
            val producto = QueryProductDetailsParams.Product.newBuilder().setProductId(idDe(tipo)).setProductType(tipoDeProducto(tipo)).build()
            c.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(listOf(producto)).build()) { _, resultado ->
                val d = resultado.productDetailsList.firstOrNull() ?: return@queryProductDetailsAsync alTerminar(ResultadoDeCompra.Error("PRODUCTO_NO_ENCONTRADO"))
                val parametros = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply {
                    d.subscriptionOfferDetails?.firstOrNull()?.offerToken?.let { setOfferToken(it) }
                }.build()
                alComprar = alTerminar
                val r = c.launchBillingFlow(
                    actividad,
                    BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(parametros)).setObfuscatedAccountId(cuentaOfuscada).build(),
                )
                if (r.responseCode != BillingClient.BillingResponseCode.OK) {
                    alComprar = null
                    alTerminar(interpretar(r, null))
                }
            }
        }
    }

    override fun comprasExistentes(alTerminar: (List<CompraDePlay>?) -> Unit) {
        conectado { c ->
            if (c == null) return@conectado alTerminar(null)
            val todas = ArrayList<CompraDePlay>()
            var fallo = false
            fun consultar(tipo: TipoDeCompra, luego: () -> Unit) {
                c.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(tipoDeProducto(tipo)).build()) { r, compras ->
                    if (r.responseCode == BillingClient.BillingResponseCode.OK) compras.mapNotNull { convertir(it, tipo) }.let(todas::addAll) else fallo = true
                    luego()
                }
            }
            consultar(TipoDeCompra.COMPRA_INICIAL) { consultar(TipoDeCompra.SUSCRIPCION) { alTerminar(if (fallo) null else todas) } }
        }
    }

    override fun reconocer(compra: CompraDePlay, alTerminar: (Boolean) -> Unit) {
        conectado { c ->
            if (c == null) return@conectado alTerminar(false)
            c.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(compra.token).build()) { r ->
                alTerminar(r.responseCode == BillingClient.BillingResponseCode.OK)
            }
        }
    }

    override fun cerrar() {
        runCatching { cliente.endConnection() }
    }

    private fun interpretar(r: BillingResult, compras: List<Purchase>?): ResultadoDeCompra = when (r.responseCode) {
        BillingClient.BillingResponseCode.OK -> {
            val c = compras?.firstNotNullOfOrNull { convertir(it, null) }
            when {
                c == null -> ResultadoDeCompra.Error("SIN_COMPRA")
                c.estado == EstadoDeCompraDePlay.PENDIENTE -> ResultadoDeCompra.Pendiente
                else -> ResultadoDeCompra.Exitosa(c)
            }
        }
        BillingClient.BillingResponseCode.USER_CANCELED -> ResultadoDeCompra.Cancelada
        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> ResultadoDeCompra.Error("YA_COMPRADO")
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE, BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE -> ResultadoDeCompra.Error("PLAY_NO_DISPONIBLE")
        else -> ResultadoDeCompra.Error("ERROR_DE_PLAY")
    }

    private fun convertir(p: Purchase, tipo: TipoDeCompra?): CompraDePlay? {
        val id = p.products.firstOrNull() ?: return null
        val t = tipo ?: if (id == productoSuscripcion) TipoDeCompra.SUSCRIPCION else if (id == productoCompraInicial) TipoDeCompra.COMPRA_INICIAL else return null
        val estado = when (p.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> EstadoDeCompraDePlay.COMPRADA
            else -> EstadoDeCompraDePlay.PENDIENTE
        }
        return CompraDePlay(p.purchaseToken, id, t, estado, p.isAcknowledged, p.accountIdentifiers?.obfuscatedAccountId, p.purchaseTime, p.originalJson, p.signature)
    }
}
