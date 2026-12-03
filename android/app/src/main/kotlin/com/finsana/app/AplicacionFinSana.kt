package com.finsana.app

import android.app.Application

/** Punto de entrada del proceso: registra el contexto para la composición. No abre la base (eso ocurre en el hilo de datos). */
class AplicacionFinSana : Application() {
    override fun onCreate() {
        super.onCreate()
        Composicion.iniciar(this)
    }
}
