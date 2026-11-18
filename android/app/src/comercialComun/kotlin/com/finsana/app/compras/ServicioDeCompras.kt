package com.finsana.app.compras

import android.app.Activity
import com.finsana.app.derechos.AlmacenDeDerecho
import com.finsana.app.derechos.CompraInicial
import com.finsana.app.derechos.DatosDeDerecho
import com.finsana.app.derechos.EstadoSuscripcion
import com.finsana.app.derechos.LecturaDeDerecho
import com.finsana.app.derechos.Suscripcion
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executor

enum class FaseDeCompra { INACTIVO, ESPERANDO_PLAY, VERIFICANDO, COMPLETADA, PROVISIONAL, PENDIENTE, CANCELADA, RECHAZADA, ERROR }

/** Estado de la compra en curso o de la última. [codigo] es fijo (nunca datos de la persona). */
class EstadoDeCompra(val fase: FaseDeCompra, val codigo: String? = null) {
    val enCurso: Boolean get() = fase == FaseDeCompra.ESPERANDO_PLAY || fase == FaseDeCompra.VERIFICANDO
}

/**
 * La compra y la restauración de una cuenta (S8). Reglas:
 *  - La compra se hace con el identificador OFUSCADO de la cuenta (nunca el correo ni el UID).
 *  - Se valida la FIRMA localmente y que la compra sea de ESTA cuenta; sin eso no se concede ni se reconoce nada.
 *  - Una compra PENDIENTE de pago no concede derecho.
 *  - El servicio de derechos decide: si responde bien, se guarda su derecho y se reconoce la compra; si la rechaza (por ejemplo, ya atada a otra cuenta), no se
 *    concede ni se reconoce (Google la reembolsa sola a los 3 días).
 *  - Si el servicio NO responde (red, caída, sin sesión): derecho PROVISIONAL por la compra ya validada, se reconoce la compra y queda «sincronización pendiente»:
 *    la próxima sincronización lo confirma o lo corrige. La app nunca guarda el token de la compra: para sincronizar vuelve a pedirlo a Google Play.
 *  - Nada de esto toca la exportación ni lo ya creado: el derecho solo gobierna crear análisis nuevos.
 *
 * El trabajo con red va en [ejecutor] (nunca el hilo principal). Los resultados de Play pueden llegar en cualquier hilo.
 */
