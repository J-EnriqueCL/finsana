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

    /** Decimal con signo opcional (excedente, patrimonio y ratios pueden ser negativos): `-?[0-9]+(.[0-9]+)?`. */
    private fun conSigno(columna: String) =
        "CHECK (typeof($columna) = 'text' AND ($columna GLOB '[0-9]*' OR $columna GLOB '-[0-9]*') AND $columna NOT GLOB '*[^0-9.-]*' " +
            "AND $columna NOT GLOB '*.*.*' AND $columna NOT GLOB '?*-*')"

    private fun conSignoOpcional(columna: String) =
        "CHECK ($columna IS NULL OR (typeof($columna) = 'text' AND ($columna GLOB '[0-9]*' OR $columna GLOB '-[0-9]*') AND $columna NOT GLOB '*[^0-9.-]*' " +
            "AND $columna NOT GLOB '*.*.*' AND $columna NOT GLOB '?*-*'))"

    /**
     * Versión 3: análisis financiero (fotografía inmutable) y sus recomendaciones, con la forma FINAL que el backend alcanza tras su V6
     * (la app nace después, no hay datos que evolucionar).
     *
     * - Los importes que pueden ser negativos (`excedente`, `patrimonio`, indicadores) usan decimal con signo; los puntajes originales
     *   llevan 6 decimales. La traza de reglas y la evidencia de cada recomendación son JSON en texto.
     * - **Inmutabilidad en la base:** un disparador impide cualquier `UPDATE` de un análisis o de sus recomendaciones. Un nuevo cálculo
     *   crea otra fila; borrar solo ocurre por cascada al borrar el usuario.
     * - `fecha_saldo` debe ser el último día del mes analizado (`date(periodo, '+1 month', '-1 day')`).
     * - NO están en la base (comparar texto no es comparar números): las igualdades aritméticas de la fotografía (egresos = consumo + pagos,
     *   excedente, patrimonio, recortes) y el rango 0–100 de los puntajes; los garantizan el dominio y las pruebas.
     */
    private val V3 = listOf(
        """
        CREATE TABLE analisis_financiero (
            id                            INTEGER PRIMARY KEY AUTOINCREMENT,
            usuario_id                    INTEGER NOT NULL REFERENCES usuario (id) ON DELETE CASCADE,
            periodo                       TEXT NOT NULL CHECK (typeof(periodo) = 'text' AND length(periodo) = 10 AND periodo GLOB '[0-9][0-9][0-9][0-9]-[0-1][0-9]-01'),
            creado_en                     TEXT NOT NULL ${instante("creado_en")},
            version_modelo                TEXT NOT NULL CHECK (length(version_modelo) BETWEEN 1 AND 120),
            huella_modelo                 TEXT NOT NULL CHECK (length(huella_modelo) = 64 AND huella_modelo NOT GLOB '*[^0-9a-f]*'),
            periodo_cerrado_en            TEXT NOT NULL ${instante("periodo_cerrado_en")},
            fecha_saldo                   TEXT NOT NULL ${fecha("fecha_saldo")},
            saldo_capturado_en            TEXT NOT NULL ${instante("saldo_capturado_en")},
            saldo_procedencia             TEXT NOT NULL CHECK (saldo_procedencia IN ('DECLARADO_USUARIO','CONFIRMADO_USUARIO')),
            ingresos_netos                TEXT NOT NULL ${importe("ingresos_netos")},
            gastos_consumo                TEXT NOT NULL ${importe("gastos_consumo")},
            pagos_deuda_reales            TEXT NOT NULL ${importe("pagos_deuda_reales")},
            egresos_totales               TEXT NOT NULL ${importe("egresos_totales")},
            excedente                     TEXT NOT NULL ${conSigno("excedente")},
            activos_totales               TEXT NOT NULL ${importe("activos_totales")},
            activos_liquidos              TEXT NOT NULL ${importe("activos_liquidos")},
            inversiones                   TEXT NOT NULL ${importe("inversiones")},
            reserva_emergencia            TEXT NOT NULL ${importe("reserva_emergencia")},
            saldo_deudas                  TEXT NOT NULL ${importe("saldo_deudas")},
            pasivos_registrados           TEXT NOT NULL ${importe("pasivos_registrados")},
            pasivos_totales               TEXT NOT NULL ${importe("pasivos_totales")},
            patrimonio                    TEXT NOT NULL ${conSigno("patrimonio")},
            cuotas_previstas              TEXT NOT NULL ${importe("cuotas_previstas")},
            gasto_esencial_mensual        TEXT NOT NULL ${importe("gasto_esencial_mensual")},
            gasto_referencia_mensual      TEXT NOT NULL ${importe("gasto_referencia_mensual")},
            metodo_gasto_referencia       TEXT NOT NULL CHECK (metodo_gasto_referencia IN ('PROMEDIO_TRES_MESES_CERRADOS','ESTIMADO_USUARIO')),
            meses_historial               TEXT,
            tasa_excedente                TEXT NOT NULL ${conSigno("tasa_excedente")},
            carga_deuda                   TEXT NOT NULL ${conSigno("carga_deuda")},
            cobertura_emergencia          TEXT NOT NULL ${conSigno("cobertura_emergencia")},
            deuda_activos                 TEXT ${conSignoOpcional("deuda_activos")},
            deuda_activos_motivo          TEXT,
            tasa_excedente_evaluada       TEXT NOT NULL ${importe("tasa_excedente_evaluada")},
            carga_deuda_evaluada          TEXT NOT NULL ${importe("carga_deuda_evaluada")},
            cobertura_emergencia_evaluada TEXT NOT NULL ${importe("cobertura_emergencia_evaluada")},
            salud_puntaje                 TEXT NOT NULL ${importe("salud_puntaje")},
            salud_puntaje_original        TEXT NOT NULL ${importe("salud_puntaje_original")},
            salud_nivel                   TEXT NOT NULL CHECK (salud_nivel IN ('CRITICA','BAJA','MEDIA','BUENA','EXCELENTE')),
            riesgo_puntaje                TEXT NOT NULL ${importe("riesgo_puntaje")},
            riesgo_puntaje_original       TEXT NOT NULL ${importe("riesgo_puntaje_original")},
            riesgo_nivel                  TEXT NOT NULL CHECK (riesgo_nivel IN ('BAJO','MEDIO','ALTO')),
            traza_inferencia              TEXT,
            CHECK ((metodo_gasto_referencia = 'PROMEDIO_TRES_MESES_CERRADOS') = (meses_historial IS NOT NULL)),
            CHECK ((deuda_activos IS NULL) = (deuda_activos_motivo IS NOT NULL)),
            CHECK (fecha_saldo = date(periodo, '+1 month', '-1 day'))
        )
        """,
        "CREATE INDEX ix_analisis_periodo_lista ON analisis_financiero (usuario_id, periodo, creado_en DESC, id DESC)",
        """
        CREATE TRIGGER analisis_inmutable BEFORE UPDATE ON analisis_financiero
        BEGIN SELECT RAISE(ABORT, 'un analisis es una fotografia inmutable: no se modifica'); END
        """,
        """
        CREATE TABLE recomendacion (
            id          INTEGER PRIMARY KEY AUTOINCREMENT,
            analisis_id INTEGER NOT NULL REFERENCES analisis_financiero (id) ON DELETE CASCADE,
            codigo      TEXT NOT NULL CHECK (codigo IN ('EXCEDENTE_NEGATIVO','CARGA_DEUDA_ELEVADA','COBERTURA_INSUFICIENTE','EXCEDENTE_BAJO',
                                                        'PATRIMONIO_NEGATIVO','REFERENCIA_ESTIMADA','REVISAR_OBJETIVOS','MANTENER_PLAN')),
            tipo        TEXT NOT NULL CHECK (tipo IN ('ALERTA','ACCION','INFORMATIVA')),
            categoria   TEXT NOT NULL CHECK (categoria IN ('FLUJO_DE_CAJA','REDUCIR_DEUDA','FONDO_EMERGENCIA','MEJORAR_EXCEDENTE',
                                                           'REVISAR_OBJETIVOS','MANTENER_PLAN','CALIDAD_DE_DATOS','PATRIMONIO')),
            prioridad   INTEGER NOT NULL CHECK (prioridad >= 1),
            titulo      TEXT NOT NULL CHECK (length(titulo) BETWEEN 1 AND 150),
            explicacion TEXT NOT NULL,
            evidencia   TEXT NOT NULL,
            creado_en   TEXT NOT NULL ${instante("creado_en")},
            UNIQUE (analisis_id, codigo),
            UNIQUE (analisis_id, prioridad)
        )
        """,
        """
        CREATE TRIGGER recomendacion_inmutable BEFORE UPDATE ON recomendacion
        BEGIN SELECT RAISE(ABORT, 'una recomendacion es parte de la fotografia inmutable: no se modifica'); END
        """,
    )

    /**
     * Versión 4: perfil financiero (solo aditiva; no toca ninguna tabla existente).
     *
     * - Una fila por usuario (`usuario_id` es la clave). **Sin fila = comportamiento actual de la app**; nunca se crea sola.
     * - El perfil no cambia fórmulas, resultados ni recomendaciones: solo qué se muestra y en qué orden.
     * - Las reglas (gastos siempre activo; análisis requiere deudas y reserva) las aplica el núcleo; aquí quedan también como defensa.
     */
    private val V4 = listOf(
        """
        CREATE TABLE perfil_financiero (
            usuario_id      INTEGER PRIMARY KEY REFERENCES usuario (id) ON DELETE CASCADE,
            enfoque         TEXT NOT NULL CHECK (enfoque IN ('CONTROL_GASTOS','DEUDAS','RESERVA','AHORRO','COMPLETO')),
            vista           TEXT NOT NULL CHECK (vista IN ('SENCILLA','DETALLADA')),
            explicacion     TEXT NOT NULL CHECK (explicacion IN ('UNA_ACCION','VARIAS_OPCIONES','SOLO_ALERTAS')),
            mod_gastos      INTEGER NOT NULL CHECK (typeof(mod_gastos) = 'integer' AND mod_gastos = 1),
            mod_deudas      INTEGER NOT NULL CHECK (typeof(mod_deudas) = 'integer' AND mod_deudas IN (0, 1)),
            mod_reserva     INTEGER NOT NULL CHECK (typeof(mod_reserva) = 'integer' AND mod_reserva IN (0, 1)),
            mod_inversiones INTEGER NOT NULL CHECK (typeof(mod_inversiones) = 'integer' AND mod_inversiones IN (0, 1)),
            mod_analisis    INTEGER NOT NULL CHECK (typeof(mod_analisis) = 'integer' AND mod_analisis IN (0, 1)),
            creado_en       TEXT NOT NULL ${instante("creado_en")},
            actualizado_en  TEXT NOT NULL ${instante("actualizado_en")},
            CHECK (mod_analisis = 0 OR (mod_deudas = 1 AND mod_reserva = 1))
        )
        """,
    )

    /**
     * Versión 5: contadores de uso de la sugerencia de categoría (alcance D, `docs/propuesta-alcance-d.md`, P3 A; solo aditiva).
     *
     * - **Solo números**: ni conceptos, ni categorías, ni fechas. Una fila por usuario; sin fila = todo en cero.
     * - La tabla existe en todas las variantes (el esquema es común), pero solo `prueba` tiene rutas que escriben en ella.
     */
    private val V5 = listOf(
        """
        CREATE TABLE uso_sugerencia (
            usuario_id   INTEGER PRIMARY KEY REFERENCES usuario (id) ON DELETE CASCADE,
            con_concepto INTEGER NOT NULL CHECK (typeof(con_concepto) = 'integer' AND con_concepto >= 0),
            mostradas    INTEGER NOT NULL CHECK (typeof(mostradas) = 'integer' AND mostradas >= 0),
            aceptadas    INTEGER NOT NULL CHECK (typeof(aceptadas) = 'integer' AND aceptadas >= 0),
            CHECK (aceptadas <= mostradas AND mostradas <= con_concepto)
        )
        """,
    )

    /** Migraciones en orden: el índice 0 lleva de la base vacía a la versión 1. */
    private val TODAS: List<List<String>> = listOf(V1, V2, V3, V4, V5)

    val VERSION_ACTUAL: Int = TODAS.size

    /** Sentencias que llevan de la versión [desde] (exclusive) a la [hasta] (inclusive). */
    fun sentencias(desde: Int, hasta: Int): List<String> {
        require(desde in 0 until hasta && hasta <= VERSION_ACTUAL) { "Migración imposible: de $desde a $hasta (máxima $VERSION_ACTUAL)" }
        return (desde until hasta).flatMap { TODAS[it] }.map { it.trimIndent().trim() }
    }
}
