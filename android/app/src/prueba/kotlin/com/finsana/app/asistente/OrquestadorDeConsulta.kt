package com.finsana.app.asistente

import com.finsana.finanzas.domain.AsistenteGuiado
import com.finsana.finanzas.domain.Entendido
import com.finsana.finanzas.domain.ExtractorDeImportes
import com.finsana.finanzas.domain.InterpreteDeLlamadaPropuesta
import com.finsana.finanzas.domain.LlamadaPropuesta
import com.finsana.finanzas.domain.MotivoCuotaAgotada
import com.finsana.finanzas.domain.MotivoRechazoMensaje
import com.finsana.finanzas.domain.ResultadoExtraccion
import com.finsana.finanzas.domain.ResultadoInterpretacion
import com.finsana.finanzas.domain.TextoDeRespuesta

/**
 * Los TRES pasos de una pregunta, separados porque corren en hilos distintos (`docs/asistente-chat-etapa4.md` §7):
 *  - [preparar]: hilo de DATOS. Extrae y enmascara los importes; si el mensaje no se puede enviar, responde sin red.
 *  - [consultarProxy]: hilo de RED. Es el único paso que bloquea (hasta unos 25 s, y hasta ~50 s si hay que renovar la sesión). NO toca la base.
 *  - [completar]: hilo de DATOS. Valida la propuesta, ejecuta las herramientas (leen la base, que exige el hilo de datos) y redacta.
 */
interface PasosDeConsulta {
    fun preparar(texto: String): Preparacion

    fun consultarProxy(extraccion: ResultadoExtraccion.Enmascarada): RespuestaDelProxy

    fun completar(extraccion: ResultadoExtraccion.Enmascarada, respuesta: RespuestaDelProxy): ResultadoDeConsulta
}

/** El resultado de [PasosDeConsulta.preparar]: responder ya, o consultar al proxy (y guardar la extracción para [PasosDeConsulta.completar]). */
sealed interface Preparacion {
    /** Se responde sin llamar al proxy (mensaje rechazado en el teléfono). */
    class Local(val resultado: ResultadoDeConsulta) : Preparacion

    /** Hay que consultar al proxy con [ResultadoExtraccion.Enmascarada.textoSeguro]. La extracción guarda los importes reales: no sale del teléfono. */
    class AlProxy(val extraccion: ResultadoExtraccion.Enmascarada) : Preparacion
}

/**
 * ETAPA 4 (bloques 4.1 y 4.3), SOLO variante `prueba`: el flujo de una pregunta escrita, de punta a punta.
 *
 *  1. El teléfono extrae y enmascara los importes. Si el mensaje no se puede enviar (palabras, formato no reconocido, llaves, vacío, largo) se responde
 *     aquí mismo y **no se llama al proxy**.
 *  2. Se consulta al proxy con SOLO la pregunta enmascarada.
 *  3. La propuesta del modelo se valida con el intérprete (entrada no confiable); si vale, las herramientas del núcleo calculan con los datos de la
 *     cuenta y las plantillas redactan. El modelo nunca ve una cifra de la persona.
 *  4. Toda salida del proxy que no es una propuesta (cuota, rechazo, sesión, red, servicio caído) se convierte en una respuesta local con su aviso.
 *
 * Los textos son los de las plantillas del núcleo y los de [AvisosDelAsistente] (provisionales). Esta clase no registra ni guarda nada.
 * [consultar] ejecuta los tres pasos seguidos en el hilo que lo llame (las pruebas y el uso síncrono); en la app los pasos se reparten entre hilos
 * con [TareasDelAsistente].
 */
