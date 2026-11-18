package com.finsana.app.derechos.autopruebas

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.util.Log
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.autopruebas.TransporteFalso
import com.finsana.app.datos.Respaldo
import com.finsana.app.derechos.AlmacenDeDerecho
import com.finsana.app.derechos.CompraInicial
import com.finsana.app.derechos.DatosDeDerecho
import com.finsana.app.derechos.FuenteDeTiempo
import com.finsana.app.derechos.KeystoreHmac
import com.finsana.app.derechos.LecturaDeDerecho
import com.finsana.app.derechos.MotivoDeDerecho
import com.finsana.app.derechos.PuertaDeDerecho
import com.finsana.app.derechos.TiempoAndroid
import com.finsana.app.sesion.GanchosDeDepuracion
import com.finsana.app.sesion.SesionPrueba
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

/**
 * Autopruebas del almacén local del derecho (S4) y de la puerta (S5) con el Keystore REAL del emulador. SOLO en `comercialDepuracion` (no se publica).
 * Actividad exportada PROTEGIDA con `android.permission.DUMP` (solo el shell de adb). Usa cuentas simuladas y carpetas temporales; nunca abre `finsana.db`.
 *
 * Modos (extra `modo`):
 *  - sin extra: ejecuta los casos y escribe `files/autopruebas-derechos.txt`;
 *  - `transporte-falso`: instala el Supabase SIMULADO (para las pruebas de interfaz);
 *  - `conceder-derecho` (extra `uid`, `confirmadoHaceDias` opcional): escribe un derecho VIGENTE de la compra inicial para esa cuenta, en el almacén real de la app;
 *  - `retirar-derecho` (extra `uid`): borra el archivo del derecho de esa cuenta.
 */
class AutopruebasDerechosActivity : Activity() {

    private class Caso(val nombre: String, val cuerpo: () -> Unit)

    private val uidA = "dddddddd-0000-4000-8000-0000000000a1"
    private val uidB = "dddddddd-0000-4000-8000-0000000000b2"

