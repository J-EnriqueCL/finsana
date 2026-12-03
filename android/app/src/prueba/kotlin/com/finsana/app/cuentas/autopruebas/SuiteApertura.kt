package com.finsana.app.cuentas.autopruebas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.os.Handler
import android.os.Looper
import com.finsana.app.Composicion
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.cuentas.AperturaDeCuentaFallida
import com.finsana.app.cuentas.AperturaRechazada
import com.finsana.app.cuentas.AperturaSegura
import com.finsana.app.cuentas.AutorizacionDeInicializacion
import com.finsana.app.cuentas.ServiciosDeCuenta
import com.finsana.app.cuentas.BaseDeCuenta
import com.finsana.app.cuentas.BaseDeCuentaSqlite
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.FabricaServiciosDeCuenta
import com.finsana.app.cuentas.GestorCuentas
import com.finsana.app.cuentas.ManejadorSinBorrado
import com.finsana.app.cuentas.MotivoRechazo
import com.finsana.app.cuentas.NombreYaExiste
import com.finsana.app.cuentas.PropiedadCuenta
import com.finsana.app.cuentas.SistemaDeArchivos
import com.finsana.app.cuentas.SistemaDeArchivosAndroid
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.Formatos
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.TipoActivo
import java.io.File
import java.math.BigDecimal
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Autopruebas del emulador de la ETAPA 2.1 (apertura segura) con SQLITE REAL. Solo existen en la variante `prueba`, usan UIDs simulados y
 * nunca abren `finsana.db` (el ejecutor comprueba su huella antes y después de cada caso). Qué se prueba aquí y qué no:
 *  - SQLite real: orden de validación, marca, corrupción, restos, publicación con `O_EXCL` y `link` reales, mediciones del modo de solo lectura.
 *  - Muerte REAL del proceso: NO se prueba aquí (las fronteras se simulan en las pruebas JVM).
 */
object SuiteApertura {

    private val A = CuentaId.de(UID_A)
    private val B = CuentaId.de(UID_B)

    private class Ent(val ctx: Context, uids: List<Int> = emptyList()) {
        val nombreA = A.nombreDeBase()
        val nombreB = B.nombreDeBase()
        val dir = directorioBases(ctx)
        fun archivo(nombre: String) = File(dir, nombre)
        val gestor = gestorCon(ctx)

        /** Prefijos de los archivos que ESTE caso crea: sus identidades y los archivos de apoyo. Es lo único que se limpia; nunca un patrón global. */
        val prefijos: List<String> = listOf(nombreA, nombreB, "finsana-prueba-") + uids.map { cuenta(it).nombreDeBase() }

        fun limpiarPropios() = borrarPrefijos(ctx, prefijos)

        /** Los restos de una ejecución anterior con ESTAS identidades no se limpian: el caso falla y lo dice. */
        fun exigirSinRestosPropios() {
            val restos = archivosConPrefijo(ctx, prefijos)
            if (restos.isNotEmpty()) throw FalloCuentas("hay restos previos de estas identidades de prueba (no se limpian): ${describirRestos(restos)}")
        }

        fun limpiar() {
            runCatching { gestor.cerrarActual() }
            limpiarPropios()
        }

        /** Abre y exige un rechazo tipificado; devuelve el motivo. Comprueba que no queda cuenta activa. */
        fun rechazo(uid: String): MotivoRechazo {
            val f = lanza<AperturaDeCuentaFallida>("abrir una cuenta que debe rechazarse") { gestor.abrir(uid) }
            val causa = f.cause as? AperturaRechazada ?: throw FalloCuentas("la causa no es un rechazo tipificado: ${f.cause}")
            igual(null, gestor.actual(), "tras el rechazo NO hay cuenta activa")
            return causa.motivo
        }

