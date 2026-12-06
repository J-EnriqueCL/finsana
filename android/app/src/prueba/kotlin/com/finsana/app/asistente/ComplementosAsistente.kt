package com.finsana.app.asistente

import com.finsana.app.api.CuerpoInvalido
import com.finsana.app.api.DetalleError
import com.finsana.app.api.Peticion
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.cuentas.ComplementosDeCuenta
import com.finsana.app.prueba.TransporteHttp
import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.Entendido
import com.finsana.finanzas.domain.ExtractorDeImportes
import com.finsana.finanzas.domain.FuenteDeHistorial
import com.finsana.finanzas.domain.HerramientasDeLectura
import com.finsana.finanzas.domain.InterpreteDeLlamadaPropuesta
import com.finsana.finanzas.domain.PlantillasDeRespuesta
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.ResolutorDeFechas
import com.finsana.finanzas.domain.SimuladorDeGasto
import java.time.Clock
import java.time.ZoneId
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ETAPA 4 (bloques 4.3 y 4.5a), SOLO variante `prueba`: lo que el chat añade a UNA cuenta abierta. Las rutas del puente (`POST /asistente/mensajes` y
 * `GET /asistente/mensajes/{tarea}`, más el modo guiado sin red: `GET /asistente/menu` y `POST /asistente/guiado`) y las tareas asíncronas que sostienen
 * las dos primeras. Al cerrar la cuenta, las tareas se descartan y el hilo de red se detiene.
 *
 * Es un [ComplementosDeCuenta]: el router de la cuenta suma [rutas] a las suyas, y SOLO `prueba` lo instala (`VariantePrueba.complementos`). Las demás
 * partes del complemento (archivos, puerta del análisis) son las de siempre.
 */
class ComplementosAsistente(
    private val tareas: TareasDelAsistente,
    private val redes: ExecutorService,
    private val vivo: AtomicBoolean,
    guiado: AsistenteGuiado,
) : ComplementosDeCuenta() {

    override val rutas: List<Ruta> = rutasDelAsistente(tareas, guiado)

    /** Hilo de datos, al cerrar la cuenta. */
    override fun cerrar() {
        vivo.set(false)
        tareas.descartarTodo()
        redes.shutdownNow()
    }

    companion object {
        /** La zona de negocio, la misma de `Composicion` (inicial America/Mazatlan). */
        val ZONA_DE_NEGOCIO: ZoneId = ZoneId.of("America/Mazatlan")

        /**
         * Arma el complemento con las piezas reales del núcleo. Todo lo que depende de Android o de la sesión llega como parámetro (así se prueba entero).
         *
         * @param token el token de acceso vigente (hilo de red); @param renovarSesion intenta renovarlo.
         * @param generacion la generación de la sesión actual: una respuesta con otra generación se descarta.
         */
        fun crear(
            transporte: TransporteHttp,
            urlBase: String,
            claveApi: String,
            token: () -> String?,
            renovarSesion: () -> Boolean,
            posicion: PosicionPatrimonialRepositorio,
            historial: FuenteDeHistorial,
            reloj: Clock,
            generacion: () -> Long,
            avisos: AvisosDelAsistente = AvisosProvisionales,
            redes: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "finsana-asistente-red").also { h -> h.isDaemon = true } },
        ): ComplementosAsistente {
            val asistente = AsistenteGuiado(
                HerramientasDeLectura(ResolutorDeFechas(reloj, ZONA_DE_NEGOCIO), SimuladorDeGasto(), historial, FuentePosicionDeCuenta(posicion)),
                PlantillasDeRespuesta(),
            )
            val cliente = ClienteDelProxyHttp(transporte, urlBase, claveApi, token, renovarSesion)
            val orquestador = OrquestadorDeConsulta(ExtractorDeImportes(reloj, ZONA_DE_NEGOCIO),InterpreteDeLlamadaPropuesta(), asistente, avisos, cliente)
            val vivo = AtomicBoolean(true)
            val tareas = TareasDelAsistente(orquestador, redes, reloj, vigente = vivo::get, generacion = generacion)
            return ComplementosAsistente(tareas, redes, vivo, asistente)
        }
    }
}

