package com.finsana.app.cuentas.autopruebas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.finsana.app.Composicion
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.cuentas.AperturaDeCuentaFallida
import com.finsana.app.cuentas.AperturaRechazada
import com.finsana.app.cuentas.MotivoRechazo
import com.finsana.app.cuentas.CuentaCerradaException
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.ArchivosRechazados
import com.finsana.app.cuentas.FabricaServiciosDeCuenta
import com.finsana.app.cuentas.GestorCuentas
import com.finsana.app.cuentas.ServiciosDeCuenta
import com.finsana.app.json.Json
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import java.io.File
import java.math.BigDecimal
import java.security.MessageDigest

/**
 * Autopruebas del emulador de la INFRAESTRUCTURA de cuentas (etapa 2). Solo existen en la variante `prueba`, no se lanzan desde la
 * interfaz y usan UIDs SIMULADOS y datos ficticios: nada de cuentas reales. Cada caso trabaja con dos bases temporales (las de los dos UIDs
 * simulados) que borra al terminar. `finsana.db` no se abre, ni se copia, ni se borra, ni se migra: el ejecutor comprueba su huella antes y
 * después de CADA caso.
 */
/** [fueraDelHilo]: el caso orquesta varios hilos y por eso NO se ejecuta dentro del hilo de datos (los suyos se lo piden al hilo de datos). */
class CasoCuentas(val nombre: String, val fueraDelHilo: Boolean = false, val cuerpo: (Context) -> Unit)

class FalloCuentas(mensaje: String) : AssertionError(mensaje)

internal fun afirmar(c: Boolean, m: () -> String) { if (!c) throw FalloCuentas(m()) }
internal fun <T> igual(esperado: T, obtenido: T, m: String) { if (esperado != obtenido) throw FalloCuentas("$m: esperado <$esperado>, obtenido <$obtenido>") }
internal inline fun <reified E : Throwable> lanza(m: String, bloque: () -> Unit): E {
    try {
        bloque()
    } catch (e: Throwable) {
        if (e is E) return e
        throw FalloCuentas("$m: se esperaba ${E::class.java.simpleName} y salió ${e.javaClass.simpleName}")
    }
    throw FalloCuentas("$m: no lanzó ${E::class.java.simpleName}")
}

/** Los dos UIDs SIMULADOS (UUID canónicos ficticios). */
const val UID_A = "aaaaaaaa-0000-4000-8000-00000000000a"
const val UID_B = "bbbbbbbb-0000-4000-8000-00000000000b"

class HuellaArchivo(val existe: Boolean, val tamano: Long, val modificado: Long, val sha256: String?) {
    override fun equals(other: Any?) = other is HuellaArchivo && existe == other.existe && tamano == other.tamano && modificado == other.modificado && sha256 == other.sha256
    override fun hashCode() = sha256.hashCode()
    override fun toString() = "existe=$existe tamano=$tamano sha256=${sha256?.take(12)}"

    companion object {
        fun de(f: File): HuellaArchivo =
            if (!f.exists()) HuellaArchivo(false, 0, 0, null)
            else HuellaArchivo(true, f.length(), f.lastModified(), MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) })
    }
}

object SuiteCuentas {

    private class Entorno(val contexto: Context) {
        val nombreA = CuentaId.de(UID_A).nombreDeBase()
        val nombreB = CuentaId.de(UID_B).nombreDeBase()
        val gestor = GestorCuentas(
            FabricaServiciosDeCuenta(contexto, Composicion.reloj, FabricaServiciosDeCuenta.bytesFcl(contexto), ControlAbierto, EjecutorDatos::exigirHilo),
            EjecutorDatos::exigirHilo,
        )

        fun limpiar() {
            runCatching { gestor.cerrarActual() }
            borrarPrefijos(contexto, listOf(nombreA, nombreB))
        }

        fun archivo(nombre: String) = contexto.getDatabasePath(nombre)

        /** Cuenta de filas leyendo el ARCHIVO directamente (independiente de los servicios). */
        fun filas(nombre: String, tabla: String): Long {
            val bd = SQLiteDatabase.openDatabase(archivo(nombre).path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                return bd.rawQuery("SELECT count(*) FROM $tabla", null).use { it.moveToFirst(); it.getLong(0) }
            } finally {
                bd.close()
            }
        }

