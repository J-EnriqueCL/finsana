package com.finsana.app.sesion

import android.content.Context
import com.finsana.app.BuildConfig
import com.finsana.app.api.ControlAcceso
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.asistente.ComplementosAsistente
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.datos.Almacen
import com.finsana.app.datos.ConexionSqlite
import com.finsana.app.datos.MovimientoRepositorioSqlite
import com.finsana.app.datos.PeriodoRepositorioSqlite
import com.finsana.app.datos.PosicionPatrimonialRepositorioSqlite
import com.finsana.app.datos.TransaccionesLocales
import com.finsana.app.prueba.MensajesPrueba
import com.finsana.app.prueba.RespuestaHttp
import com.finsana.app.prueba.SolicitudHttp
import com.finsana.app.prueba.TransporteHttp
import com.finsana.app.prueba.TransporteUrlConnection
import com.finsana.app.respaldo.ArchivosAndroid
import com.finsana.app.sugerencia.UsoDeSugerenciaSqlite
import com.finsana.app.sugerencia.rutasDeSugerencia
import com.finsana.finanzas.domain.HistorialDesdeRepositorios
import java.time.Clock

/**
 * La variante `prueba`: lista de rutas de prueba, textos técnicos y el gancho de las autopruebas. Devuelve EXACTAMENTE lo que antes estaba escrito
 * dentro de la sesión y las pantallas (los guiones e2e dependen de estos textos).
 */
object VariantePrueba : VarianteDeCuentas {
    /** Gancho de las AUTOPRUEBAS (actividad protegida por DUMP): un transporte HTTP simulado para no usar la red real. `null` en el uso normal. */
    @Volatile
    var transporteDePrueba: TransporteHttp? = null

    override val control: ControlAcceso get() = ControlRestrictivoPrueba.control

    override fun transporte(): TransporteHttp = transporteDePrueba ?: TransporteUrlConnection()

    /** Solo `prueba` declara al frontend la capacidad del chat (Etapa 4), la de sugerencia (alcance D, P8) y la del rediseño. */
    override val capacidades: List<String> = listOf("asistente", "sugerencia", "disenoNuevo")

    override val disenoNuevo: Boolean = true

    /**
     * Etapa 4: el chat de esta cuenta (rutas del puente y tareas asíncronas). El token sale de la sesión; en `prueba` la sesión solo vive en memoria, así
     * que `renovar` devuelve el mismo token y, al vencer, el chat responde «sesión vencida» (limitación documentada en `docs/asistente-chat-etapa4.md`).
     * El transporte se pide en cada envío: respeta el gancho de las autopruebas aunque se instale después de abrir la cuenta.
     */
    override fun complementos(contexto: Context, cuenta: CuentaId, almacen: Almacen, reloj: Clock, verificar: () -> Unit): ComplementosDeCuenta =
        ComplementosDePrueba(
            ComplementosAsistente.crear(
                transporte = object : TransporteHttp {
                    override fun enviar(solicitud: SolicitudHttp): RespuestaHttp = this@VariantePrueba.transporte().enviar(solicitud)
                },
                urlBase = BuildConfig.SUPABASE_URL,
                claveApi = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
                token = { SesionPrueba.accesoParaElServicio(false) },
                renovarSesion = { SesionPrueba.accesoParaElServicio(true) != null },
                posicion = PosicionPatrimonialRepositorioSqlite(almacen),
                // Viabilidad de un gasto: solo lectura de los meses cerrados de ESTA base, en su propia transacción de lectura.
                historial = HistorialDesdeRepositorios(
                    MovimientoRepositorioSqlite(almacen),
                    PeriodoRepositorioSqlite(almacen),
                    PosicionPatrimonialRepositorioSqlite(almacen),
                    UsuarioLocal.ID,
                    ComplementosAsistente.ZONA_DE_NEGOCIO,
                    TransaccionesLocales(ConexionSqlite(almacen)),
                ),
                reloj = reloj,
                generacion = { SesionPrueba.controlador.generacion },
            ),
            rutasDeSugerencia(UsoDeSugerenciaSqlite(almacen)),
            ArchivosAndroid(contexto.contentResolver),
        )

    override val textos = TextosDeVariante(
        tituloAcceso = "Acceso (prueba técnica)",
        descripcionAcceso = "Inicia sesión para abrir tus datos de esta cuenta en este dispositivo. Es la variante de prueba: la sesión solo vive en memoria, " +
            "no se conecta con tu app normal y cada cuenta usa su propia base en este teléfono.",
        // Identificador técnico de verificación: los primeros 8 caracteres de la huella de la base. NO es el UID ni un dato financiero.
        barraTecnica = { huella8 -> "ID técnico de la base: $huella8 (verificación; no es tu UID)" },
        mensajeDeAcceso = { resultado, viaGoogle -> MensajesPrueba.acceso(resultado, viaGoogle) },
    )
}
