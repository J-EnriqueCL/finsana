package com.finsana.app.sesion

import android.content.Context
import android.net.Uri
import com.finsana.app.Servicios
import com.finsana.app.api.PuertaDeAnalisis
import com.finsana.app.api.Ruta
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.PantallaDeArchivos
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.ConexionSqlite
import com.finsana.app.datos.TransaccionesLocales
import com.finsana.app.compras.AlmacenDeOferta
import com.finsana.app.compras.BorradoDeCuenta
import com.finsana.app.compras.DatosLocalesDeCuenta
import com.finsana.app.compras.rutasDeCuenta
import com.finsana.app.compras.ClienteDeCompras
import com.finsana.app.compras.ClienteDelServicio
import com.finsana.app.compras.ServicioDeCompras
import com.finsana.app.compras.ValidadorDeFirmaPlay
import com.finsana.app.compras.extrasDeDerecho
import com.finsana.app.compras.rutasDeCompras
import com.finsana.app.derechos.AlmacenDeDerecho
import com.finsana.app.derechos.IdentificadorDeCuenta
import com.finsana.app.derechos.FirmadorDeDerecho
import com.finsana.app.derechos.FuenteDeTiempo
import com.finsana.app.derechos.KeystoreHmac
import com.finsana.app.derechos.PuertaDeDerecho
import com.finsana.app.derechos.TiempoAndroid
import com.finsana.app.derechos.rutasDerecho
import com.finsana.app.exportacion.AlmacenDeExportacion
import com.finsana.app.exportacion.SelectorExportacion
import com.finsana.app.exportacion.ServicioExportacion
import com.finsana.app.exportacion.rutasExportacion
import com.finsana.app.respaldo.ArchivosAndroid
import com.finsana.app.respaldo.EntradaSalidaArchivos
import com.finsana.app.respaldo.SelectorArchivos
import java.io.File
import java.time.Clock
import java.util.concurrent.Executors

/**
 * Lo propio de la variante comercial para UNA cuenta abierta (alcance B):
 *  - archivos REALES del sistema (selectores «guardar» y «abrir»): respaldo y exportación;
 *  - exportación legible, cifrado opcional y recordatorios (S2);
 *  - el almacén local del derecho (S4) y la puerta del análisis (S5), con `GET /derecho`.
 * Todo vive en carpetas de la cuenta FUERA de la base financiera. El derecho nunca interviene en la exportación ni en el respaldo.
 */
open class ComplementosComerciales(
    contexto: Context,
    cuenta: CuentaId,
    almacen: Almacen,
    reloj: Clock,
    verificar: () -> Unit,
    private val compras: DependenciasDeCompras,
    firmador: FirmadorDeDerecho = KeystoreHmac(),
    tiempo: FuenteDeTiempo = TiempoAndroid(contexto.contentResolver, reloj),
) : ComplementosDeCuenta() {

    private val carpeta = File(contexto.filesDir, "cuenta")

    /** Almacén local del derecho de esta cuenta (S4). Visible para el servicio de derechos y para las autopruebas de depuración. */
    val derecho = AlmacenDeDerecho(File(carpeta, "derecho"), cuenta, firmador, tiempo)

    private val puertaDeDerecho = PuertaDeDerecho(derecho, reloj)

    private val clienteDelServicio = ClienteDelServicio(compras.urlBase, compras.claveApi, compras.transporte(), compras.acceso)

    private val servicioDeCompras = ServicioDeCompras(
        compras.cliente,
        clienteDelServicio,
        derecho, compras.validador, reloj, IdentificadorDeCuenta.ofuscado(cuenta), Executors.newSingleThreadExecutor { Thread(it, "finsana-compras").also { h -> h.isDaemon = true } },
    )
    /** Borrado de la cuenta (criterio 20): tras confirmarlo el servicio, cierra la sesión y borra lo local solo si la persona lo eligió. */
    private val borradoDeCuenta = BorradoDeCuenta(clienteDelServicio) { borrarDatos ->
        val nombre = cuenta.nombreDeBase()
        val bases = contexto.getDatabasePath(nombre).parentFile
        SesionPrueba.cerrarPorBorradoDeCuenta(AVISO_TRAS_BORRAR, if (borrarDatos && bases != null) ({ DatosLocalesDeCuenta.borrar(bases, carpeta, cuenta.huella, nombre); Unit }) else null)
    }

    private val oferta = AlmacenDeOferta(File(carpeta, "oferta"), cuenta, reloj)

    private var respaldoDeLaCuenta: com.finsana.app.respaldo.ServicioRespaldo? = null

    private val exportacion = ServicioExportacion(
        almacen, TransaccionesLocales(ConexionSqlite(almacen), verificar), reloj, ArchivosAndroid(contexto.contentResolver),
        AlmacenDeExportacion(File(carpeta, "exportacion"), cuenta), { respaldoDeLaCuenta },
    )

    override val archivos: EntradaSalidaArchivos = ArchivosAndroid(contexto.contentResolver)
    override val rutas: List<Ruta> = rutasExportacion(exportacion) +
        rutasDerecho(puertaDeDerecho) { extrasDeDerecho(servicioDeCompras, oferta) { puertaDeDerecho.estado().vigente } } +
        rutasDeCompras(servicioDeCompras, oferta) { pantalla?.actividad } +
        rutasDeCuenta(borradoDeCuenta)
    override val puerta: PuertaDeAnalisis = puertaDeDerecho

    @Volatile
    private var pantalla: PantallaDeArchivos? = null

    override fun alCrearServicios(servicios: Servicios) {
        respaldoDeLaCuenta = servicios.respaldo
        // Precios de Google Play y, si quedó un derecho provisional (el servicio no respondió al comprar), su sincronización. Ninguna de las dos bloquea la apertura.
        servicioDeCompras.cargarProductos()
        servicioDeCompras.sincronizarSiHaceFalta()
    }

    override fun enlazar(pantalla: PantallaDeArchivos) {
        this.pantalla = pantalla
        // Cada vez que se abre la pantalla: si toca, confirmar el derecho con el servicio (reembolsos, revocaciones y contracargos). No bloquea la apertura.
        servicioDeCompras.sincronizarSiHaceFalta()
        respaldoDeLaCuenta?.selector = object : SelectorArchivos {
            override fun guardar(nombreSugerido: String) = pantalla.solicitarGuardar(CODIGO_RESPALDO_GUARDAR, nombreSugerido)
            override fun abrir() = pantalla.solicitarAbrir(CODIGO_RESPALDO_ABRIR)
        }
        exportacion.selector = object : SelectorExportacion {
            override fun guardar(nombreSugerido: String) = pantalla.solicitarGuardar(CODIGO_EXPORTACION_GUARDAR, nombreSugerido)
            override fun abrir() = pantalla.solicitarAbrir(CODIGO_EXPORTACION_ABRIR)
        }
    }

    override fun desenlazar(pantalla: PantallaDeArchivos) {
        if (this.pantalla !== pantalla) return
        this.pantalla = null
        respaldoDeLaCuenta?.selector = null
        exportacion.selector = null
    }

    override fun alResultado(codigo: Int, uri: Uri?): Boolean {
        when (codigo) {
            CODIGO_RESPALDO_GUARDAR -> respaldoDeLaCuenta?.alGuardar(uri)
            CODIGO_RESPALDO_ABRIR -> respaldoDeLaCuenta?.alAbrir(uri)
            CODIGO_EXPORTACION_GUARDAR -> exportacion.alGuardar(uri)
            CODIGO_EXPORTACION_ABRIR -> exportacion.alAbrir(uri)
            else -> return false
        }
        return true
    }

    override fun cerrar() {
        compras.cliente.cerrar()
        pantalla = null
        respaldoDeLaCuenta?.selector = null
        exportacion.selector = null
    }

    companion object {
        const val CODIGO_RESPALDO_GUARDAR = 4101
        const val CODIGO_RESPALDO_ABRIR = 4102
        const val CODIGO_EXPORTACION_GUARDAR = 4103
        const val CODIGO_EXPORTACION_ABRIR = 4104
        const val AVISO_TRAS_BORRAR =
            "Tu cuenta de FinSana se eliminó. Si tenías una renovación anual, se cancela aparte desde Google Play. Tus datos en este teléfono no se tocaron salvo que hayas elegido borrarlos."
    }
}

