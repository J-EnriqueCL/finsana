package com.finsana.app.cuentas

import java.io.File

/**
 * Permiso de UN solo uso para inicializar la marca de un archivo. Solo lo entrega [AperturaSegura] tras una reserva `O_CREAT|O_EXCL` EXITOSA
 * de esta misma ejecución: nunca se deduce de que un archivo esté vacío, no tenga marca o parezca recién creado, y no se guarda ni se reutiliza.
 */
class AutorizacionDeInicializacion private constructor(private val archivo: File, private val id: CuentaId) {
    private var usada = false

    /** Consume la autorización: solo vale para ESE archivo y ESA cuenta, y una vez. */
    @Synchronized
    fun consumir(para: File, cuenta: CuentaId) {
        check(!usada) { "La autorización de inicialización ya se usó" }
        check(para == archivo && cuenta == id) { "La autorización no corresponde a este archivo" }
        usada = true
    }

    companion object {
        /** Solo debe llamarse justo después de una reserva exclusiva exitosa (lo hace [AperturaSegura]). */
        internal fun trasReservaExclusiva(archivo: File, id: CuentaId) = AutorizacionDeInicializacion(archivo, id)
    }
}

/** Lo que la apertura segura necesita de SQLite. En la app es [BaseDeCuentaSqlite]; las pruebas JVM usan una simulada. */
interface BaseDeCuenta {
    /**
     * Inicializa la marca en el archivo YA reservado (vacío): `journal_mode=DELETE` comprobado, marca y disparadores en una transacción,
     * `user_version = 0`, `quick_check` y CIERRE de toda conexión. Exige (y consume) la [autorizacion].
     */
    fun inicializarMarca(archivo: File, id: CuentaId, autorizacion: AutorizacionDeInicializacion)

    /** Abre SOLO LECTURA (sin migrar, sin crear, sin pasar nunca a lectura/escritura), comprueba integridad, marca y versión, y CIERRA la conexión. */
    fun validarSoloLectura(archivo: File, id: CuentaId)

    /** Conexiones abiertas ahora por este objeto. Debe ser 0 al terminar cada operación. */
    fun conexionesAbiertas(): Int
}

/**
 * ETAPA 2.1: lo que ocurre ANTES de abrir `Almacen` (que es quien migra) para la base de una cuenta. Todo bajo un cerrojo de proceso.
 *
 *  1. Restos de una inicialización anterior (temporal heredado o auxiliares huérfanos, con o sin archivo principal) → se rechaza con
 *     [MotivoRechazo.INICIALIZACION_INTERRUMPIDA] y NO se toca nada.
 *  2. Cuenta realmente nueva (no hay ningún archivo): se reserva el archivo DEFINITIVO con `O_CREAT|O_EXCL`. Si ya existe (`EEXIST`) no se
 *     trunca ni se escribe: se reclasifica UNA vez y se sigue la ruta de archivo existente o se rechaza (sin bucles ni reintentos).
 *  3. Solo si ESTA ejecución consiguió la reserva exclusiva, recibe una [AutorizacionDeInicializacion] y se inicializa la marca.
 *  4. Siempre, con el archivo definitivo en disco: validación en SOLO LECTURA (`quick_check`, marca, versión) SIN migrar. Si SQLite exigiera
 *     recuperación con escritura, se rechaza con [MotivoRechazo.RECUPERACION_REQUERIDA] y no se pasa a lectura/escritura.
 *
 * Garantía (cambio aceptado): una interrupción puede dejar el archivo definitivo vacío, incompleto o sin marca; la siguiente apertura lo
 * conserva y lo rechaza (no se adopta, no se marca a posteriori, no se reinicia). Si la marca quedó confirmada y la validación pasa, continúa
 * hacia `Almacen`. Nada se garantiza frente a apagado o pérdida de energía (el `fsync` es de mejor esfuerzo); `quick_check` no es una garantía
 * completa de integridad.
 */
class AperturaSegura(
    private val directorio: File,
    private val id: CuentaId,
    private val archivos: SistemaDeArchivos,
    private val base: BaseDeCuenta,
) {
    private val nombre = id.nombreDeBase()
    val definitivo = File(directorio, nombre)

    private fun clasificar() = EstadoArchivos.clasificar(archivos, directorio, nombre)

    fun asegurar() {
        synchronized(CERROJO) {
            when (clasificar()) {
                EstadoArchivos.INTERRUMPIDA -> throw AperturaRechazada(MotivoRechazo.INICIALIZACION_INTERRUMPIDA)
                EstadoArchivos.NUEVA -> crearEnExclusiva()
                EstadoArchivos.EXISTENTE -> Unit
            }
            base.validarSoloLectura(definitivo, id)
        }
    }

    private fun crearEnExclusiva() {
        archivos.asegurarDirectorio(directorio)
        try {
            archivos.reservarExclusivo(definitivo)
        } catch (e: NombreYaExiste) {
            // Alguien lo creó entre la clasificación y la reserva: NO se inicializa por esta vía. Se reevalúa UNA vez.
            when (clasificar()) {
                EstadoArchivos.EXISTENTE -> return // sigue la ruta de archivo existente (la validación normal decide)
                EstadoArchivos.INTERRUMPIDA, EstadoArchivos.NUEVA -> throw AperturaRechazada(MotivoRechazo.INICIALIZACION_INTERRUMPIDA, e)
            }
        }
        // Reserva exclusiva exitosa de ESTA ejecución: única fuente de la autorización.
        base.inicializarMarca(definitivo, id, AutorizacionDeInicializacion.trasReservaExclusiva(definitivo, id))
        check(base.conexionesAbiertas() == 0) { "Quedó una conexión abierta tras inicializar la marca" }
        val auxiliares = archivos.listar(directorio).filter { it.startsWith("$nombre-") }
        if (auxiliares.isNotEmpty()) throw AperturaRechazada(MotivoRechazo.INICIALIZACION_INTERRUMPIDA) // se conservan; sin validar ni abrir
        archivos.sincronizar(definitivo)
        archivos.sincronizar(directorio)
    }

    companion object {
        /** Serializa las inicializaciones dentro del proceso. `O_EXCL` sigue impidiendo escribir sobre un archivo ajeno aunque alguien lo eludiera. */
        private val CERROJO = Any()
    }
}