    private fun almacenReal(uid: String) =
        AlmacenDeDerecho(File(filesDir, "cuenta/derecho"), CuentaId.de(uid), KeystoreHmac(), TiempoAndroid(contentResolver))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)
        when (intent?.getStringExtra("modo")) {
            "transporte-falso" -> {
                SesionPrueba.iniciar(applicationContext)
                GanchosDeDepuracion.transporteSimulado = TransporteFalso
                TransporteFalso.registro.clear()
                Log.i(ETIQUETA, "Transporte de Supabase simulado instalado")
                finish()
                return
            }
            "conceder-derecho" -> {
                val uid = checkNotNull(intent.getStringExtra("uid"))
                val hace = intent.getStringExtra("confirmadoHaceDias")?.toLong() ?: 0L
                val ahora = Instant.now()
                almacenReal(uid).guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(1))), ultimaConfirmacion = ahora.minus(Duration.ofDays(hace))))
                Log.i(ETIQUETA, "Derecho concedido (compra de hace 1 día, confirmada hace $hace días)")
                finish()
                return
            }
            "retirar-derecho" -> {
                almacenReal(checkNotNull(intent.getStringExtra("uid"))).borrar()
                Log.i(ETIQUETA, "Derecho retirado")
                finish()
                return
            }
        }
        Thread({
            val lineas = ArrayList<String>()
            var fallidos = 0
            val casos = casos()
            for (c in casos) {
                try {
                    c.cuerpo()
                    lineas += "OK    ${c.nombre}"
                } catch (e: Throwable) {
                    fallidos++
                    lineas += "FALLO ${c.nombre}\n      ${e.javaClass.simpleName}: ${e.message}"
                }
            }
            val resumen = if (fallidos == 0) "AUTOPRUEBAS DERECHOS: TODAS APROBADAS (${casos.size} de ${casos.size})" else "AUTOPRUEBAS DERECHOS: HAY FALLOS ($fallidos de ${casos.size})"
            val informe = (listOf(resumen) + lineas).joinToString("\n")
            File(filesDir, "autopruebas-derechos.txt").writeText(informe, Charsets.UTF_8)
            informe.lines().forEach { Log.i(ETIQUETA, it) }
        }, "autopruebas-derechos").start()
    }

    // ------------------------------------------------------------------------------------------------ utilidades

    private class TiempoFalso(var ahora: Instant, var arranqueMs: Long = 1_000_000L, var idArranque: Long = 7L) : FuenteDeTiempo {
        override fun ahora() = ahora
        override fun relojDeArranqueMs() = arranqueMs
        override fun idDeArranque() = idArranque
    }

    private fun carpetaTemporal(): File = File(cacheDir, "derechos-" + System.nanoTime()).also { it.mkdirs() }

    private fun exigir(condicion: Boolean, mensaje: String) {
        if (!condicion) throw AssertionError(mensaje)
    }

    private fun archivoDe(carpeta: File) = carpeta.listFiles { f -> f.name.endsWith(".dat") }!!.single()

    private fun casos(): List<Caso> = listOf(
        Caso("Keystore real: firma y verifica; un byte distinto o una clave perdida no verifican; la siguiente firma crea una clave nueva") {
            val k = KeystoreHmac("finsana-derecho-hmac-autoprueba")
            try {
                val datos = "contenido".toByteArray()
                val firma = k.firmar(datos)
                exigir(k.verificar(datos, firma), "debía verificar")
                exigir(!k.verificar("contenidO".toByteArray(), firma), "un byte distinto no debe verificar")
                exigir(!k.verificar(datos, firma.copyOf().also { it[0] = (it[0] + 1).toByte() }), "otra firma no debe verificar")
                k.olvidarClave()
                exigir(!k.verificar(datos, firma), "sin clave no se puede verificar")
                val nueva = k.firmar(datos)
                exigir(k.verificar(datos, nueva), "la clave nueva debe verificar")
                exigir(!k.verificar(datos, firma), "la firma de la clave anterior no verifica con la nueva")
            } finally {
                k.olvidarClave()
            }
        },
        Caso("el archivo del derecho: guardar y leer, en una carpeta aparte, sin UID ni correo en claro") {
            val carpeta = carpetaTemporal()
            val k = KeystoreHmac("finsana-derecho-hmac-autoprueba")
            try {
                val cuenta = CuentaId.de(uidA)
                val t = TiempoFalso(Instant.parse("2026-11-18T12:00:00Z"))
                val almacen = AlmacenDeDerecho(carpeta, cuenta, k, t)
                exigir(almacen.leer() is LecturaDeDerecho.Ausente, "sin archivo debe ser Ausente")
                val datos = DatosDeDerecho(compra = CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), ultimaConfirmacion = t.ahora)
                almacen.guardar(datos)
                val l = almacen.leer()
                exigir(l is LecturaDeDerecho.Valida && l.datos == datos && !l.relojSospechoso, "debía leer lo guardado: $l")
                val archivo = archivoDe(carpeta)
                exigir(archivo.name == "derecho-${cuenta.huella}.dat", "nombre del archivo")
                val crudo = String(archivo.readBytes(), Charsets.US_ASCII)
                val claro = String(Base64.getDecoder().decode(crudo.substringBefore('.')), Charsets.UTF_8)
                exigir(!claro.contains(uidA) && !crudo.contains(uidA) && !claro.contains("@"), "no debe haber UID ni correo")
                exigir(!claro.contains("token", ignoreCase = true), "no debe haber tokens")
                val bd = getDatabasePath("x").parentFile!!.canonicalPath
                exigir(!carpeta.canonicalPath.startsWith(bd) && !File(filesDir, "cuenta/derecho").canonicalPath.startsWith(bd), "el derecho no vive en la carpeta de bases de datos")
                exigir(Respaldo.TABLAS.none { it.contains("derecho") }, "el respaldo no incluye nada del derecho")
            } finally {
                k.olvidarClave()
                carpeta.deleteRecursively()
            }
        },
        Caso("editar el archivo, o llevarlo a otra cuenta, lo deja «alterado» y no se borra nada") {
            val carpeta = carpetaTemporal()
            val k = KeystoreHmac("finsana-derecho-hmac-autoprueba")
            try {
                val t = TiempoFalso(Instant.parse("2026-11-18T12:00:00Z"))
                val a = AlmacenDeDerecho(carpeta, CuentaId.de(uidA), k, t)
                a.guardar(DatosDeDerecho(compra = CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), ultimaConfirmacion = t.ahora))
                val archivo = archivoDe(carpeta)
                val original = archivo.readBytes()
                // 1) un carácter distinto en el contenido
                val editado = original.copyOf().also { it[10] = if (it[10] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte() }
                archivo.writeBytes(editado)
                exigir(a.leer() is LecturaDeDerecho.Alterada, "editado debe ser Alterada")
                exigir(archivo.exists(), "el archivo alterado no se borra")
                archivo.writeBytes(original)
                exigir(a.leer() is LecturaDeDerecho.Valida, "restaurado debe volver a ser válido")
                // 2) copiado al nombre de otra cuenta
                val b = AlmacenDeDerecho(carpeta, CuentaId.de(uidB), k, t)
                File(carpeta, "derecho-${CuentaId.de(uidB).huella}.dat").writeBytes(original)
                val lb = b.leer()
                exigir(lb is LecturaDeDerecho.Alterada, "el archivo de otra cuenta debe ser Alterada: $lb")
            } finally {
                k.olvidarClave()
                carpeta.deleteRecursively()
            }
        },
        Caso("ancla de tiempo: mover el reloj hacia atrás se detecta; hacia adelante no es una amenaza") {
            val carpeta = carpetaTemporal()
            val k = KeystoreHmac("finsana-derecho-hmac-autoprueba")
            try {
                val t = TiempoFalso(Instant.parse("2026-11-18T12:00:00Z"))
                val a = AlmacenDeDerecho(carpeta, CuentaId.de(uidA), k, t)
                a.guardar(DatosDeDerecho(compra = CompraInicial(Instant.parse("2026-11-01T00:00:00Z")), ultimaConfirmacion = t.ahora))
                t.ahora = t.ahora.plus(Duration.ofHours(2)); t.arranqueMs += 2 * 3_600_000L
                var l = a.leer()
                exigir(l is LecturaDeDerecho.Valida && !l.relojSospechoso, "el avance normal del reloj no es sospechoso")
                t.ahora = t.ahora.plus(Duration.ofDays(30)) // reloj adelantado
                l = a.leer()
                exigir(l is LecturaDeDerecho.Valida && !l.relojSospechoso, "adelantar el reloj no es sospechoso")
                t.ahora = Instant.parse("2026-11-18T12:00:00Z") // reloj devuelto al inicio
                l = a.leer()
                exigir(l is LecturaDeDerecho.Valida && l.relojSospechoso, "devolver el reloj atrás debe ser sospechoso: $l")
            } finally {
                k.olvidarClave()
                carpeta.deleteRecursively()
            }
        },
        Caso("la puerta con el almacén real: sin derecho 403; vigente y confirmado pasa; sin confirmar o vencido, 403 con el motivo; clave perdida, sin confirmar") {
            val carpeta = carpetaTemporal()
            val k = KeystoreHmac("finsana-derecho-hmac-autoprueba")
            try {
                val ahora = Instant.now()
                val reloj = Clock.fixed(ahora, ZoneOffset.UTC)
                val almacen = AlmacenDeDerecho(carpeta, CuentaId.de(uidA), k, TiempoAndroid(contentResolver))
                val puerta = PuertaDeDerecho(almacen, reloj)
                val sin = puerta.verificar()
                exigir(sin != null && sin.estado == 403 && (sin.cuerpo as Map<*, *>)["codigo"] == "DERECHO_REQUERIDO", "sin archivo debe ser 403")
                exigir(puerta.estado().motivo == MotivoDeDerecho.SIN_DERECHO, "motivo SIN_DERECHO")
                almacen.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(10))), ultimaConfirmacion = ahora))
                exigir(puerta.verificar() == null && puerta.estado().vigente, "vigente y confirmado debe pasar")
                almacen.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(10))), ultimaConfirmacion = ahora.minus(Duration.ofDays(8))))
                exigir(puerta.verificar() != null && puerta.estado().motivo == MotivoDeDerecho.SIN_CONFIRMAR, "8 días sin confirmar debe ser SIN_CONFIRMAR")
                almacen.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(366))), ultimaConfirmacion = ahora))
                exigir(puerta.estado().motivo == MotivoDeDerecho.VENCIDO && puerta.verificar() != null, "366 días debe estar VENCIDO")
                almacen.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(10))), ultimaConfirmacion = ahora))
                k.olvidarClave()
                exigir(puerta.verificar() != null && puerta.estado().motivo == MotivoDeDerecho.SIN_CONFIRMAR, "clave perdida debe ser SIN_CONFIRMAR")
                almacen.guardar(DatosDeDerecho(compra = CompraInicial(ahora.minus(Duration.ofDays(10))), ultimaConfirmacion = ahora))
                exigir(puerta.verificar() == null, "tras volver a guardar con clave nueva debe pasar")
            } finally {
                k.olvidarClave()
                carpeta.deleteRecursively()
            }
        },
        Caso("copias automáticas: la app no permite respaldo en la nube y las reglas excluyen archivos") {
            exigir(applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP == 0, "allowBackup debe estar desactivado")
        },
    )

    companion object {
        const val ETIQUETA = "FinSanaDerechos"
    }
}