        fun nombres(s: ServiciosDeCuenta) = s.servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }
    }

    private fun activo(nombre: String, valor: String) = DatosActivo(nombre, TipoActivo.LIQUIDO, BigDecimal(valor))
    private fun deuda(nombre: String) = DatosDeuda(nombre, TipoDeuda.TARJETA_CREDITO, BigDecimal("1000.50"), BigDecimal("600"), BigDecimal("36.00"), true)
    private fun peticion(metodo: String, url: String) = Json.escribir(mapOf("id" to "n1", "metodo" to metodo, "url" to url, "cuerpo" to null))

    fun casos(): List<CasoCuentas> = listOf(

        CasoCuentas("el nombre de la base es el SHA-256 COMPLETO del UID (nunca del correo) y distinto de finsana.db") { ctx ->
            val e = Entorno(ctx)
            val esperadoA = "finsana-" + MessageDigest.getInstance("SHA-256").digest(UID_A.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } + ".db"
            igual(esperadoA, e.nombreA, "nombre derivado del UID completo")
            igual(8 + 64 + 3, e.nombreA.length, "hash sin truncar (64 caracteres hexadecimales)")
            afirmar(e.nombreA != e.nombreB, { "dos UID distintos dan el mismo archivo" })
            afirmar(e.nombreA != Composicion.ARCHIVO_BD && e.nombreB != Composicion.ARCHIVO_BD, { "colisión con finsana.db" })
            afirmar(!e.nombreA.contains(UID_A), { "el UID no aparece en claro en el nombre" })
            lanza<IllegalArgumentException>("un correo no es un UID") { CuentaId.de("persona@correo.test") }
        },

        CasoCuentas("los datos de A y B no se cruzan (ni en los servicios ni en los archivos)") { ctx ->
            val e = Entorno(ctx)
            try {
                val a = e.gestor.abrir(UID_A).recursos()
                a.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de A", "111.11"))
                a.servicios.deudaService.crear(UsuarioLocal.ID, deuda("Deuda de A"))
                val b = e.gestor.abrir(UID_B).recursos() // cierra A antes de abrir B
                igual(emptyList<String>(), e.nombres(b), "B empieza sin los datos de A")
                b.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de B", "222.22"))
                igual(listOf("Cuenta de B"), e.nombres(b), "B ve solo lo suyo")
                igual(0, b.servicios.deudaService.listar(UsuarioLocal.ID, null).size, "B no ve la deuda de A")
                val a2 = e.gestor.abrir(UID_A).recursos()
                igual(listOf("Cuenta de A"), e.nombres(a2), "A ve solo lo suyo")
                igual(listOf("Deuda de A"), a2.servicios.deudaService.listar(UsuarioLocal.ID, null).map { it.nombre }, "A conserva su deuda")
                e.gestor.cerrarActual()
                // Y los ARCHIVOS son distintos y cada uno trae lo suyo.
                afirmar(e.archivo(e.nombreA).exists() && e.archivo(e.nombreB).exists(), { "cada cuenta tiene su archivo" })
                igual(1L, e.filas(e.nombreA, "activo"), "archivo de A: activos")
                igual(1L, e.filas(e.nombreB, "activo"), "archivo de B: activos")
                igual(1L, e.filas(e.nombreA, "deuda"), "archivo de A: deudas")
                igual(0L, e.filas(e.nombreB, "deuda"), "archivo de B: deudas")
                igual(1L, e.filas(e.nombreA, "usuario"), "la identidad local (fila 1) se conserva dentro de cada base")
                igual(1L, e.filas(e.nombreB, "usuario"), "la identidad local (fila 1) se conserva dentro de cada base")
            } finally {
                e.limpiar()
            }
        },

        CasoCuentas("cerrar y reabrir A conserva sus propios datos, y B nunca se crea sin abrirse") { ctx ->
            val e = Entorno(ctx)
            try {
                val a = e.gestor.abrir(UID_A).recursos()
                a.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de A", "111.11"))
                a.servicios.activoService.crear(UsuarioLocal.ID, activo("Fondo de A", "50"))
                e.gestor.cerrarActual()
                igual(null, e.gestor.actual(), "tras cerrar no hay cuenta activa")
                e.gestor.cerrarActual() // idempotente
                val reabierta = e.gestor.abrir(UID_A).recursos()
                igual(listOf("Cuenta de A", "Fondo de A"), e.nombres(reabierta).sorted(), "A reabierta conserva sus datos")
                afirmar(!e.archivo(e.nombreB).exists(), { "el archivo de B no debe existir si B nunca se abrió" })
            } finally {
                e.limpiar()
            }
        },

        CasoCuentas("servicios y referencias de una cuenta cerrada no operan ni redirigen operaciones a la siguiente") { ctx ->
            val e = Entorno(ctx)
            try {
                val cuentaA = e.gestor.abrir(UID_A)
                val sA = cuentaA.recursos()
                sA.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de A", "111.11"))
                val sB = e.gestor.abrir(UID_B).recursos() // A se cierra
                sB.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de B", "222.22"))
                afirmar(!cuentaA.estaAbierta, { "la referencia a A debe figurar cerrada" })
                lanza<CuentaCerradaException>("la referencia a la cuenta cerrada") { cuentaA.recursos() }
                // Referencias conservadas a los servicios de A: no leen, no escriben, no pasan a B.
                lanza<CuentaCerradaException>("leer con servicios de A cerrada") { sA.servicios.activoService.listar(UsuarioLocal.ID) }
                lanza<CuentaCerradaException>("escribir con servicios de A cerrada") { sA.servicios.activoService.crear(UsuarioLocal.ID, activo("Intruso", "1")) }
                lanza<CuentaCerradaException>("deudas de A cerrada") { sA.servicios.deudaService.listar(UsuarioLocal.ID, null) }
                // Por el puente (aunque el control BASE sea permisivo): la cuenta cerrada deniega todo.
                for ((metodo, url) in listOf("GET" to "/api/v1/activos", "POST" to "/api/v1/activos", "GET" to "/api/v1/no-existe")) {
                    val sobre = Json.leer(sA.servicios.procesador.procesar(peticion(metodo, url))) as Map<*, *>
                    igual(BigDecimal(401), sobre["estado"], "$metodo $url por el procesador de la cuenta cerrada")
                }
                // Nada se redirigió a B ni se tocó el archivo de A.
                igual(listOf("Cuenta de B"), e.nombres(sB), "B no recibió nada de los intentos con servicios de A")
                e.gestor.cerrarActual()
                igual(1L, e.filas(e.nombreA, "activo"), "el archivo de A no cambió")
                igual(1L, e.filas(e.nombreB, "activo"), "el archivo de B no cambió")
                // Reabrir A NO resucita las referencias viejas.
                val nueva = e.gestor.abrir(UID_A)
                afirmar(nueva !== cuentaA && nueva.estaAbierta && !cuentaA.estaAbierta, { "la reapertura debe ser una referencia nueva" })
                lanza<CuentaCerradaException>("servicios viejos de A tras reabrir A") { sA.servicios.activoService.listar(UsuarioLocal.ID) }
                igual(listOf("Cuenta de A"), e.nombres(nueva.recursos()), "los servicios nuevos de A sí operan")
            } finally {
                e.limpiar()
            }
        },

        CasoCuentas("un fallo al abrir B (base de versión más nueva, con su marca) no deja a B usando los servicios de A") { ctx ->
            val e = Entorno(ctx)
            try {
                // B existe, con su marca, pero con un esquema MÁS NUEVO que la app: se rechaza sin tocarla.
                e.gestor.abrir(UID_B)
                e.gestor.cerrarActual()
                escribirVersion(e.archivo(e.nombreB), 99)
                val cuentaA = e.gestor.abrir(UID_A)
                val sA = cuentaA.recursos()
                sA.servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de A", "111.11"))
                val antes = foto(ctx)
                val fallo = lanza<AperturaDeCuentaFallida>("abrir B con una base de versión más nueva") { e.gestor.abrir(UID_B) }
                igual(MotivoRechazo.VERSION_MAS_NUEVA, (fallo.cause as? AperturaRechazada)?.motivo, "motivo del rechazo")
                igual(null, e.gestor.actual(), "tras el fallo NO hay ninguna cuenta activa")
                afirmar(!cuentaA.estaAbierta, { "A no puede seguir abierta ni reutilizarse tras el intento fallido" })
                lanza<CuentaCerradaException>("servicios de A tras el fallo de B") { sA.servicios.activoService.listar(UsuarioLocal.ID) }
                igual(antes.filterKeys { it.startsWith(e.nombreB) }, foto(ctx).filterKeys { it.startsWith(e.nombreB) }, "los archivos de B no se tocaron (ni borrados ni recreados)")
                igual(1L, e.filas(e.nombreA, "activo"), "el archivo de A no cambió")
                // Quitada la causa, B se abre vacía: jamás heredó datos ni servicios de A.
                borrarPrefijos(ctx, listOf(e.nombreB))
                val b = e.gestor.abrir(UID_B).recursos()
                igual(emptyList<String>(), e.nombres(b), "B abre vacía: no hereda nada de A")
            } finally {
                e.limpiar()
            }
        },

        CasoCuentas("un UID inválido no tiene efectos: la cuenta abierta sigue abierta y no se crean archivos") { ctx ->
            val e = Entorno(ctx)
            try {
                val a = e.gestor.abrir(UID_A)
                a.recursos().servicios.activoService.crear(UsuarioLocal.ID, activo("Cuenta de A", "111.11"))
                for (malo in listOf("persona@correo.test", "", "  ", UID_A.uppercase(), "no-es-uuid", UID_A + "x")) {
                    lanza<IllegalArgumentException>("UID inválido '${malo.length} caracteres'") { e.gestor.abrir(malo) }
                }
                afirmar(e.gestor.actual()?.id == a.id && a.estaAbierta, { "un UID inválido no debe cerrar la cuenta abierta" })
                igual(listOf("Cuenta de A"), e.nombres(a.recursos()), "A sigue operando")
                val propios = ctx.databaseList().filter { it.startsWith("finsana-") && !it.endsWith("-journal") }
                igual(listOf(e.nombreA), propios.filter { it == e.nombreA || it == e.nombreB }, "solo existe el archivo de A")
            } finally {
                e.limpiar()
            }
        },

        CasoCuentas("sin un complemento que los habilite, los servicios de cuentas rechazan los archivos de respaldo") { ctx ->
            val e = Entorno(ctx)
            try {
                e.gestor.abrir(UID_A).recursos()
                lanza<UnsupportedOperationException>("leer un respaldo") { ArchivosRechazados.leer(Uri.parse("mem://x"), 10) }
                lanza<UnsupportedOperationException>("escribir un respaldo") { ArchivosRechazados.escribir(Uri.parse("mem://x"), ByteArray(1)) }
            } finally {
                e.limpiar()
            }
        },
    )
}
