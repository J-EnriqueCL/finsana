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

    private fun instanteOpcional(columna: String) = "CHECK ($columna IS NULL OR (typeof($columna) = 'text' AND length($columna) = 27))"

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

    private val CATEGORIAS_INGRESO = "('SALARIO','NEGOCIO','OTROS_INGRESOS')"
    private val CATEGORIAS_GASTO = "('VIVIENDA','ALIMENTACION','TRANSPORTE','SERVICIOS','SALUD','EDUCACION','ENTRETENIMIENTO','OTROS_GASTOS')"

    /** Fecha ISO `YYYY-MM-DD` con forma válida (el calendario lo valida el dominio, que usa `LocalDate`). */
    private fun fecha(columna: String) =
        "CHECK (typeof($columna) = 'text' AND length($columna) = 10 AND $columna GLOB '[0-9][0-9][0-9][0-9]-[0-1][0-9]-[0-3][0-9]')"

    /**
     * Versión 2: periodos, saldos declarados y movimientos.
     *
     * - `registro_mensual` es la cabecera del periodo (`periodo` = primer día del mes); sin fila equivale a ABIERTO. La cabecera se crea con
     *   `INSERT OR IGNORE` + lectura (sin bloqueos de fila: ver nota de la cabecera de este archivo).
     * - `saldo_periodo`: la restricción "reserva <= líquidos" y "líquidos + inversiones <= totales" NO está en la base (comparar texto no
     *   es comparar números y no se usa coma flotante); la aplica el dominio (`PosicionPatrimonial`) antes de guardar.
     * - `movimiento`: la combinación tipo/categoría/deuda se exige en la base igual que en PostgreSQL; el pago de deuda lleva clave
     *   foránea compuesta `(deuda_id, usuario_id)` (defensa adicional, no sustituye la autorización).
     */
    private val V2 = listOf(
        """
        CREATE TABLE registro_mensual (
            id             INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id     INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            periodo        TEXT NOT NULL CHECK (typeof(periodo) = 'text' AND length(periodo) = 10 AND periodo GLOB '[0-9][0-9][0-9][0-9]-[0-1][0-9]-01'),
            estado         TEXT NOT NULL CHECK (estado IN ('ABIERTO','CERRADO')),
            cerrado_en     TEXT ${instanteOpcional("cerrado_en")},
            creado_en      TEXT NOT NULL ${instante("creado_en")},
            actualizado_en TEXT NOT NULL ${instante("actualizado_en")},
            UNIQUE (usuario_id, periodo),
            CHECK ((estado = 'CERRADO') = (cerrado_en IS NOT NULL))
        )
        """,
        """
        CREATE TABLE saldo_periodo (
            registro_id             INTEGER PRIMARY KEY REFERENCES registro_mensual (id) ON DELETE CASCADE,
            fecha_saldo             TEXT NOT NULL ${fecha("fecha_saldo")},
            capturado_en            TEXT NOT NULL ${instante("capturado_en")},
            procedencia             TEXT NOT NULL CHECK (procedencia IN ('DECLARADO_USUARIO','CONFIRMADO_USUARIO')),
            requiere_reconfirmacion INTEGER NOT NULL CHECK (requiere_reconfirmacion IN (0, 1)),
            activos_totales         TEXT NOT NULL ${importe("activos_totales")},
            activos_liquidos        TEXT NOT NULL ${importe("activos_liquidos")},
            inversiones             TEXT NOT NULL ${importe("inversiones")},
            reserva_emergencia      TEXT NOT NULL ${importe("reserva_emergencia")},
            saldo_deudas            TEXT NOT NULL ${importe("saldo_deudas")},
            pasivos_registrados     TEXT NOT NULL ${importe("pasivos_registrados")},
            cuotas_previstas        TEXT NOT NULL ${importe("cuotas_previstas")},
            gasto_esencial_estimado TEXT ${importeOpcional("gasto_esencial_estimado")}
        )
        """,
        """
        CREATE TABLE movimiento (
            id             INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id     INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            tipo           TEXT NOT NULL CHECK (tipo IN ('INGRESO','GASTO','PAGO_DEUDA')),
            categoria      TEXT,
            deuda_id       INTEGER,
            monto          TEXT NOT NULL ${importe("monto")} CHECK (monto GLOB '*[1-9]*'),
            fecha          TEXT NOT NULL ${fecha("fecha")},
            concepto       TEXT CHECK (concepto IS NULL OR (length(trim(concepto)) > 0 AND length(concepto) <= 200)),
            creado_en      TEXT NOT NULL ${instante("creado_en")},
            actualizado_en TEXT NOT NULL ${instante("actualizado_en")},
            FOREIGN KEY (deuda_id, usuario_id) REFERENCES deuda (id, usuario_id),
            CHECK (
                (tipo = 'INGRESO' AND deuda_id IS NULL AND categoria IS NOT NULL AND categoria IN $CATEGORIAS_INGRESO)
                OR (tipo = 'GASTO' AND deuda_id IS NULL AND categoria IS NOT NULL AND categoria IN $CATEGORIAS_GASTO)
                OR (tipo = 'PAGO_DEUDA' AND categoria IS NULL AND deuda_id IS NOT NULL)
            )
        )
        """,
        "CREATE INDEX ix_movimiento_usuario_fecha ON movimiento (usuario_id, fecha DESC, id DESC)",
        "CREATE INDEX ix_movimiento_deuda ON movimiento (deuda_id) WHERE deuda_id IS NOT NULL",
    )

    /** Migraciones en orden: el índice 0 lleva de la base vacía a la versión 1. */
    private val TODAS: List<List<String>> = listOf(V1, V2)

    val VERSION_ACTUAL: Int = TODAS.size

    /** Sentencias que llevan de la versión [desde] (exclusive) a la [hasta] (inclusive). */
    fun sentencias(desde: Int, hasta: Int): List<String> {
        require(desde in 0 until hasta && hasta <= VERSION_ACTUAL) { "Migración imposible: de $desde a $hasta (máxima $VERSION_ACTUAL)" }
        return (desde until hasta).flatMap { TODAS[it] }.map { it.trimIndent().trim() }
    }
}