class ServicioDeCompras(
    private val cliente: ClienteDeCompras,
    private val servicio: ClienteDelServicio,
    private val almacen: AlmacenDeDerecho,
    private val validador: ValidadorDeFirmaPlay,
    private val reloj: Clock,
    private val cuentaOfuscada: String,
    private val ejecutor: Executor,
) {
    @Volatile
    var estado: EstadoDeCompra = EstadoDeCompra(FaseDeCompra.INACTIVO)
        private set

    @Volatile
    private var productosEnCache: List<ProductoDePlay> = emptyList()

    fun productos(): List<ProductoDePlay> = productosEnCache

    /** Pide los productos (precios localizados) a Google Play. Se llama al abrir «Mi acceso»; si falla, no hay precios y se dice. */
    fun cargarProductos() {
        cliente.productos { productosEnCache = it }
    }

    /** Inicia una compra. Devuelve `false` si ya hay una en curso. Si no hay pantalla ([actividad] `null`), el cliente real informa del error. */
    fun comprar(tipo: TipoDeCompra, actividad: Activity?): Boolean {
        synchronized(this) {
            if (estado.enCurso) return false
            estado = EstadoDeCompra(FaseDeCompra.ESPERANDO_PLAY)
        }
        cliente.comprar(actividad, tipo, cuentaOfuscada) { r ->
            ejecutor.execute { alResultado(r) }
        }
        return true
    }

    private fun alResultado(r: ResultadoDeCompra) {
        when (r) {
            is ResultadoDeCompra.Exitosa -> {
                estado = EstadoDeCompra(FaseDeCompra.VERIFICANDO)
                estado = procesar(r.compra)
            }
            ResultadoDeCompra.Pendiente -> estado = EstadoDeCompra(FaseDeCompra.PENDIENTE)
            ResultadoDeCompra.Cancelada -> estado = EstadoDeCompra(FaseDeCompra.CANCELADA)
            is ResultadoDeCompra.Error -> estado = EstadoDeCompra(FaseDeCompra.ERROR, r.codigo)
        }
    }

    /** Restaura: lo que Google Play conoce de esta cuenta de Google y, además, lo que el servicio ya tiene de ESTA cuenta (teléfono nuevo, otra cuenta de Google). */
    fun restaurar(): Boolean {
        synchronized(this) {
            if (estado.enCurso) return false
            estado = EstadoDeCompra(FaseDeCompra.VERIFICANDO)
        }
        cliente.comprasExistentes { lista ->
            ejecutor.execute { estado = restaurarCon(lista) }
        }
        return true
    }

    /** Si quedó un derecho provisional, intenta confirmarlo (se llama al abrir la cuenta). No cambia nada si no hay nada pendiente. */
    fun sincronizarSiHaceFalta() {
        val pendiente = (almacen.leer() as? LecturaDeDerecho.Valida)?.datos?.sincronizacionPendiente == true
        if (pendiente) restaurar()
    }

    private fun restaurarCon(lista: List<CompraDePlay>?): EstadoDeCompra {
        var resultado: EstadoDeCompra? = null
        for (c in lista.orEmpty()) {
            val r = procesar(c)
            // se queda el resultado más favorable; un rechazo de una compra ajena no tapa una compra propia que sí concedió
            if (resultado == null || r.fase == FaseDeCompra.COMPLETADA || (r.fase == FaseDeCompra.PROVISIONAL && resultado.fase != FaseDeCompra.COMPLETADA)) resultado = r
        }
        if (resultado != null && (resultado.fase == FaseDeCompra.COMPLETADA || resultado.fase == FaseDeCompra.PROVISIONAL)) return resultado
        // Sin compras propias que concedan: lo que el servicio tenga de ESTA cuenta (la confirmación es la respuesta del servicio).
        return when (val s = servicio.consultar()) {
            is ResultadoDelServicio.Concedido ->
                if (s.datos.compra != null || s.datos.suscripcion != null) {
                    runCatching { almacen.guardar(s.datos.copy(ultimaConfirmacion = s.datos.ultimaConfirmacion ?: Instant.now(reloj), sincronizacionPendiente = false)) }
                    EstadoDeCompra(FaseDeCompra.COMPLETADA, "RESTAURADA")
                } else {
                    resultado ?: EstadoDeCompra(FaseDeCompra.INACTIVO, "SIN_COMPRAS")
                }
            ResultadoDelServicio.NoDisponible, ResultadoDelServicio.SinSesion ->
                resultado ?: if (lista == null) EstadoDeCompra(FaseDeCompra.ERROR, "SIN_CONEXION") else EstadoDeCompra(FaseDeCompra.INACTIVO, "SIN_COMPRAS")
            else -> resultado ?: EstadoDeCompra(FaseDeCompra.INACTIVO, "SIN_COMPRAS")
        }
    }

    /** Procesa UNA compra de Play: el corazón de las reglas de arriba. */
    internal fun procesar(c: CompraDePlay): EstadoDeCompra {
        if (c.estado == EstadoDeCompraDePlay.PENDIENTE) return EstadoDeCompra(FaseDeCompra.PENDIENTE)
        if (!validador.validar(c.datosFirmados, c.firma)) return EstadoDeCompra(FaseDeCompra.RECHAZADA, "FIRMA_INVALIDA")
        if (c.cuentaOfuscada != cuentaOfuscada) return EstadoDeCompra(FaseDeCompra.RECHAZADA, "CUENTA_NO_COINCIDE")
        return when (val r = servicio.verificar(c)) {
            is ResultadoDelServicio.Concedido -> {
                runCatching { almacen.guardar(r.datos.copy(ultimaConfirmacion = r.datos.ultimaConfirmacion ?: Instant.now(reloj), sincronizacionPendiente = false)) }
                reconocerSiHaceFalta(c)
                EstadoDeCompra(FaseDeCompra.COMPLETADA)
            }
            ResultadoDelServicio.Pendiente -> EstadoDeCompra(FaseDeCompra.PENDIENTE)
            is ResultadoDelServicio.Rechazada -> EstadoDeCompra(FaseDeCompra.RECHAZADA, r.codigo)
            ResultadoDelServicio.NoDisponible, ResultadoDelServicio.SinSesion -> {
                // Derecho PROVISIONAL por una compra ya validada; se reconoce y se corrige al sincronizar.
                runCatching { almacen.guardar(provisional(c)) }
                reconocerSiHaceFalta(c)
                EstadoDeCompra(FaseDeCompra.PROVISIONAL)
            }
        }
    }

    private fun provisional(c: CompraDePlay): DatosDeDerecho {
        val actual = (almacen.leer() as? LecturaDeDerecho.Valida)?.datos ?: DatosDeDerecho.NINGUNO
        val comprada = Instant.ofEpochMilli(c.compradaEnMs)
        val ahora = Instant.now(reloj)
        return when (c.tipo) {
            TipoDeCompra.COMPRA_INICIAL -> actual.copy(compra = CompraInicial(comprada), ultimaConfirmacion = ahora, sincronizacionPendiente = true)
            // El vencimiento real de una suscripción solo lo sabe Google/el servicio: aquí se supone un año, y la gracia de 7 días sin confirmar lo limita.
            TipoDeCompra.SUSCRIPCION -> actual.copy(suscripcion = Suscripcion(EstadoSuscripcion.ACTIVA, comprada.plus(Duration.ofDays(365))), ultimaConfirmacion = ahora, sincronizacionPendiente = true)
        }
    }

    private fun reconocerSiHaceFalta(c: CompraDePlay) {
        if (!c.reconocida) cliente.reconocer(c) { }
    }
}
