package com.finsana.app.asistente

import com.finsana.finanzas.domain.TextoDeRespuesta

/**
 * ETAPA 4 (bloque 4.1), SOLO variante `prueba`: los textos de aviso que NO existen en las plantillas del núcleo (`PlantillasDeRespuesta`): sesión
 * vencida, sin conexión, servicio no disponible, límite de uso del proveedor y carácter no permitido (el único motivo del `422` sin plantilla). Los textos
 * reales y provisionales llegan en el bloque 4.6; el orquestador solo depende de esta interfaz, para probarse con textos falsos.
 */
interface AvisosDelAsistente {
    fun sesionVencida(): TextoDeRespuesta

    fun sinConexion(): TextoDeRespuesta

    fun servicioNoDisponible(): TextoDeRespuesta

    /** El proveedor del modelo respondió con un límite de uso (`503 PROVEEDOR_SATURADO` del proxy). */
    fun limiteDeUso(): TextoDeRespuesta

    fun caracteresNoPermitidos(): TextoDeRespuesta
}
