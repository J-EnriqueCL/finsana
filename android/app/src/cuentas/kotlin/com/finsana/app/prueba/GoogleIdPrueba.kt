package com.finsana.app.prueba

import android.app.Activity
import android.os.CancellationSignal
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.util.concurrent.Executor

/**
 * Elección de cuenta de Google con Credential Manager (solo variante `prueba`).
 *
 * Se usa `GetSignInWithGoogleOption`, el flujo de BOTÓN que recomienda la guía de Android para «Continuar con Google»: muestra siempre el
 * selector con todas las cuentas del teléfono y permite añadir otra; no hay selección automática de la cuenta anterior.
 *
 * El ID token y los textos de error nunca se registran ni se guardan: el token pasa una sola vez al intercambio con Supabase. De las
 * excepciones solo se conserva el nombre de su clase, nunca su mensaje. Los resultados de aquí NO prueban nada sobre el servidor.
 */
class GoogleIdPrueba(private val actividad: Activity, private val webClientId: String) {

    private val gestor by lazy { CredentialManager.create(actividad) }

    /** Pide a Google que el usuario elija una cuenta. [nonceCifrado] es el SHA-256 del nonce; el original solo lo recibe Supabase. */
    fun elegirCuenta(
        nonceCifrado: String,
        senal: CancellationSignal,
        ejecutor: Executor,
        alTerminar: (ResultadoGoogle) -> Unit,
    ) {
        val opcion = GetSignInWithGoogleOption.Builder(webClientId).setNonce(nonceCifrado).build()
        val solicitud = GetCredentialRequest.Builder().addCredentialOption(opcion).build()
        gestor.getCredentialAsync(
            actividad, solicitud, senal, ejecutor,
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) = alTerminar(interpretar(result))
                override fun onError(e: GetCredentialException) = alTerminar(clasificar(e))
            },
        )
    }

    /**
     * Al cerrar sesión: pide a los proveedores de credenciales olvidar la sesión de credenciales de ESTA app, para que el próximo
     * intento ofrezca todas las opciones. No cierra la cuenta de Google del teléfono ni revoca permisos ya concedidos.
     *
     * OJO con el hilo: [alTerminar] se llama en un hilo de binder aunque se pase [ejecutor] (comprobado en el emulador). Quien la use debe
     * llevar la respuesta al hilo principal antes de tocar vistas o estado (ver `enHiloPrincipal`).
     */
    fun limpiarEstado(ejecutor: Executor, alTerminar: (Boolean) -> Unit) {
        gestor.clearCredentialStateAsync(
            ClearCredentialStateRequest(), CancellationSignal(), ejecutor,
            object : CredentialManagerCallback<Void?, ClearCredentialException> {
                override fun onResult(result: Void?) = alTerminar(true)
                override fun onError(e: ClearCredentialException) = alTerminar(false)
            },
        )
    }

    private fun interpretar(r: GetCredentialResponse): ResultadoGoogle {
        val credencial = r.credential
        if (credencial !is CustomCredential || credencial.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return ResultadoGoogle.Otro("credencial de tipo inesperado")
        }
        return try {
            ResultadoGoogle.Token(GoogleIdTokenCredential.createFrom(credencial.data).idToken)
        } catch (e: GoogleIdTokenParsingException) {
            ResultadoGoogle.Otro("respuesta de Google no interpretable")
        }
    }

    private fun clasificar(e: GetCredentialException): ResultadoGoogle = when (e) {
        is GetCredentialCancellationException -> ResultadoGoogle.Cancelado
        is NoCredentialException -> ResultadoGoogle.SinCredencial
        is GetCredentialProviderConfigurationException, is GetCredentialUnsupportedException -> ResultadoGoogle.SinServiciosGoogle
        is GetCredentialInterruptedException -> ResultadoGoogle.Interrumpido
        else -> ResultadoGoogle.Otro(e.javaClass.simpleName)
    }
}
