package com.finsana.app.cuentas

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.net.Uri
import com.finsana.app.Composicion
import com.finsana.app.Servicios
import com.finsana.app.api.ControlAcceso
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.Formatos
import com.finsana.app.respaldo.EntradaSalidaArchivos
import java.time.Clock
import java.util.UUID

/**
 * Sin restauración en la arquitectura de cuentas (decisión pendiente de diseño aparte): estos servicios no pueden leer ni escribir archivos de
 * respaldo aunque una ruta llegara a invocarse (además, el control restrictivo futuro denegará esas rutas).
 */
object ArchivosRechazados : EntradaSalidaArchivos {
    override fun leer(uri: Uri, maxBytes: Long): ByteArray =
        throw UnsupportedOperationException("El respaldo no está habilitado en la arquitectura de cuentas")

    override fun escribir(uri: Uri, bytes: ByteArray) =
        throw UnsupportedOperationException("El respaldo no está habilitado en la arquitectura de cuentas")
}

/**
 * Los servicios y la base de UNA cuenta abierta. Mientras la apertura vive, [servicios] funciona; al cerrarla, su base se cierra y TODO acceso
 * (por cualquier referencia que alguien haya conservado) falla: el verificador que reciben `Almacen` y las transacciones comprueba la guardia
 * en cada acceso, y el control de acceso de la cuenta deniega todo.
 */
class ServiciosDeCuenta internal constructor(
    val servicios: Servicios,
    private val almacen: Almacen,
    private val guardia: GuardiaDeCuenta,
    /** Estado en memoria de ESTA apertura (B2): se cierra junto con la cuenta y no se comparte con ninguna otra. */
    val estado: EstadoDeApertura,
    /** Lo propio de la variante para esta cuenta (archivos, rutas, puerta del análisis). Se cierra junto con ella. */
    val complementos: ComplementosDeCuenta = ComplementosDeCuenta.NINGUNO,
) : RecursosDeCuenta {
    /** Primero la guardia (nada puede operar ya), después el estado y la base. Debe llamarse desde el hilo de datos (lo comprueba el gestor). */
    override fun cerrar() {
        guardia.cerrar()
        try {
            estado.cerrar()
        } finally {
            try {
                complementos.cerrar()
            } finally {
                almacen.close()
            }
        }
    }
}

/**
 * Construye los servicios de una cuenta sobre SU base (`finsana-<SHA-256 del UID>.db`). No usa `finsana.db`.
 *
 * Etapa 2.1, orden de apertura: (1) [AperturaSegura] mira los archivos, crea y publica la base si es nueva y la valida en SOLO LECTURA
 * (integridad, marca de propiedad, versión) SIN migrar nada; (2) solo entonces se abre `Almacen` —que migra— con un manejador de corrupción que
 * no borra; (3) se vuelve a comprobar la marca por la conexión abierta. Cualquier fallo deja la cuenta sin servicios y los archivos como están.
 *
 * @param control control de acceso BASE de las cuentas (sin valor por omisión: quien lo construye elige); el de cada cuenta lo envuelve para
 * que, cerrada la cuenta, deniegue todo.
 * @param verificarHilo en la app, `EjecutorDatos::exigirHilo`.
 * @param archivos sistema de archivos (las pruebas del emulador inyectan uno que simula fallos).
 */
class FabricaServiciosDeCuenta(
    private val contexto: Context,
    private val reloj: Clock,
    private val bytesFcl: ByteArray,
    private val control: ControlAcceso,
    private val verificarHilo: () -> Unit,
    private val archivos: SistemaDeArchivos = SistemaDeArchivosAndroid,
    private val baseDeCuenta: () -> BaseDeCuenta = { BaseDeCuentaSqlite(creadoEn = { Formatos.instante(reloj.instant()) }) },
    /** Lo propio de la variante para cada cuenta (por omisión, nada: el comportamiento de `prueba`). Recibe la cuenta, su almacén y la comprobación de hilo y guardia. */
    private val complementos: (CuentaId, Almacen, () -> Unit) -> ComplementosDeCuenta = { _, _, _ -> ComplementosDeCuenta.NINGUNO },
) : (CuentaId, GuardiaDeCuenta) -> ServiciosDeCuenta {

    override fun invoke(id: CuentaId, guardia: GuardiaDeCuenta): ServiciosDeCuenta {
        val comprobar: () -> Unit = {
            verificarHilo()
            guardia.exigirAbierta()
        }
        val nombre = id.nombreDeBase()
        val directorio = contexto.getDatabasePath(nombre).parentFile ?: throw IllegalStateException("Sin directorio de bases de datos")
        // 1) Antes de abrir `Almacen` (que migra): archivos, creación segura y validación de solo lectura.
        AperturaSegura(directorio, id, archivos, baseDeCuenta()).asegurar()
        // 2) Abrir con el manejador que no borra: las migraciones corren solo ahora.
        val almacen = Almacen(contexto, nombre, verificarHilo = comprobar, manejadorErrores = ManejadorSinBorrado())
        val estado = EstadoDeApertura.nueva() // uno por apertura: nunca se reutiliza ni se comparte entre cuentas
        var comp: ComplementosDeCuenta = ComplementosDeCuenta.NINGUNO
        try {
            check(almacen.bd.isOpen) { "La base de la cuenta no se abrió" }
            // 3) La marca, de nuevo, por la conexión ya abierta.
            PropiedadCuenta.validar(almacen.bd, id)
            comp = complementos(id, almacen, comprobar)
            val servicios = Servicios(
                almacen, reloj, UUID.randomUUID().toString(), bytesFcl, contexto, comp.archivos, comprobar,
                ControlDeCuenta(control, guardia),
                rutasAdicionales = listOf(rutaPospuesto(estado)) + comp.rutas,
                puertaAnalisis = comp.puerta,
            )
            comp.alCrearServicios(servicios)
            return ServiciosDeCuenta(servicios, almacen, guardia, estado, comp)
        } catch (t: Throwable) {
            estado.cerrar()
            guardia.cerrar()
            runCatching { comp.cerrar() }
            runCatching { almacen.close() }
            throw if (t is SQLiteDatabaseCorruptException) AperturaRechazada(MotivoRechazo.CORRUPTA, t) else t
        }
    }

    companion object {
        /** Lee las reglas difusas de los assets, igual que la composición de la app. */
        fun bytesFcl(contexto: Context): ByteArray = contexto.assets.open(Composicion.RUTA_FCL).use { it.readBytes() }
    }
}