        fun tablas(archivo: File): Set<String> {
            val bd = SQLiteDatabase.openDatabase(archivo.path, null, SQLiteDatabase.OPEN_READONLY)
            try {
                return bd.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null)
                    .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            } finally {
                bd.close()
            }
        }
    }

    private val TABLAS_DEL_ESQUEMA = setOf("usuario", "deuda", "activo", "pasivo", "registro_mensual", "saldo_periodo", "movimiento", "analisis_financiero", "recomendacion", "perfil_financiero", "uso_sugerencia")

    private fun activo(nombre: String) = DatosActivo(nombre, TipoActivo.LIQUIDO, BigDecimal("10.00"))

    private fun basura(n: Int = 8192) = ByteArray(n) { (it % 251).toByte() }

    private fun caso(nombre: String, uids: List<Int> = emptyList(), cuerpo: (Context, Ent) -> Unit) = CasoCuentas(nombre) { ctx ->
        val e = Ent(ctx, uids)
        e.exigirSinRestosPropios()
        try {
            cuerpo(ctx, e)
        } finally {
            e.limpiar()
        }
    }

    // ---------------------------------------------------------------------------------------------- apoyo
    private class Muerte : Error("proceso muerto (simulado)") // Error: ningún catch de Exception la absorbe, como una muerte real

    private fun muere(bloque: () -> Unit) {
        try {
            bloque()
        } catch (m: Muerte) {
            return
        }
        throw FalloCuentas("debía morir (corte inyectado) y no murió")
    }

    private fun uid(n: Int) = "cccccccc-0000-4000-8000-%012d".format(n)

    private fun cuenta(n: Int) = CuentaId.de(uid(n))

    /** Sistema de archivos REAL que anota la reserva y permite ganchos antes y después de ella. */
    private fun archivosObservados(registro: MutableList<String>, antes: ((File) -> Unit)? = null, despues: ((File) -> Unit)? = null): SistemaDeArchivos =
        object : SistemaDeArchivos by SistemaDeArchivosAndroid {
            override fun reservarExclusivo(archivo: File) {
                antes?.invoke(archivo)
                registro += "reservar"
                SistemaDeArchivosAndroid.reservarExclusivo(archivo)
                despues?.invoke(archivo)
            }
        }

    /** SQLite REAL que anota la inicialización y la validación y permite un gancho tras inicializar la marca. */
    private fun baseObservada(registro: MutableList<String>, despuesDeInicializar: (() -> Unit)? = null): BaseDeCuenta {
        val real = BaseDeCuentaSqlite({ "2026-01-01T00:00:00.000000Z" })
        return object : BaseDeCuenta {
            override fun inicializarMarca(archivo: File, id: CuentaId, autorizacion: AutorizacionDeInicializacion) {
                registro += "inicializar"
                real.inicializarMarca(archivo, id, autorizacion)
                despuesDeInicializar?.invoke()
            }
            override fun validarSoloLectura(archivo: File, id: CuentaId) {
                registro += "validar"
                real.validarSoloLectura(archivo, id)
            }
            override fun conexionesAbiertas() = real.conexionesAbiertas()
        }
    }

    private fun gestorCon(ctx: Context, archivos: SistemaDeArchivos = SistemaDeArchivosAndroid, base: BaseDeCuenta? = null): GestorCuentas<ServiciosDeCuenta> {
        val fabricaBase: () -> BaseDeCuenta = { base ?: BaseDeCuentaSqlite({ Formatos.instante(Composicion.reloj.instant()) }) }
        return GestorCuentas(
            FabricaServiciosDeCuenta(ctx, Composicion.reloj, FabricaServiciosDeCuenta.bytesFcl(ctx), ControlAbierto, EjecutorDatos::exigirHilo, archivos, fabricaBase),
            EjecutorDatos::exigirHilo,
        )
    }

    private fun rechazoDe(g: GestorCuentas<ServiciosDeCuenta>, uid: String): MotivoRechazo {
        val f = lanza<AperturaDeCuentaFallida>("abrir una cuenta que debe rechazarse") { g.abrir(uid) }
        val causa = f.cause as? AperturaRechazada ?: throw FalloCuentas("la causa no es un rechazo tipificado: ${f.cause}")
        igual(null, g.actual(), "tras el rechazo NO hay cuenta activa")
        return causa.motivo
    }

    fun casos(): List<CasoCuentas> = listOf(

        // ------------------------------------------------------------------------------------------ cuenta nueva y marca
        caso("[SQLite real] cuenta nueva: onCreate convive con la marca, sin restos y con sus disparadores") { ctx, e ->
            val s = e.gestor.abrir(UID_A).recursos()
            s.servicios.activoService.crear(UsuarioLocal.ID, activo("Caja"))
            e.gestor.cerrarActual()
            val restos = directorioBases(ctx).list().orEmpty().filter { it.startsWith("finsana-") && (".nueva" in it) }
            igual(emptyList<String>(), restos, "no queda ningún temporal")
            val f = e.archivo(e.nombreA)
            igual(A.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "la marca es la huella del UID")
            igual("1", escalarSoloLectura(f, "SELECT count(*) FROM ${PropiedadCuenta.TABLA}"), "una sola fila")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalarSoloLectura(f, "PRAGMA user_version"), "onCreate dejó la versión actual")
            igual(TABLAS_DEL_ESQUEMA + PropiedadCuenta.TABLA, e.tablas(f), "esquema completo MÁS la marca: onCreate no la tocó ni chocó con ella")
            igual("3", escalarSoloLectura(f, "SELECT count(*) FROM sqlite_master WHERE type='trigger' AND name LIKE '${PropiedadCuenta.TABLA}_%'"), "tres disparadores de la marca")
            val rw = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                lanza<SQLiteException>("modificar la marca") { rw.execSQL("UPDATE ${PropiedadCuenta.TABLA} SET huella_uid = '${"0".repeat(64)}'") }
                lanza<SQLiteException>("borrar la marca") { rw.execSQL("DELETE FROM ${PropiedadCuenta.TABLA}") }
                lanza<SQLiteException>("segunda fila (otro id)") { rw.execSQL("INSERT INTO ${PropiedadCuenta.TABLA} VALUES (2, '${"1".repeat(64)}', 'x')") }
                lanza<SQLiteException>("segunda fila (mismo id)") { rw.execSQL("INSERT INTO ${PropiedadCuenta.TABLA} VALUES (1, '${"1".repeat(64)}', 'x')") }
            } finally {
                rw.close()
            }
            igual(A.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "la marca sigue intacta")
            // Reabrir la valida y conserva los datos.
            igual(listOf("Caja"), e.gestor.abrir(UID_A).recursos().servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }, "reabrir A conserva sus datos")
        },

        caso("[SQLite real] la validación previa es de SOLO LECTURA: funciona sobre un archivo sin permiso de escritura") { ctx, e ->
            e.gestor.abrir(UID_A)
            e.gestor.cerrarActual()
            val f = e.archivo(e.nombreA)
            afirmar(f.setReadOnly(), { "no se pudo quitar el permiso de escritura" })
            try {
                // Una apertura de lectura/escritura fallaría con este permiso: si la validación pasa, no abrió en lectura/escritura.
                val rw = runCatching { SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).also { it.close() } }
                afirmar(rw.isFailure, { "con el archivo de solo lectura, una apertura de lectura/escritura debía fallar (el control no sirve)" })
                BaseDeCuentaSqlite({ "x" }).validarSoloLectura(f, A)
            } finally {
                f.setWritable(true)
            }
        },

        // ------------------------------------------------------------------------------------------ orden: la marca antes que las migraciones
        caso("[SQLite real] base de esquema ANTIGUO con la marca de OTRA cuenta: rechazada sin migrar (archivo principal idéntico, versión intacta)") { ctx, e ->
            for ((etiqueta, wal) in listOf("M1 modo DELETE (sin WAL), esquema 3, marca ajena" to false, "M2 cabecera en modo WAL, esquema 3, marca ajena" to true)) {
                e.limpiarPropios()
                fabricarBase(e.archivo(e.nombreB), marcaDe(A) + listOf("CREATE TABLE antiguo (x TEXT)", "INSERT INTO antiguo VALUES ('intacto')"), 3, wal)
                val antes = foto(ctx)
                igual("MARCA_DISTINTA", medirSoloLectura(ctx, etiqueta, e.archivo(e.nombreB), B), "$etiqueta: motivo")
                // Y por el gestor: rechazo tipificado, sin cuenta activa, archivo principal idéntico.
                val principal = antes.getValue(e.nombreB)
                igual(MotivoRechazo.MARCA_DISTINTA, e.rechazo(UID_B), "$etiqueta: rechazo por el gestor")
                igual(principal, HuellaArchivo.de(e.archivo(e.nombreB)), "$etiqueta: el archivo principal no cambió (sin migraciones)")
                igual("3", escalarSoloLectura(e.archivo(e.nombreB), "PRAGMA user_version"), "$etiqueta: la versión de esquema sigue en 3")
                igual("intacto", escalarSoloLectura(e.archivo(e.nombreB), "SELECT x FROM antiguo"), "$etiqueta: los datos siguen ahí")
                afirmar("deuda" !in e.tablas(e.archivo(e.nombreB)), { "$etiqueta: no se creó el esquema nuevo" })
            }
        },

        caso("[SQLite real] base sin marca, con marca incompleta o con dos filas: rechazada sin tocarla y sin adoptarla") { ctx, e ->
            val casos = listOf(
                Triple("ajena sin marca", listOf("CREATE TABLE otra (x TEXT)"), MotivoRechazo.SIN_MARCA),
                Triple("tabla de marca sin filas", listOf("CREATE TABLE ${PropiedadCuenta.TABLA} (id INTEGER, huella_uid TEXT, creado_en TEXT)"), MotivoRechazo.SIN_MARCA),
                Triple(
                    "marca con dos filas",
                    listOf(
                        "CREATE TABLE ${PropiedadCuenta.TABLA} (id INTEGER, huella_uid TEXT, creado_en TEXT)",
                        "INSERT INTO ${PropiedadCuenta.TABLA} VALUES (1, '${A.huella}', 'x')", "INSERT INTO ${PropiedadCuenta.TABLA} VALUES (2, '${A.huella}', 'x')",
                    ),
                    MotivoRechazo.MARCA_DISTINTA,
                ),
            )
            for ((descripcion, sentencias, esperado) in casos) {
                e.limpiarPropios()
                fabricarBase(e.archivo(e.nombreA), sentencias, Migraciones.VERSION_ACTUAL, wal = false)
                val principal = HuellaArchivo.de(e.archivo(e.nombreA))
                igual(esperado, e.rechazo(UID_A), descripcion)
                igual(principal, HuellaArchivo.de(e.archivo(e.nombreA)), "$descripcion: el archivo no se modificó ni se marcó")
            }
            // Un archivo definitivo VACÍO (0 bytes): es una base vacía para SQLite, sin marca.
            e.limpiarPropios()
            e.archivo(e.nombreA).writeBytes(ByteArray(0))
            val antes = foto(ctx)
            igual(MotivoRechazo.SIN_MARCA, e.rechazo(UID_A), "archivo de 0 bytes")
            igual(antes, foto(ctx), "el archivo de 0 bytes se conserva tal cual (sin crear nada)")
        },

        // ------------------------------------------------------------------------------------------ corrupción
        caso("[SQLite real] corrupción: se rechaza, se conserva el archivo y no se borra ni se recrea") { ctx, e ->
            // a) Un archivo que no es una base de datos.
            e.archivo(e.nombreA).writeBytes(basura())
            var antes = foto(ctx)
            igual(MotivoRechazo.CORRUPTA, e.rechazo(UID_A), "archivo que no es una base")
            igual(antes, foto(ctx), "archivo que no es una base: conservado e idéntico")
            // b) Una base válida con páginas dañadas (la primera página queda intacta).
            e.limpiarPropios()
            e.gestor.abrir(UID_B).recursos().servicios.activoService.crear(UsuarioLocal.ID, activo("Caja"))
            e.gestor.cerrarActual()
            val f = e.archivo(e.nombreB)
            val bytes = f.readBytes()
            afirmar(bytes.size > 8192, { "la base debía tener varias páginas (${bytes.size} bytes)" })
            java.util.Arrays.fill(bytes, 4096, bytes.size, 0xFF.toByte())
            f.writeBytes(bytes)
            antes = foto(ctx)
            igual(MotivoRechazo.CORRUPTA, e.rechazo(UID_B), "base con páginas dañadas")
            igual(antes, foto(ctx), "base dañada: conservada e idéntica")
        },

        caso("[SQLite real] Almacen con el manejador sin borrado conserva un archivo corrupto (cableado del cambio compartido)") { ctx, e ->
            val nombre = "finsana-prueba-corrupta.db"
            val f = e.archivo(nombre)
            f.parentFile?.mkdirs()
            f.writeBytes(basura())
            val antes = HuellaArchivo.de(f)
            val m = ManejadorSinBorrado()
            val almacen = Almacen(ctx, nombre, manejadorErrores = m)
            lanza<SQLiteDatabaseCorruptException>("abrir un archivo corrupto con el manejador sin borrado") { almacen.writableDatabase }
            runCatching { almacen.close() }
            igual(antes, HuellaArchivo.de(f), "el archivo corrupto se conserva idéntico")
            MedidasCuentas.nota("MEDIDA manejador sin borrado ante archivo corrupto: avisos recibidos=${m.avisosDeCorrupcion}; archivo conservado=true")
        },

        // ------------------------------------------------------------------------------------------ restos de inicializaciones
        caso("[SQLite real] restos de una inicialización anterior: se rechazan y no se toca nada ni se crea otra base") { ctx, e ->
            val n = e.nombreA
            val escenarios = listOf<Pair<String, (File) -> Unit>>(
                "solo .nueva" to { d -> File(d, "$n.nueva").writeBytes("datos".toByteArray()) },
                "solo .nueva vacío" to { d -> File(d, "$n.nueva").writeBytes(ByteArray(0)) },
                ".nueva-journal huérfano sin principal" to { d -> File(d, "$n.nueva-journal").writeBytes(basura(512)) },
                ".nueva-wal huérfano sin principal" to { d -> File(d, "$n.nueva-wal").writeBytes(basura(512)) },
                "-journal huérfano del definitivo sin principal" to { d -> File(d, "$n-journal").writeBytes(basura(512)) },
                "-wal huérfano del definitivo sin principal" to { d -> File(d, "$n-wal").writeBytes(basura(512)) },
                "-shm huérfano del definitivo sin principal" to { d -> File(d, "$n-shm").writeBytes(basura(512)) },
            )
            for ((descripcion, preparar) in escenarios) {
                e.limpiarPropios()
                preparar(e.dir)
                val antes = foto(ctx)
                igual(MotivoRechazo.INICIALIZACION_INTERRUMPIDA, e.rechazo(UID_A), descripcion)
                igual(antes, foto(ctx), "$descripcion: nada cambió, no se creó ninguna base y no se reutilizaron los nombres")
                afirmar(!e.archivo(n).exists(), { "$descripcion: no debe existir la base definitiva" })
            }
            // .nueva junto a una base válida (corte entre enlazar y quitar).
            e.limpiarPropios()
            e.gestor.abrir(UID_A)
            e.gestor.cerrarActual()
            File(e.dir, "$n.nueva").writeBytes("sobrante".toByteArray())
            val antes = foto(ctx)
            igual(MotivoRechazo.INICIALIZACION_INTERRUMPIDA, e.rechazo(UID_A), ".nueva junto al definitivo")
            igual(antes, foto(ctx), ".nueva junto al definitivo: nada cambió")
            // Los restos de A no bloquean a B.
            e.gestor.abrir(UID_B)
        },

        // ------------------------------------------------------------------------------------------ fallo durante onCreate
        caso("[SQLite real] un fallo durante onCreate no deja servicios activos ni un esquema parcial, y la reapertura tampoco lo expone") { ctx, e ->
            // Base con la marca de B correcta y versión 0, pero con una tabla que choca con la última migración: onCreate falla a mitad.
            fabricarBase(e.archivo(e.nombreB), marcaDe(B) + "CREATE TABLE perfil_financiero (x TEXT)", 0, wal = false)
            val f = e.archivo(e.nombreB)
            for (intento in 1..2) {
                val fallo = lanza<AperturaDeCuentaFallida>("onCreate con una tabla en conflicto (intento $intento)") { e.gestor.abrir(UID_B) }
                afirmar(fallo.cause is SQLiteException, { "la causa debía ser el fallo de SQLite en onCreate (${fallo.cause})" })
                igual(null, e.gestor.actual(), "intento $intento: sin cuenta activa")
                igual("0", escalarSoloLectura(f, "PRAGMA user_version"), "intento $intento: la versión sigue en 0 (onCreate se revirtió)")
                igual(setOf(PropiedadCuenta.TABLA, "perfil_financiero"), e.tablas(f), "intento $intento: ninguna tabla del esquema quedó a medias")
                igual(B.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "intento $intento: la marca sigue intacta")
            }
            // Quitada la causa, la reapertura completa el esquema entero y conserva la marca.
            val bd = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE)
            try { bd.execSQL("DROP TABLE perfil_financiero") } finally { bd.close() }
            val s = e.gestor.abrir(UID_B).recursos()
            igual(emptyList<String>(), s.servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }, "B abre y está vacía")
            e.gestor.cerrarActual()
            igual(TABLAS_DEL_ESQUEMA + PropiedadCuenta.TABLA, e.tablas(f), "esquema completo y marca")
            igual(B.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "marca intacta")
        },

        // ------------------------------------------------------------------------------------------ cuenta nueva con el sistema de archivos REAL (O_EXCL)
        caso("[SQLite real, sin sustitutos] cuenta nueva: reserva O_EXCL del nombre definitivo, marca, esquema y reapertura completos", uids = listOf(1)) { ctx, e ->
            val c = cuenta(1)
            val reg = Collections.synchronizedList(ArrayList<String>())
            val base = baseObservada(reg)
            val g = gestorCon(ctx, archivosObservados(reg), base)
            val s = g.abrir(c.uid).recursos()
            igual(listOf("reservar", "inicializar", "validar"), reg.toList(), "orden de los pasos")
            igual(0, base.conexionesAbiertas(), "conexiones abiertas tras abrir")
            s.servicios.activoService.crear(UsuarioLocal.ID, activo("Caja"))
            g.cerrarActual()
            val f = e.archivo(c.nombreDeBase())
            val propios = archivosConPrefijo(ctx, listOf(c.nombreDeBase())).map { it.name }
            afirmar(propios.contains(c.nombreDeBase()) && propios.none { ".nueva" in it }, { "debe existir el archivo definitivo y ningún temporal: ${describirRestos(archivosConPrefijo(ctx, listOf(c.nombreDeBase())))}" })
            MedidasCuentas.nota("MEDIDA cuenta nueva real, archivos de la cuenta tras cerrarla: ${describirRestos(archivosConPrefijo(ctx, listOf(c.nombreDeBase())))}; modo de journal de la base ya creada por Almacen: ${escalarSoloLectura(f, "PRAGMA journal_mode")}")
            igual(c.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "marca")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalarSoloLectura(f, "PRAGMA user_version"), "versión tras onCreate")
            igual(TABLAS_DEL_ESQUEMA + PropiedadCuenta.TABLA, e.tablas(f), "esquema completo más la marca")
            igual("3", escalarSoloLectura(f, "SELECT count(*) FROM sqlite_master WHERE type='trigger' AND name LIKE '${PropiedadCuenta.TABLA}_%'"), "disparadores")
            reg.clear()
            val otra = g.abrir(c.uid).recursos() // reapertura: solo validación, ni reserva ni inicialización
            igual(listOf("validar"), reg.toList(), "la reapertura no reserva ni inicializa")
            igual(listOf("Caja"), otra.servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }, "los datos sobreviven a la reapertura")
        },

        caso("[SQLite real] destino preexistente vacío, ajeno, corrupto o válido: nunca se inicializa por la creación exclusiva") { ctx, e ->
            val escenarios = listOf<Triple<String, (File) -> Unit, String>>(
                Triple("vacío", { f -> f.writeBytes(ByteArray(0)) }, "SIN_MARCA"),
                Triple("ajeno (base SQLite sin marca)", { f -> fabricarBase(f, listOf("CREATE TABLE otra (x TEXT)"), Migraciones.VERSION_ACTUAL, wal = false) }, "SIN_MARCA"),
                Triple("corrupto", { f -> f.writeBytes(basura()) }, "CORRUPTA"),
                Triple("válido (con su marca)", { f -> fabricarBase(f, marcaDe(A), 0, wal = false) }, "ABRE"),
            )
            for ((descripcion, preparar, esperado) in escenarios) {
                e.limpiarPropios()
                val reg = Collections.synchronizedList(ArrayList<String>())
                val g = gestorCon(ctx, archivosObservados(reg), baseObservada(reg))
                val f = e.archivo(e.nombreA)
                preparar(f)
                val antes = HuellaArchivo.de(f)
                if (esperado == "ABRE") {
                    g.abrir(UID_A)
                    g.cerrarActual()
                } else {
                    igual(esperado, rechazoDe(g, UID_A).name, "$descripcion: motivo")
                    igual(antes, HuellaArchivo.de(f), "$descripcion: el archivo no se tocó")
                }
                afirmar("reservar" !in reg && "inicializar" !in reg, { "$descripcion: no debe reservar ni inicializar (registro $reg)" })
            }
        },

        caso("[SQLite real] EEXIST al reservar: se reevalúa UNA vez, sin truncar, escribir ni inicializar") { ctx, e ->
            val escenarios = listOf<Triple<String, (File) -> Unit, String>>(
                Triple("aparece vacío", { f -> f.writeBytes(ByteArray(0)) }, "SIN_MARCA"),
                Triple("aparece corrupto", { f -> f.writeBytes(basura()) }, "CORRUPTA"),
                Triple("aparece con restos heredados (.nueva)", { f -> f.writeBytes(ByteArray(0)); File(f.path + ".nueva").writeBytes("heredado".toByteArray()) }, "INICIALIZACION_INTERRUMPIDA"),
                Triple("aparece válido", { f -> fabricarBase(f, marcaDe(A), 0, wal = false) }, "ABRE"),
            )
            for ((descripcion, plantar, esperado) in escenarios) {
                e.limpiarPropios()
                val reg = Collections.synchronizedList(ArrayList<String>())
                val f = e.archivo(e.nombreA)
                val archivos = archivosObservados(reg, antes = { if (it.name == e.nombreA) plantar(it) })
                val g = gestorCon(ctx, archivos, baseObservada(reg))
                if (esperado == "ABRE") {
                    g.abrir(UID_A)
                    g.cerrarActual()
                } else {
                    igual(esperado, rechazoDe(g, UID_A).name, "$descripcion: motivo")
                    when (esperado) {
                        "SIN_MARCA" -> igual(0L, f.length(), "$descripcion: sigue vacío (no se truncó ni se escribió)")
                        "CORRUPTA" -> afirmar(f.readBytes().contentEquals(basura()), { "$descripcion: el contenido cambió" })
                        else -> { igual(0L, f.length(), "$descripcion: el archivo sigue vacío"); igual("heredado", File(f.path + ".nueva").readText(), "$descripcion: el resto heredado quedó intacto") }
                    }
                }
                igual(1, reg.count { it == "reservar" }, "$descripcion: una sola reserva, sin reintentos")
                afirmar("inicializar" !in reg, { "$descripcion: no debe inicializar (registro $reg)" })
            }
        },

        caso("[SQLite real] dos solicitudes concurrentes de una cuenta nueva: una sola inicialización, sin sobrescritura", uids = listOf(4)) { ctx, e ->
            val d = cuenta(4)
            val reg = Collections.synchronizedList(ArrayList<String>())
            val base = baseObservada(reg, despuesDeInicializar = { Thread.sleep(150) }) // la segunda espera dentro del cerrojo
            val pool = Executors.newFixedThreadPool(2)
            val listos = CountDownLatch(2)
            val fin = CountDownLatch(2)
            val resultados = java.util.concurrent.ConcurrentLinkedQueue<String>()
            repeat(2) {
                pool.execute {
                    listos.countDown(); listos.await()
                    resultados += try { AperturaSegura(e.dir, d, archivosObservados(reg), base).asegurar(); "OK" } catch (t: Throwable) { t.toString() }
                    fin.countDown()
                }
            }
            afirmar(fin.await(30, TimeUnit.SECONDS), { "las solicitudes no terminaron" })
            pool.shutdown()
            igual(listOf("OK", "OK"), resultados.toList(), "ambas terminan bien (la segunda valida lo ya inicializado)")
            igual(1, reg.count { it == "inicializar" }, "una sola inicialización")
            igual(1, reg.count { it == "reservar" }, "una sola reserva")
            igual(d.huella, escalarSoloLectura(e.archivo(d.nombreDeBase()), "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "la base es válida")
            igual(listOf(d.nombreDeBase()), archivosConPrefijo(ctx, listOf(d.nombreDeBase())).map { it.name }, "sin restos")

            // Si el primero muere tras reservar, el segundo ve el archivo vacío: lo rechaza y NO lo inicializa.
            e.limpiarPropios()
            val reg2 = Collections.synchronizedList(ArrayList<String>())
            val primera = java.util.concurrent.atomic.AtomicBoolean(true)
            val archivosFallo = archivosObservados(reg2, despues = { if (primera.getAndSet(false)) { Thread.sleep(150); throw Muerte() } })
            val pool2 = Executors.newFixedThreadPool(2)
            val listos2 = CountDownLatch(2)
            val fin2 = CountDownLatch(2)
            val resultados2 = java.util.concurrent.ConcurrentLinkedQueue<String>()
            repeat(2) {
                pool2.execute {
                    listos2.countDown(); listos2.await()
                    resultados2 += try { AperturaSegura(e.dir, d, archivosFallo, baseObservada(reg2)).asegurar(); "OK" } catch (t: Throwable) { if (t is AperturaRechazada) t.motivo.name else t.javaClass.simpleName }
                    fin2.countDown()
                }
            }
            afirmar(fin2.await(30, TimeUnit.SECONDS), { "las solicitudes no terminaron (con muerte)" })
            pool2.shutdown()
            igual(listOf("Muerte", "SIN_MARCA"), resultados2.sorted(), "una muere tras reservar y la otra rechaza el archivo vacío")
            igual(0, reg2.count { it == "inicializar" }, "nadie inicializó")
            igual(0L, e.archivo(d.nombreDeBase()).length(), "el archivo quedó vacío y conservado")
            // Y por el gestor, sin servicios asociados a la inicialización incompleta.
            val g = gestorCon(ctx)
            igual("SIN_MARCA", rechazoDe(g, d.uid).name, "el gestor rechaza el archivo vacío")
        },

        // ------------------------------------------------------------------------------------------ interrupciones
        caso("[SQLite real, corte inyectado] tras reservar: queda vacío y la siguiente apertura lo rechaza como SIN_MARCA", uids = listOf(51)) { ctx, e ->
            val c = cuenta(51)
            val f = e.archivo(c.nombreDeBase())
            val reg = Collections.synchronizedList(ArrayList<String>())
            muere { gestorCon(ctx, archivosObservados(reg, despues = { throw Muerte() })).abrir(c.uid) }
            igual(listOf("reservar"), reg.toList(), "solo llegó a reservar")
            igual(0L, f.length(), "el archivo reservado quedó vacío")
            val antes = HuellaArchivo.de(f)
            val reg2 = Collections.synchronizedList(ArrayList<String>())
            igual("SIN_MARCA", rechazoDe(gestorCon(ctx, archivosObservados(reg2), baseObservada(reg2)), c.uid).name, "siguiente apertura")
            igual(antes, HuellaArchivo.de(f), "se conserva idéntico (no se adopta ni se marca a posteriori)")
            afirmar("inicializar" !in reg2 && "reservar" !in reg2, { "la siguiente apertura no debe reservar ni inicializar ($reg2)" })
        },

        caso("[SQLite real, estado de corte COPIADO, no muerte real] durante la transacción de la marca: SIN_MARCA o RECUPERACION_REQUERIDA y se conserva", uids = listOf(52, 53)) { ctx, e ->
            val c = cuenta(52)
            val copia = cuenta(53)
            val f = e.archivo(c.nombreDeBase())
            var detalle = ""
            val hook = {
                val j = File(f.path + "-journal")
                detalle = "principal=${f.length()} bytes, journal=${if (j.exists()) j.length().toString() + " bytes" else "ausente"}"
                f.copyTo(e.archivo(copia.nombreDeBase()), overwrite = true)
                if (j.exists()) j.copyTo(File(e.archivo(copia.nombreDeBase()).path + "-journal"), overwrite = true)
                throw Muerte()
            }
            val base = BaseDeCuentaSqlite({ "2026-01-01T00:00:00.000000Z" }, alAntesDeConfirmar = hook)
            muere { gestorCon(ctx, SistemaDeArchivosAndroid, base).abrir(c.uid) }
            MedidasCuentas.nota("MEDIDA corte dentro de la transacción de la marca, estado copiado: $detalle")
            // La transacción se revirtió en el proceso vivo: el original queda vacío y se rechaza.
            val antesOriginal = foto(ctx).filterKeys { it.startsWith(c.nombreDeBase()) }
            val motivoOriginal = rechazoDe(gestorCon(ctx), c.uid).name
            afirmar(motivoOriginal in setOf("SIN_MARCA", "RECUPERACION_REQUERIDA"), { "motivo inesperado del original: $motivoOriginal" })
            igual(antesOriginal, foto(ctx).filterKeys { it.startsWith(c.nombreDeBase()) }, "el original se conserva")
            // La copia es el «estado de corte»: se rechaza y se conserva.
            val antesCopia = foto(ctx).filterKeys { it.startsWith(copia.nombreDeBase()) }
            val motivoCopia = rechazoDe(gestorCon(ctx), copia.uid).name
            MedidasCuentas.nota("MEDIDA corte dentro de la transacción: original -> $motivoOriginal; copia del estado de corte -> $motivoCopia")
            afirmar(motivoCopia in setOf("SIN_MARCA", "RECUPERACION_REQUERIDA"), { "motivo inesperado de la copia: $motivoCopia" })
            val despuesCopia = foto(ctx).filterKeys { it.startsWith(copia.nombreDeBase()) }
            igual(antesCopia[copia.nombreDeBase()], despuesCopia[copia.nombreDeBase()], "el principal de la copia se conserva idéntico")
        },

        caso("[SQLite real, corte inyectado] tras confirmar la marca: la siguiente apertura continúa hacia Almacen y completa el esquema", uids = listOf(54)) { ctx, e ->
            val c = cuenta(54)
            val f = e.archivo(c.nombreDeBase())
            val reg = Collections.synchronizedList(ArrayList<String>())
            muere { gestorCon(ctx, archivosObservados(reg), baseObservada(reg, despuesDeInicializar = { throw Muerte() })).abrir(c.uid) }
            igual(c.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "la marca quedó confirmada")
            igual("0", escalarSoloLectura(f, "PRAGMA user_version"), "user_version sigue en 0")
            igual(setOf(PropiedadCuenta.TABLA), e.tablas(f), "todavía sin esquema")
            val reg2 = Collections.synchronizedList(ArrayList<String>())
            val s = gestorCon(ctx, archivosObservados(reg2), baseObservada(reg2)).abrir(c.uid).recursos()
            igual(listOf("validar"), reg2.toList(), "la siguiente apertura solo valida (ni reserva ni inicializa)")
            igual(emptyList<String>(), s.servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }, "abre y está vacía")
            igual(c.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "la marca sigue igual")
        },

        caso("[SQLite real] onCreate fallido en una cuenta recién creada: SQLite revierte, sin servicios ni esquema parcial, y la reapertura no lo expone", uids = listOf(55)) { ctx, e ->
            val c = cuenta(55)
            val f = e.archivo(c.nombreDeBase())
            // Tras inicializar la marca (flujo real), una tabla que choca con la última migración hace fallar onCreate a mitad.
            val conflicto = {
                val bd = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE or BaseDeCuentaSqlite.DESACTIVAR_WAL_DE_COMPATIBILIDAD)
                try {
                    bd.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() } // sin -journal persistente: el gancho no deja auxiliares
                    bd.execSQL("CREATE TABLE perfil_financiero (x TEXT)")
                } finally { bd.close() }
            }
            val g = gestorCon(ctx, SistemaDeArchivosAndroid, baseObservada(ArrayList(), despuesDeInicializar = conflicto))
            val fallo = lanza<AperturaDeCuentaFallida>("onCreate con una tabla en conflicto") { g.abrir(c.uid) }
            afirmar(fallo.cause is SQLiteException, { "la causa debía ser el fallo de SQLite en onCreate (${fallo.cause})" })
            igual(null, g.actual(), "sin cuenta activa ni servicios")
            for (intento in 1..2) {
                igual("0", escalarSoloLectura(f, "PRAGMA user_version"), "intento $intento: la versión sigue en 0 (onCreate revertido)")
                igual(setOf(PropiedadCuenta.TABLA, "perfil_financiero"), e.tablas(f), "intento $intento: ninguna tabla del esquema quedó a medias")
                igual(c.huella, escalarSoloLectura(f, "SELECT huella_uid FROM ${PropiedadCuenta.TABLA}"), "intento $intento: marca intacta")
                if (intento == 1) {
                    val g2 = gestorCon(ctx)
                    lanza<AperturaDeCuentaFallida>("reapertura con la causa presente") { g2.abrir(c.uid) }
                    igual(null, g2.actual(), "la reapertura tampoco deja servicios")
                }
            }
            val bd = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE)
            try { bd.execSQL("DROP TABLE perfil_financiero") } finally { bd.close() }
            val s = gestorCon(ctx).abrir(c.uid).recursos()
            igual(emptyList<String>(), s.servicios.activoService.listar(UsuarioLocal.ID).map { it.nombre }, "quitada la causa, abre")
            igual(TABLAS_DEL_ESQUEMA + PropiedadCuenta.TABLA, e.tablas(f), "esquema completo")
        },

        // ------------------------------------------------------------------------------------------ restos heredados
        caso("[SQLite real] los .nueva y auxiliares heredados siguen intactos al crear otra cuenta y bloquean solo a la suya", uids = listOf(61, 62)) { ctx, e ->
            val nueva = cuenta(61)
            val heredada = cuenta(62)
            val temporal = File(e.dir, heredada.nombreDeBase() + ".nueva")
            val auxiliar = File(e.dir, heredada.nombreDeBase() + ".nueva-wal")
            temporal.writeBytes("heredado".toByteArray())
            auxiliar.writeBytes(basura(300))
            val h1 = HuellaArchivo.de(temporal)
            val h2 = HuellaArchivo.de(auxiliar)
            val g = gestorCon(ctx)
            g.abrir(nueva.uid) // una cuenta distinta se crea sin problema
            g.cerrarActual()
            igual(h1, HuellaArchivo.de(temporal), ".nueva heredado intacto tras crear otra cuenta")
            igual(h2, HuellaArchivo.de(auxiliar), "auxiliar heredado intacto tras crear otra cuenta")
            igual("INICIALIZACION_INTERRUMPIDA", rechazoDe(gestorCon(ctx), heredada.uid).name, "la cuenta con restos sigue bloqueada")
            igual(h1, HuellaArchivo.de(temporal), ".nueva heredado intacto tras el rechazo")
            igual(h2, HuellaArchivo.de(auxiliar), "auxiliar heredado intacto tras el rechazo")
            afirmar(!e.archivo(heredada.nombreDeBase()).exists(), { "no debe existir la base definitiva de la cuenta bloqueada" })
        },

        caso("[SQLite real] O_EXCL real: una segunda reserva del mismo nombre no trunca ni escribe") { ctx, e ->
            val a = File(e.dir, "finsana-prueba-reserva.bin")
            SistemaDeArchivosAndroid.reservarExclusivo(a)
            igual(0L, a.length(), "la reserva crea el archivo vacío")
            a.writeBytes("contenido".toByteArray())
            lanza<NombreYaExiste>("segunda reserva del mismo nombre") { SistemaDeArchivosAndroid.reservarExclusivo(a) }
            igual("contenido", String(a.readBytes()), "la reserva fallida no truncó ni escribió")
        },

        caso("[SQLite real] la validación no puede ejecutarse en el hilo principal") { ctx, e ->
            val hecho = CountDownLatch(1)
            var error: Throwable? = null
            Handler(Looper.getMainLooper()).post {
                error = try { BaseDeCuentaSqlite({ "x" }).validarSoloLectura(e.archivo(e.nombreA), A); null } catch (t: Throwable) { t }
                hecho.countDown()
            }
            afirmar(hecho.await(10, TimeUnit.SECONDS), { "el hilo principal no respondió" })
            afirmar(error is IllegalStateException, { "debía rechazar el hilo principal (salió $error)" })
            afirmar(!e.archivo(e.nombreA).exists(), { "no debía crear nada" })
        },

        // ------------------------------------------------------------------------------------------ mediciones de solo lectura con auxiliares
        caso("[SQLite real] MEDICIÓN: WAL con -wal/-shm sobrantes (estado copiado en vivo)") { ctx, e ->
            val origen = File(e.dir, "finsana-prueba-origen.db")
            val bd = SQLiteDatabase.openDatabase(origen.path, null, SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.OPEN_READWRITE)
            try {
                bd.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
                bd.rawQuery("PRAGMA wal_autocheckpoint=0", null).use { it.moveToFirst() }
                bd.beginTransaction()
                try { marcaDe(A).forEach { bd.execSQL(it) }; bd.setTransactionSuccessful() } finally { bd.endTransaction() }
                bd.execSQL("PRAGMA user_version = 0")
                val destino = e.archivo(e.nombreA)
                for (sfx in listOf("", "-wal", "-shm")) {
                    val o = File(origen.path + sfx)
                    if (o.exists()) o.copyTo(File(destino.path + sfx), overwrite = true)
                }
                MedidasCuentas.nota("MEDIDA WAL sobrante: archivos copiados en vivo = ${listOf("", "-wal", "-shm").filter { File(origen.path + it).exists() }.map { "base$it" }}")
            } finally {
                bd.close()
            }
            File(e.dir, "finsana-prueba-origen.db").delete()
            val resultado = medirSoloLectura(ctx, "M3 WAL con -wal/-shm sobrantes (la marca solo está en el -wal)", e.archivo(e.nombreA), A)
            afirmar(resultado == "VALIDA" || resultado == MotivoRechazo.RECUPERACION_REQUERIDA.name, { "resultado inesperado: $resultado" })
        },

        caso("[SQLite real] MEDICIÓN: journal activo (transacción cortada con el journal ya sincronizado)") { ctx, e ->
            val origen = File(e.dir, "finsana-prueba-origen2.db")
            val bd = SQLiteDatabase.openDatabase(origen.path, null, SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.OPEN_READWRITE or BaseDeCuentaSqlite.DESACTIVAR_WAL_DE_COMPATIBILIDAD)
            var fabricado = false
            try {
                bd.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
                bd.beginTransaction()
                try { marcaDe(A).forEach { bd.execSQL(it) }; bd.execSQL("CREATE TABLE t (x BLOB)"); bd.setTransactionSuccessful() } finally { bd.endTransaction() }
                bd.execSQL("PRAGMA cache_size = 5")
                bd.beginTransaction()
                for (i in 1..600) bd.execSQL("INSERT INTO t VALUES (randomblob(2000))")
                val j = File(origen.path + "-journal")
                fabricado = j.exists() && j.length() > 0
                if (fabricado) {
                    origen.copyTo(e.archivo(e.nombreA), overwrite = true)
                    j.copyTo(File(e.archivo(e.nombreA).path + "-journal"), overwrite = true)
                }
            } finally {
                bd.endTransaction() // revierte la transacción del original (no de la copia)
                bd.close()
            }
            File(e.dir, "finsana-prueba-origen2.db").delete()
            if (!fabricado) {
                MedidasCuentas.nota("MEDIDA M4 journal activo: NO DEMOSTRADO (no se consiguió fabricar un -journal con contenido)")
            } else {
                val resultado = medirSoloLectura(ctx, "M4 journal activo (copia de base y journal en mitad de una transacción)", e.archivo(e.nombreA), A)
                MedidasCuentas.nota("MEDIDA M4 journal activo: resultado de la validación en solo lectura = $resultado")
                if (resultado == MotivoRechazo.RECUPERACION_REQUERIDA.name) {
                    val principal = HuellaArchivo.de(e.archivo(e.nombreA))
                    val journal = HuellaArchivo.de(File(e.archivo(e.nombreA).path + "-journal"))
                    igual(MotivoRechazo.RECUPERACION_REQUERIDA, e.rechazo(UID_A), "el gestor rechaza con RECUPERACION_REQUERIDA")
                    igual(principal, HuellaArchivo.de(e.archivo(e.nombreA)), "la base principal se conserva idéntica")
                    igual(journal, HuellaArchivo.de(File(e.archivo(e.nombreA).path + "-journal")), "el journal se conserva idéntico")
                }
            }
        },

        // ------------------------------------------------------------------------------------------ respaldo (prueba aislada, sin habilitar la restauración)
        caso("[SQLite real] el formato de respaldo no incluye la marca y aplicar un contenido sobre una base de cuenta no la cambia (prueba aislada)") { ctx, e ->
            e.gestor.abrir(UID_A).recursos().servicios.activoService.crear(UsuarioLocal.ID, activo("Caja"))
            e.gestor.cerrarActual()
            for (esquema in 3..Migraciones.VERSION_ACTUAL) {
                afirmar(PropiedadCuenta.TABLA !in Respaldo.tablasDe(esquema), { "el respaldo del esquema $esquema incluye la marca" })
            }
            val f = e.archivo(e.nombreA)
            val bd = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE)
            try {
                val marcaAntes = bd.rawQuery("SELECT id, huella_uid, creado_en FROM ${PropiedadCuenta.TABLA}", null).use { c -> generateSequence { if (c.moveToNext()) listOf(c.getString(0), c.getString(1), c.getString(2)) else null }.toList() }
                val contenido = Respaldo.leer(bd)
                afirmar(PropiedadCuenta.TABLA !in contenido.tablas.keys, { "Respaldo.leer no debe incluir la marca" })
                bd.beginTransaction()
                try { Respaldo.aplicar(bd, contenido); bd.setTransactionSuccessful() } finally { bd.endTransaction() }
                val marcaDespues = bd.rawQuery("SELECT id, huella_uid, creado_en FROM ${PropiedadCuenta.TABLA}", null).use { c -> generateSequence { if (c.moveToNext()) listOf(c.getString(0), c.getString(1), c.getString(2)) else null }.toList() }
                igual(marcaAntes, marcaDespues, "la marca tras aplicar un contenido")
            } finally {
                bd.close()
            }
        },
    )
}
