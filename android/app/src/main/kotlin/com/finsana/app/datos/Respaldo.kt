package com.finsana.app.datos

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.finsana.app.json.Json
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.time.Instant

/**
 * Formato y lógica del respaldo. **El archivo NO está cifrado: contiene todos tus datos financieros en claro.**
 *
 * Archivo = una línea de encabezado JSON, un salto de línea y el cuerpo JSON:
 * `{"formato":"finsana-respaldo","version":1,"esquema":N,"creadoEn":"…","bytesCuerpo":N,"huellaCuerpo":"<sha256 hex>"}\n{cuerpo}`.
 * El cuerpo trae TODAS las filas de TODAS las tablas (con sus identificadores) y los contadores de `AUTOINCREMENT`, de modo que tras
 * restaurar los nuevos registros no reutilizan identificadores ya usados. `esquema` es la versión de la base de la que salió; un
 * respaldo de un esquema anterior se migra al restaurar, y uno de un esquema MÁS NUEVO que la app se rechaza.
 *
 * Tanto la validación como la restauración usan la MISMA función [aplicar]: lo que se valida en una base temporal es exactamente lo
 * que luego se ejecuta, dentro de una sola transacción, sobre la base real.
 */
object Respaldo {

    const val FORMATO = "finsana-respaldo"
    const val VERSION_FORMATO = 1

    /** Tope de tamaño del archivo que se acepta restaurar (datos personales: muy por debajo de esto). */
    const val MAX_BYTES = 32L * 1024 * 1024

    private const val MAX_ENCABEZADO = 4096

    /** Primer esquema en el que existe el respaldo; no hay archivos de esquemas anteriores. */
    const val ESQUEMA_MINIMO = 3

    /**
     * Tablas de datos de cada esquema, en orden de dependencias (los padres antes que los hijos). **Al agregar una migración que cree
     * tablas hay que añadir aquí una entrada con la nueva lista**: así los respaldos de esquemas anteriores siguen siendo válidos y se
     * migran al restaurar.
     */
    private val TABLAS_POR_ESQUEMA: Map<Int, List<String>> = sortedMapOf(
        3 to listOf(
            "usuario", "deuda", "activo", "pasivo", "registro_mensual", "saldo_periodo", "movimiento", "analisis_financiero", "recomendacion",
        ),
        // Esquema 4: añade el perfil financiero (preferencias). Un respaldo de esquema 3 no lo trae: al restaurarlo no queda perfil.
        4 to listOf(
            "usuario", "deuda", "activo", "pasivo", "registro_mensual", "saldo_periodo", "movimiento", "analisis_financiero", "recomendacion",
            "perfil_financiero",
        ),
        // Esquema 5: añade los contadores de la sugerencia de categoría (solo números). Un respaldo anterior no los trae: al restaurarlo quedan en cero.
        5 to listOf(
            "usuario", "deuda", "activo", "pasivo", "registro_mensual", "saldo_periodo", "movimiento", "analisis_financiero", "recomendacion",
            "perfil_financiero", "uso_sugerencia",
        ),
    )

    /** Tablas de un esquema: la entrada más reciente que no sea posterior a él. */
    fun tablasDe(esquema: Int): List<String> {
        require(esquema >= ESQUEMA_MINIMO) { "No hay respaldos de esquemas anteriores al $ESQUEMA_MINIMO" }
        return TABLAS_POR_ESQUEMA.entries.last { it.key <= esquema }.value
    }

    /** Tablas del esquema actual de la app. */
    val TABLAS: List<String> get() = tablasDe(Migraciones.VERSION_ACTUAL)

    /** Filas de cada tabla (columna -> valor: texto, entero o nulo) y contadores de AUTOINCREMENT. */
    class Contenido(val tablas: Map<String, List<Map<String, Any?>>>, val secuencias: Map<String, Long>) {
        fun conteo(tabla: String): Int = tablas[tabla]?.size ?: 0
    }

    class Archivo(val esquema: Int, val creadoEn: Instant, val huella: String, val contenido: Contenido)

    /**
     * El archivo no es un respaldo válido o no se puede restaurar. El mensaje es para la persona usuaria.
     * **Debe ser una `RuntimeException`**: en la política transaccional una excepción comprobada CONFIRMA la transacción, y una
     * restauración a medias sería gravísima; una no comprobada la REVIERTE.
     */
    class RespaldoInvalido(mensaje: String) : RuntimeException(mensaje)

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // ------------------------------------------------------------------------------------------------------ lectura de la base

