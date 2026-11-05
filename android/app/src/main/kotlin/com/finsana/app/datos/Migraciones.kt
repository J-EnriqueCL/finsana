package com.finsana.app.datos

/**
 * Migraciones del almacenamiento local. Cada versión es una lista ordenada de sentencias; la versión efectiva se guarda en
 * `PRAGMA user_version` y `SQLiteOpenHelper` ejecuta cada migración DENTRO de una transacción (si falla una sentencia, no queda
 * a medias). **Regla: nunca se edita una migración ya publicada; los cambios son una versión nueva.**
 *
 * Diferencias deliberadas con PostgreSQL (el esquema es el mismo en espíritu, no una traducción literal):
 * - no hay `NUMERIC`: dinero y ratios son TEXTO decimal exacto. La base exige que el texto sea un decimal bien formado (solo
 *   dígitos y un punto, sin signo ni notación científica). Que nunca se enlace un `double` lo garantiza el código (los repositorios
 *   solo enlazan cadenas) y las pruebas: la afinidad TEXT de SQLite convertiría un número a texto antes del CHECK, así que la
 *   base por sí sola no distingue un `REAL`;
 * - no hay bloqueos por fila ni `FOR UPDATE`: la exclusión la dan el hilo único de datos y las transacciones inmediatas;
 * - las claves foráneas se activan explícitamente en cada conexión (en SQLite vienen apagadas por defecto).
 */
object Migraciones {

    /** Importe como texto decimal plano no negativo: solo dígitos y a lo sumo un punto. */
    private fun importe(columna: String) =
        "CHECK (typeof($columna) = 'text' AND $columna GLOB '[0-9]*' AND $columna NOT GLOB '*[^0-9.]*' AND $columna NOT GLOB '*.*.*')"

    private fun importeOpcional(columna: String) =
        "CHECK ($columna IS NULL OR (typeof($columna) = 'text' AND $columna GLOB '[0-9]*' AND $columna NOT GLOB '*[^0-9.]*' AND $columna NOT GLOB '*.*.*'))"

    private const val INSTANTE = "CHECK (typeof(%s) = 'text' AND length(%s) = 27)"

    private fun instante(columna: String) = INSTANTE.format(columna, columna)

    private val TIPOS_DEUDA = "('TARJETA_CREDITO','PRESTAMO_PERSONAL','HIPOTECARIA','VEHICULAR','EDUCATIVA','OTRA')"
    private val TIPOS_ACTIVO = "('LIQUIDO','INVERSION','INMUEBLE','VEHICULO','OTRO')"

    /** Versión 1: usuario local, deudas, activos y pasivos. */
    private val V1 = listOf(
        """
        CREATE TABLE usuario (
            id        INTEGER PRIMARY KEY,
            email     TEXT NOT NULL,
            nombre    TEXT NOT NULL CHECK (length(trim(nombre)) > 0),
            creado_en TEXT NOT NULL
        )
        """,
        """
        CREATE TABLE deuda (
            id                 INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id         INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            nombre             TEXT NOT NULL CHECK (length(trim(nombre)) > 0 AND length(nombre) <= 120),
            tipo               TEXT NOT NULL CHECK (tipo IN $TIPOS_DEUDA),
            saldo_actual       TEXT NOT NULL ${importe("saldo_actual")},
            pago_mensual       TEXT NOT NULL ${importe("pago_mensual")},
            tasa_interes_anual TEXT ${importeOpcional("tasa_interes_anual")},
            activa             INTEGER NOT NULL CHECK (activa IN (0, 1)),
            creado_en          TEXT NOT NULL ${instante("creado_en")},
            actualizado_en     TEXT NOT NULL ${instante("actualizado_en")},
            UNIQUE (id, usuario_id)
        )
        """,
        "CREATE INDEX ix_deuda_usuario ON deuda (usuario_id, nombre, id)",
        """
        CREATE TABLE activo (
            id                    INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id            INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            nombre                TEXT NOT NULL CHECK (length(trim(nombre)) > 0 AND length(nombre) <= 120),
            tipo                  TEXT NOT NULL CHECK (tipo IN $TIPOS_ACTIVO),
            valor                 TEXT NOT NULL ${importe("valor")},
            es_reserva_emergencia INTEGER NOT NULL CHECK (es_reserva_emergencia IN (0, 1)),
            creado_en             TEXT NOT NULL ${instante("creado_en")},
            actualizado_en        TEXT NOT NULL ${instante("actualizado_en")},
            CHECK (es_reserva_emergencia = 0 OR tipo = 'LIQUIDO')
        )
        """,
        "CREATE INDEX ix_activo_usuario ON activo (usuario_id, nombre, id)",
        """
        CREATE TABLE pasivo (
            id             INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id     INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            nombre         TEXT NOT NULL CHECK (length(trim(nombre)) > 0 AND length(nombre) <= 120),
            monto          TEXT NOT NULL ${importe("monto")},
            creado_en      TEXT NOT NULL ${instante("creado_en")},
            actualizado_en TEXT NOT NULL ${instante("actualizado_en")}
        )
        """,
        "CREATE INDEX ix_pasivo_usuario ON pasivo (usuario_id, nombre, id)",
        // El único usuario de la app. Su identidad (id 1) es la que usan las rutas (UsuarioLocal).
        "INSERT INTO usuario (id, email, nombre, creado_en) VALUES (1, 'yo@este-telefono.local', 'Yo', datetime('now'))",
    )

    /** Migraciones en orden: el índice 0 lleva de la base vacía a la versión 1. */
    private val TODAS: List<List<String>> = listOf(V1)

    val VERSION_ACTUAL: Int = TODAS.size

    /** Sentencias que llevan de la versión [desde] (exclusive) a la [hasta] (inclusive). */
    fun sentencias(desde: Int, hasta: Int): List<String> {
        require(desde in 0 until hasta && hasta <= VERSION_ACTUAL) { "Migración imposible: de $desde a $hasta (máxima $VERSION_ACTUAL)" }
        return (desde until hasta).flatMap { TODAS[it] }.map { it.trimIndent().trim() }
    }
}