/** Las rutas del puente del chat (bajo `/api/v1`), en el mismo orden que `ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE`. Ver `docs/asistente-chat-etapa4.md` §3.A. */
fun rutasDelAsistente(tareas: TareasDelAsistente, guiado: AsistenteGuiado): List<Ruta> = listOf(
    Ruta("POST", "/asistente/mensajes") { p -> crearTarea(tareas, p) },
    Ruta("GET", "/asistente/mensajes/{tarea}") { p -> consultarTarea(tareas, p.parametros.getValue("tarea")) },
) + rutasGuiadas(guiado)

private fun crearTarea(tareas: TareasDelAsistente, p: Peticion): Respuesta {
    val texto = textoDelCuerpo(p.solicitud.cuerpo)
    return when (val i = tareas.iniciar(texto)) {
        is TareasDelAsistente.Inicio.Lista -> Respuesta.ok(cuerpoDeLista(i.resultado))
        is TareasDelAsistente.Inicio.EnCurso -> Respuesta(202, mapOf("tarea" to i.tarea))
        TareasDelAsistente.Inicio.Ocupado -> Respuesta.error(409, "ASISTENTE_OCUPADO", "Ya hay una consulta en curso")
    }
}

private fun consultarTarea(tareas: TareasDelAsistente, id: String): Respuesta = when (val e = tareas.consultar(id)) {
    TareasDelAsistente.Estado.NoExiste -> Respuesta.error(404, "TAREA_NO_ENCONTRADA", "La consulta no existe o ya caducó")
    TareasDelAsistente.Estado.Pendiente -> Respuesta.ok(mapOf("estado" to "PENDIENTE"))
    is TareasDelAsistente.Estado.Lista -> Respuesta.ok(cuerpoDeLista(e.resultado))
}

/** El cuerpo es exactamente `{"texto": <cadena>}`. */
private fun textoDelCuerpo(cuerpo: Map<String, Any?>?): String {
    if (cuerpo == null) throw CuerpoInvalido("El cuerpo de la solicitud no es un JSON válido")
    val extra = cuerpo.keys.firstOrNull { it != "texto" }
    if (extra != null) throw CuerpoInvalido("La solicitud incluye una propiedad no permitida", listOf(DetalleError(extra, "propiedad no permitida")))
    return cuerpo["texto"] as? String
        ?: throw CuerpoInvalido("El cuerpo de la solicitud no es válido", listOf(DetalleError("texto", "debe ser texto")))
}

/** La respuesta lista para la pantalla. Sin la pregunta, la propuesta ni importes del proxy. */
internal fun cuerpoDeLista(r: ResultadoDeConsulta): Map<String, Any?> = mapOf<String, Any?>(
    "estado" to "LISTA",
    "modo" to r.modo.name,
    "aviso" to r.aviso?.name,
    "respuesta" to mapOf("lineas" to r.respuesta.lineas, "supuestos" to r.respuesta.supuestos, "descargo" to r.respuesta.descargo),
    "consultasRestantes" to r.consultasRestantes,
    "fallosRestantes" to r.fallosRestantes,
) + (r.respuesta.pideCosto?.let { mapOf("pideCosto" to mapOf("anio" to it.year, "mes" to it.monthValue)) } ?: emptyMap()) +
    (r.entendido?.let { mapOf("entendido" to cuerpoDeEntendido(it)) } ?: emptyMap())

/** Lo entendido, para la pantalla. El importe viaja como cadena decimal (regla del proyecto) y no sale del teléfono. */
private fun cuerpoDeEntendido(e: Entendido): Map<String, Any?> = mapOf<String, Any?>(
    "opcion" to e.opcion.name,
    "lineas" to e.lineas,
    "despuesDe" to e.despuesDe,
    "opcionesDeMes" to e.opcionesDeMes.map { mapOf("etiqueta" to it.etiqueta, "anio" to it.mes.year, "mes" to it.mes.monthValue) },
) + (e.importe?.let { mapOf("importe" to it.toPlainString()) } ?: emptyMap()) +
    (e.mes?.let { mapOf("anio" to it.year, "mes" to it.monthValue) } ?: emptyMap())