/**
 * La variante comercial. [transporteHttp] decide el cliente de red: el real en `comercial`; el de depuración puede devolver uno simulado, pero ese
 * gancho solo existe en `comercialDepuracion` (nunca en el APK que se publica).
 */
/** Lo que la comercial necesita para comprar: el cliente de Play (real o falso), la validación de firma y cómo llamar al servicio de derechos. */
class DependenciasDeCompras(
    val cliente: ClienteDeCompras,
    val validador: ValidadorDeFirmaPlay,
    val transporte: () -> com.finsana.app.prueba.TransporteHttp,
    val urlBase: String,
    val claveApi: String,
    val acceso: (renovar: Boolean) -> String?,
)

open class VarianteComercialBase(
    private val transporteHttp: () -> com.finsana.app.prueba.TransporteHttp,
    /** El cliente de compras de cada cuenta (el real en `comercial`; en el gemelo de depuración, uno falso) y su validador de firma. */
    private val clienteDeCompras: (Context) -> ClienteDeCompras,
    private val validador: ValidadorDeFirmaPlay,
) : VarianteDeCuentas {
    override val control: com.finsana.app.api.ControlAcceso get() = com.finsana.app.cuentas.ControlRestrictivoComercial.control

    override fun transporte(): com.finsana.app.prueba.TransporteHttp = transporteHttp()

    override val textos = TextosDeVariante(
        tituloAcceso = "Acceso",
        descripcionAcceso = "Inicia sesión para abrir tus datos de esta cuenta en este dispositivo.",
        barraTecnica = null,
        // Provisional: nunca muestra UID ni correo; los errores reutilizan el texto técnico actual hasta S9.
        mensajeDeAcceso = { resultado, viaGoogle ->
            if (resultado is com.finsana.app.prueba.ResultadoAcceso.Exito) "Sesión iniciada."
            else com.finsana.app.prueba.MensajesPrueba.acceso(resultado, viaGoogle)
        },
    )

    override val capacidades: List<String> = listOf("exportacion", "derechos")

    /** S7: la sesión sobrevive al cierre del proceso con el token de renovación cifrado por el Keystore (la de `prueba` es solo memoria). */
    override fun estrategiaDeSesion(contexto: Context): EstrategiaDeSesion = SesionPersistente(contexto)

    override fun complementos(contexto: Context, cuenta: CuentaId, almacen: Almacen, reloj: Clock, verificar: () -> Unit): ComplementosDeCuenta =
        ComplementosComerciales(
            contexto, cuenta, almacen, reloj, verificar,
            DependenciasDeCompras(
                clienteDeCompras(contexto), validador, { transporte() }, com.finsana.app.BuildConfig.SUPABASE_URL, com.finsana.app.BuildConfig.SUPABASE_PUBLISHABLE_KEY,
                SesionPrueba::accesoParaElServicio,
            ),
        )
}
