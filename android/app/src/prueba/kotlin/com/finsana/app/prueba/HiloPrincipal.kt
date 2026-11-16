package com.finsana.app.prueba

import java.util.concurrent.Executor

/**
 * Credential Manager NO garantiza en qué hilo entrega sus respuestas: la de `clearCredentialState()` llegó en un hilo de binder aunque se le
 * pasó el ejecutor del hilo principal (defecto encontrado en el emulador: tocar las vistas desde ahí lanza `CalledFromWrongThreadException`,
 * que el Binder captura y descarta, y la pantalla se queda con un estado desactualizado).
 *
 * Esto devuelve un callback que, llamado desde CUALQUIER hilo, encola [accion] en [principal]. La validez (¿la pantalla sigue viva?, ¿sigue
 * siendo este el intento actual?) debe comprobarse DENTRO de [accion]: se ejecuta ya en el hilo principal, justo antes de tocar el
 * coordinador o las vistas, y no al encolar (para entonces el estado puede haber cambiado).
 */
fun <T> enHiloPrincipal(principal: Executor, accion: (T) -> Unit): (T) -> Unit = { valor -> principal.execute { accion(valor) } }