    /** Lee todo el contenido. Debe llamarse dentro de UNA transacción (de lectura) para que la fotografía sea consistente. */
    fun leer(bd: SQLiteDatabase): Contenido {
        val tablas = LinkedHashMap<String, List<Map<String, Any?>>>()
        for (t in TABLAS) {
            val filas = ArrayList<Map<String, Any?>>()
            bd.rawQuery("SELECT * FROM $t ORDER BY rowid", null).use { c ->
                while (c.moveToNext()) filas += fila(c)
            }
            tablas[t] = filas
        }
        val secuencias = LinkedHashMap<String, Long>()
        bd.rawQuery("SELECT name, seq FROM sqlite_sequence ORDER BY name", null).use { c ->
            while (c.moveToNext()) if (c.getString(0) in TABLAS) secuencias[c.getString(0)] = c.getLong(1)
        }
        return Contenido(tablas, secuencias)
    }

    private fun fila(c: Cursor): Map<String, Any?> {
        val f = LinkedHashMap<String, Any?>()
        for (i in 0 until c.columnCount) {
            f[c.getColumnName(i)] = when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                Cursor.FIELD_TYPE_STRING -> c.getString(i)
                else -> throw IllegalStateException("La columna ${c.getColumnName(i)} contiene un valor que no es texto ni entero")
            }
        }
        return f
    }

    // ------------------------------------------------------------------------------------------------------ serialización

    fun serializar(contenido: Contenido, esquema: Int, creadoEn: Instant): ByteArray {
        val cuerpo = Json.escribir(mapOf("tablas" to contenido.tablas, "secuencias" to contenido.secuencias)).toByteArray(Charsets.UTF_8)
        val encabezado = Json.escribir(
            mapOf(
                "formato" to FORMATO, "version" to VERSION_FORMATO, "esquema" to esquema, "creadoEn" to creadoEn.toString(),
                "bytesCuerpo" to cuerpo.size, "huellaCuerpo" to sha256(cuerpo),
            ),
        ).toByteArray(Charsets.UTF_8)
        return encabezado + byteArrayOf('\n'.code.toByte()) + cuerpo
    }

    /** Interpreta y valida la FORMA del archivo (formato, versión, tamaño, huella y estructura). No toca ninguna base. */
    fun interpretar(bytes: ByteArray, esquemaMaximo: Int = Migraciones.VERSION_ACTUAL): Archivo {
        if (bytes.isEmpty()) throw RespaldoInvalido("El archivo está vacío.")
        if (bytes.size > MAX_BYTES) throw RespaldoInvalido("El archivo es demasiado grande para ser un respaldo de FinSana.")
        val salto = bytes.indexOf('\n'.code.toByte())
        if (salto <= 0 || salto > MAX_ENCABEZADO) throw RespaldoInvalido("El archivo no es un respaldo de FinSana.")
        // Un encabezado que ni siquiera es JSON significa que el archivo no es un respaldo (no un respaldo dañado).
        val encabezado = (try { json(bytes.copyOfRange(0, salto)) } catch (e: RespaldoInvalido) { null } as? Map<*, *>)
            ?: throw RespaldoInvalido("El archivo no es un respaldo de FinSana.")
        if (encabezado["formato"] != FORMATO) throw RespaldoInvalido("El archivo no es un respaldo de FinSana.")
        if (entero(encabezado["version"]) != VERSION_FORMATO.toLong()) {
            throw RespaldoInvalido("El formato del respaldo (versión ${encabezado["version"]}) no es compatible con esta app.")
        }
        val esquema = entero(encabezado["esquema"]) ?: throw RespaldoInvalido("El respaldo no indica la versión de sus datos.")
        if (esquema < ESQUEMA_MINIMO) throw RespaldoInvalido("El respaldo es de una versión de datos (v$esquema) anterior a la primera que admite respaldos (v$ESQUEMA_MINIMO).")
        if (esquema > esquemaMaximo) {
            throw RespaldoInvalido("El respaldo es de una versión más nueva de FinSana (datos v$esquema); esta app solo entiende hasta la v$esquemaMaximo. Actualiza la app.")
        }
        val creadoEn = try {
            Instant.parse(encabezado["creadoEn"] as? String ?: throw RespaldoInvalido("El respaldo no indica cuándo se creó."))
        } catch (e: java.time.format.DateTimeParseException) {
            throw RespaldoInvalido("La fecha de creación del respaldo no es válida.")
        }
        val cuerpo = bytes.copyOfRange(salto + 1, bytes.size)
        if (entero(encabezado["bytesCuerpo"]) != cuerpo.size.toLong()) throw RespaldoInvalido("El respaldo está incompleto o truncado.")
        val huella = sha256(cuerpo)
        if (encabezado["huellaCuerpo"] != huella) throw RespaldoInvalido("El respaldo está dañado o fue modificado: su huella no coincide.")

        val tablasEsquema = tablasDe(esquema.toInt())
        val raiz = (json(cuerpo) as? Map<*, *>) ?: throw RespaldoInvalido("El contenido del respaldo no es válido.")
        val tablasJson = (raiz["tablas"] as? Map<*, *>) ?: throw RespaldoInvalido("El respaldo no contiene tablas.")
        if (tablasJson.keys.toSet() != tablasEsquema.toSet()) throw RespaldoInvalido("El respaldo no tiene exactamente las tablas esperadas.")
        val tablas = LinkedHashMap<String, List<Map<String, Any?>>>()
        for (t in tablasEsquema) {
            val filas = (tablasJson[t] as? List<*>) ?: throw RespaldoInvalido("La tabla $t del respaldo no es válida.")
            tablas[t] = filas.map { f ->
                val m = (f as? Map<*, *>) ?: throw RespaldoInvalido("Una fila de $t no es válida.")
                m.entries.associate { (k, v) ->
                    k as String to when (v) {
                        null, is String -> v
                        is BigDecimal -> entero(v) ?: throw RespaldoInvalido("Un valor numérico de $t no es entero.")
                        else -> throw RespaldoInvalido("Un valor de $t no es texto, entero ni nulo.")
                    }
                }
            }
        }
        val secuenciasJson = (raiz["secuencias"] as? Map<*, *>) ?: throw RespaldoInvalido("El respaldo no contiene los contadores de identificadores.")
        val secuencias = secuenciasJson.entries.associate { (k, v) ->
            if (k !in tablasEsquema) throw RespaldoInvalido("Contador de una tabla desconocida: $k.")
            val n = entero(v) ?: throw RespaldoInvalido("Un contador de identificadores no es entero.")
            if (n < 0) throw RespaldoInvalido("Un contador de identificadores es negativo.")
            k as String to n
        }
        return Archivo(esquema.toInt(), creadoEn, huella, Contenido(tablas, secuencias))
    }

    private fun json(bytes: ByteArray): Any? {
        val texto = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw RespaldoInvalido("El archivo no es texto válido.")
        }
        return try {
            Json.leer(texto)
        } catch (e: Exception) {
            throw RespaldoInvalido("El contenido del respaldo no es JSON válido.")
        }
    }

    private fun entero(v: Any?): Long? = when (v) {
        is BigDecimal -> try { v.longValueExact() } catch (e: ArithmeticException) { null }
        else -> null
    }

    // ------------------------------------------------------------------------------------------------------ aplicar

    /**
     * Reemplaza TODO el contenido de [bd] por [c]. **Debe ejecutarse dentro de una transacción**: si algo falla (columnas que no
     * coinciden, restricción, clave foránea, conteo distinto) lanza y el llamador revierte, dejando la base como estaba.
     */
    fun aplicar(bd: SQLiteDatabase, c: Contenido) {
        check(bd.inTransaction()) { "El respaldo solo se aplica dentro de una transacción" }
        for (t in c.tablas.keys.reversed()) bd.execSQL("DELETE FROM $t")
        bd.execSQL("DELETE FROM sqlite_sequence")
        for (t in c.tablas.keys) {
            val columnas = columnasDe(bd, t)
            val filas = c.tablas.getValue(t)
            if (filas.isEmpty()) continue
            val sql = "INSERT INTO $t (${columnas.joinToString(",")}) VALUES (${columnas.joinToString(",") { "?" }})"
            bd.compileStatement(sql).use { st ->
                for (fila in filas) {
                    if (fila.keys != columnas.toSet()) {
                        throw RespaldoInvalido("Las columnas de una fila de $t no coinciden con las de la base (${fila.keys.sorted()} frente a ${columnas.sorted()}).")
                    }
                    st.clearBindings()
                    columnas.forEachIndexed { i, col ->
                        when (val v = fila.getValue(col)) {
                            null -> st.bindNull(i + 1)
                            is String -> st.bindString(i + 1, v)
                            is Long -> st.bindLong(i + 1, v)
                            else -> throw RespaldoInvalido("Valor no admitido en $t.$col")
                        }
                    }
                    st.executeInsert()
                }
            }
        }
        // Contadores: nunca por debajo de lo que ya tenían (para no reutilizar identificadores borrados).
        for ((t, seq) in c.secuencias) {
            val actual = bd.rawQuery("SELECT seq FROM sqlite_sequence WHERE name = ?", arrayOf(t)).use { if (it.moveToFirst()) it.getLong(0) else null }
            when {
                actual == null -> bd.execSQL("INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)", arrayOf<Any?>(t, seq))
                seq > actual -> bd.execSQL("UPDATE sqlite_sequence SET seq = ? WHERE name = ?", arrayOf<Any?>(seq, t))
            }
        }
        verificarIntegridad(bd, c)
    }

    private fun columnasDe(bd: SQLiteDatabase, tabla: String): List<String> =
        bd.rawQuery("PRAGMA table_info($tabla)", null).use { c -> generateSequence { if (c.moveToNext()) c.getString(1) else null }.toList() }

    /** Claves foráneas e integridad, y que cada tabla tenga exactamente las filas del archivo. */
    private fun verificarIntegridad(bd: SQLiteDatabase, c: Contenido) {
        bd.rawQuery("PRAGMA foreign_key_check", null).use {
            if (it.moveToFirst()) throw RespaldoInvalido("El respaldo tiene filas que apuntan a datos que no existen (tabla ${it.getString(0)}).")
        }
        for (t in c.tablas.keys) {
            val n = bd.rawQuery("SELECT count(*) FROM $t", null).use { it.moveToFirst(); it.getLong(0) }
            if (n != c.conteo(t).toLong()) throw RespaldoInvalido("La tabla $t quedó con $n filas en lugar de ${c.conteo(t)}.")
        }
    }

    // ------------------------------------------------------------------------------------------------------ validación completa

    /**
     * Valida un archivo a fondo SIN tocar la base real: lo carga en una base temporal (con el esquema del archivo, con todas las
     * restricciones y claves foráneas activas), la migra al esquema actual si hace falta y vuelve a leer el contenido ya migrado.
     * Devuelve ese contenido (en el esquema actual) y la huella del archivo. La base temporal se borra siempre.
     */
    fun validar(contexto: Context, bytes: ByteArray, esquemaMaximo: Int = Migraciones.VERSION_ACTUAL): Pair<Archivo, Contenido> {
        val archivo = interpretar(bytes, esquemaMaximo)
        val nombre = "restauracion-temporal.db"
        contexto.deleteDatabase(nombre)
        try {
            var almacen = Almacen(contexto, nombre, archivo.esquema)
            try {
                val bd = almacen.bd
                bd.beginTransaction()
                try {
                    aplicar(bd, archivo.contenido)
                    bd.setTransactionSuccessful()
                } finally {
                    bd.endTransaction()
                }
            } catch (e: RespaldoInvalido) {
                throw e
            } catch (e: android.database.SQLException) {
                throw RespaldoInvalido("El respaldo contiene datos que la base rechaza: ${e.message}")
            } finally {
                almacen.close()
            }
            // Si el respaldo es de un esquema anterior, se abre con el actual: SQLiteOpenHelper ejecuta las migraciones pendientes.
            almacen = Almacen(contexto, nombre, Migraciones.VERSION_ACTUAL)
            try {
                val bd = almacen.bd
                bd.beginTransactionNonExclusive()
                try {
                    val migrado = leer(bd)
                    for (t in archivo.contenido.tablas.keys) {
                        if (migrado.conteo(t) != archivo.contenido.conteo(t)) throw RespaldoInvalido("La migración del respaldo cambió el número de filas de $t.")
                    }
                    bd.rawQuery("PRAGMA integrity_check", null).use {
                        if (!it.moveToFirst() || it.getString(0) != "ok") throw RespaldoInvalido("La base temporal no pasó la verificación de integridad.")
                    }
                    return archivo to migrado
                } finally {
                    bd.endTransaction()
                }
            } finally {
                almacen.close()
            }
        } finally {
            contexto.deleteDatabase(nombre)
        }
    }

    /** Resumen legible de un contenido (conteos): lo que se muestra antes de pedir la confirmación. */
    fun resumen(c: Contenido): Map<String, Any?> = mapOf(
        "activos" to c.conteo("activo"),
        "deudas" to c.conteo("deuda"),
        "pasivos" to c.conteo("pasivo"),
        "movimientos" to c.conteo("movimiento"),
        "periodos" to c.conteo("registro_mensual"),
        "saldosDeclarados" to c.conteo("saldo_periodo"),
        "analisis" to c.conteo("analisis_financiero"),
        "recomendaciones" to c.conteo("recomendacion"),
    )
}
