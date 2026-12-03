package com.finsana.app.sesion

import com.finsana.app.prueba.ResultadoRenovacion
import com.finsana.app.prueba.SesionEnMemoria

/** Lo único que se recuerda de una sesión entre arranques: la cuenta (UID ya validado) y el token de renovación. NUNCA se imprime. */
class SesionGuardada(val uid: String, val refresco: String) {
    override fun toString() = "SesionGuardada"
}

/**
 * Qué se hace con la sesión de Supabase entre arranques (alcance B, S7). Se inyecta por variante: `prueba` la deja SOLO en memoria ([SoloEnMemoria]); la
 * comercial guarda el token de renovación cifrado con el Android Keystore. El token NUNCA va a la base financiera, a un respaldo ni a una exportación.
 */
interface EstrategiaDeSesion {
    /** `true` si la sesión sobrevive al cierre del proceso. */
    val persistente: Boolean

    /** Guarda (reemplazando lo anterior: solo se recuerda la ÚLTIMA cuenta activa) el token de renovación de [uid]. Atómico. */
    fun guardar(uid: String, refresco: String)

    /** La sesión guardada, o `null` si no hay o no se puede leer (clave perdida, archivo alterado): en ese caso se vuelve a iniciar sesión. Nunca lanza. */
    fun leer(): SesionGuardada?

    /** Olvida la sesión guardada. Idempotente. */
    fun borrar()
}

/** La estrategia de `prueba`: nada se guarda; cada arranque exige iniciar sesión. */
object SoloEnMemoria : EstrategiaDeSesion {
    override val persistente = false
    override fun guardar(uid: String, refresco: String) = Unit
    override fun leer(): SesionGuardada? = null
    override fun borrar() = Unit
}

/**
 * Renovación de la sesión con rotación del token (S7). Reglas:
 *  - el token NUEVO se guarda (atómicamente) ANTES de usarse en memoria: un corte no deja un token ya rotado sin guardar;
 *  - si el servidor devuelve OTRO UID distinto del de la cuenta abierta, no se acepta (nunca se cambia de cuenta por una renovación);
 *  - sin red o con un fallo temporal la sesión se CONSERVA (la app sigue abriéndose sin red);
 *  - solo un rechazo explícito del servidor (token revocado, usado o desconocido) invalida la sesión.
 * Nada se borra de los datos financieros en ningún caso.
 */
class RenovadorDeSesion(private val estrategia: EstrategiaDeSesion) {

    sealed interface Resultado {
        object SinRefresco : Resultado
        class Renovada(val acceso: String) : Resultado {
            override fun toString() = "Renovada"
        }
        object SinRed : Resultado
        class Temporal(val estado: Int?) : Resultado
        /** El servidor rechazó el token: la sesión ya no es válida y hay que iniciar sesión de nuevo (los datos siguen en el teléfono). */
        object Revocada : Resultado
        /** El servidor respondió con otra cuenta: no se acepta. */
        object OtraCuenta : Resultado
    }

    fun renovar(sesion: SesionEnMemoria, uidEsperado: String, cliente: (String) -> ResultadoRenovacion): Resultado {
        val refresco = sesion.refresco() ?: return Resultado.SinRefresco
        return when (val r = cliente(refresco)) {
            is ResultadoRenovacion.Renovada -> {
                if (r.uid != null && r.uid != uidEsperado) return Resultado.OtraCuenta
                // Primero a disco (atómico), después a memoria. Si el disco falla, la sesión de este proceso sigue con los tokens nuevos.
                runCatching { estrategia.guardar(uidEsperado, r.refresco) }
                sesion.actualizar(r.acceso, r.refresco)
                Resultado.Renovada(r.acceso)
            }
            ResultadoRenovacion.Rechazada -> Resultado.Revocada
            is ResultadoRenovacion.SinConexion -> Resultado.SinRed
            is ResultadoRenovacion.Temporal -> Resultado.Temporal(r.estado)
        }
    }
}