class OrquestadorDeConsulta(
    private val extractor: ExtractorDeImportes,
    private val interprete: InterpreteDeLlamadaPropuesta,
    private val asistente: AsistenteGuiado,
    private val avisos: AvisosDelAsistente,
    private val cliente: ClienteDelProxy,
) : PasosDeConsulta {

    /** Los tres pasos seguidos, en el hilo actual. */
    fun consultar(texto: String): ResultadoDeConsulta = when (val p = preparar(texto)) {
        is Preparacion.Local -> p.resultado
        is Preparacion.AlProxy -> completar(p.extraccion, consultarProxy(p.extraccion))
    }

    override fun preparar(texto: String): Preparacion =
        when (val e = extractor.enmascarar(texto)) {
            is ResultadoExtraccion.Rechazada -> Preparacion.Local(rechazada(asistente.mensajeRechazado(e.motivo)))
            is ResultadoExtraccion.Enmascarada -> Preparacion.AlProxy(e)
        }

    override fun consultarProxy(extraccion: ResultadoExtraccion.Enmascarada): RespuestaDelProxy = try {
        cliente.consultar(extraccion.textoSeguro)
    } catch (e: Exception) {
        // Ni el mensaje ni la causa de la excepción salen de aquí: podrían llevar texto de la pregunta.
        RespuestaDelProxy.ServicioNoDisponible("CLIENTE_ERROR")
    }

    override fun completar(extraccion: ResultadoExtraccion.Enmascarada, respuesta: RespuestaDelProxy): ResultadoDeConsulta =
        when (respuesta) {
            is RespuestaDelProxy.Propuesta -> deLaPropuesta(respuesta, extraccion)
            is RespuestaDelProxy.PreguntaInvalida -> rechazada(textoDelRechazoDelProxy(respuesta.motivo))
            is RespuestaDelProxy.CuotaAgotada -> local(
                if (respuesta.motivo == MotivoCuotaAgotada.CONSULTAS) AvisoDelAsistente.CUOTA_CONSULTAS else AvisoDelAsistente.CUOTA_FALLOS,
                asistente.cuotaAgotada(respuesta.motivo),
            )
            // El límite del proveedor tiene su propio texto, con el mismo tipo de aviso (la pantalla ofrece el modo guiado igual).
            is RespuestaDelProxy.ServicioNoDisponible -> local(
                AvisoDelAsistente.SERVICIO_NO_DISPONIBLE,
                if (respuesta.codigo == PROVEEDOR_SATURADO) avisos.limiteDeUso() else avisos.servicioNoDisponible(),
            )
            RespuestaDelProxy.SesionVencida -> local(AvisoDelAsistente.SESION, avisos.sesionVencida())
            RespuestaDelProxy.SinRed -> local(AvisoDelAsistente.SIN_RED, avisos.sinConexion())
        }

    private fun deLaPropuesta(p: RespuestaDelProxy.Propuesta, extraccion: ResultadoExtraccion.Enmascarada): ResultadoDeConsulta {
        val texto: TextoDeRespuesta
        val aviso: AvisoDelAsistente?
        var entendido: Entendido? = null
        when (val r = interprete.interpretar(LlamadaPropuesta(p.herramienta, p.parametros), extraccion)) {
            // El mes sale de la pregunta, calculado aquí; sin fecha (o con dos meses distintos) se pide, diga lo que diga la propuesta.
            is ResultadoInterpretacion.Valida -> {
                val e = asistente.entender(r.solicitud, extraccion)
                texto = e.respuesta
                entendido = e.entendido
                aviso = if (e.entendido != null && e.entendido?.mes == null) AvisoDelAsistente.FALTA_FECHA else null
            }
            ResultadoInterpretacion.FueraDeLista -> {
                texto = asistente.fueraDeLista()
                aviso = AvisoDelAsistente.FUERA_DE_LISTA
            }
            // Una propuesta que el teléfono rechaza (herramienta desconocida, marcador inexistente, parámetros mal formados): el proxy ya la contó
            // como correcta; aquí se informa sin adivinar nada (limitación aceptada, `docs/asistente-chat-etapa4.md` §3.B).
            is ResultadoInterpretacion.Invalida -> {
                texto = asistente.respuestaInvalidaDelModelo()
                aviso = AvisoDelAsistente.RESPUESTA_INVALIDA
            }
        }
        return ResultadoDeConsulta(ModoDeRespuesta.MODELO, aviso, texto, p.consultasRestantes, p.fallosRestantes, entendido)
    }

    /** El `422` del proxy se traduce a los motivos que el teléfono ya sabe explicar; `CARACTERES_NO_PERMITIDOS` no tiene plantilla en el núcleo. */
    private fun textoDelRechazoDelProxy(motivo: MotivoPreguntaDelProxy): TextoDeRespuesta = when (motivo) {
        MotivoPreguntaDelProxy.NO_ES_TEXTO, MotivoPreguntaDelProxy.VACIA -> asistente.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_VACIO)
        MotivoPreguntaDelProxy.DEMASIADO_LARGA -> asistente.mensajeRechazado(MotivoRechazoMensaje.MENSAJE_DEMASIADO_LARGO)
        MotivoPreguntaDelProxy.LLAVES_NO_PERMITIDAS -> asistente.mensajeRechazado(MotivoRechazoMensaje.MARCADOR_EN_TEXTO)
        MotivoPreguntaDelProxy.CONTIENE_IMPORTE -> asistente.mensajeRechazado(MotivoRechazoMensaje.FORMATO_NO_RECONOCIDO)
        MotivoPreguntaDelProxy.CARACTERES_NO_PERMITIDOS -> avisos.caracteresNoPermitidos()
    }

    private fun rechazada(texto: TextoDeRespuesta) = local(AvisoDelAsistente.MENSAJE_RECHAZADO, texto)

    private fun local(aviso: AvisoDelAsistente, texto: TextoDeRespuesta) = ResultadoDeConsulta(ModoDeRespuesta.LOCAL, aviso, texto, null, null)

    private companion object {
        /** El `codigo` del `503` que el proxy solo emite cuando el proveedor del modelo responde `429`. */
        const val PROVEEDOR_SATURADO = "PROVEEDOR_SATURADO"
    }
}

/** De dónde salió la respuesta: [MODELO] = hubo una propuesta del modelo (aunque la redacte el teléfono); [LOCAL] = no hubo modelo en esta respuesta. */
enum class ModoDeRespuesta { MODELO, LOCAL }

/** Por qué la respuesta no es el resultado normal de una herramienta. `null` en [ResultadoDeConsulta.aviso] = respuesta normal. */
enum class AvisoDelAsistente {
    MENSAJE_RECHAZADO,
    CUOTA_CONSULTAS,
    CUOTA_FALLOS,
    SIN_RED,
    SESION,
    SERVICIO_NO_DISPONIBLE,
    RESPUESTA_INVALIDA,
    FALTA_FECHA,

    /** La pregunta no cabe en la lista: no es un resultado, así que la pantalla no ofrece seguir desde ella. */
    FUERA_DE_LISTA,
}

/**
 * La respuesta lista para mostrar. [consultasRestantes] y [fallosRestantes] solo vienen con una propuesta del proxy (`null` en cualquier otro caso).
 * No lleva la pregunta, la propuesta ni importes.
 */
data class ResultadoDeConsulta(
    val modo: ModoDeRespuesta,
    val aviso: AvisoDelAsistente?,
    val respuesta: TextoDeRespuesta,
    val consultasRestantes: Int?,
    val fallosRestantes: Int?,
    /** Lo que el teléfono entendió; `null` si la respuesta no lo muestra. */
    val entendido: Entendido? = null,
)
