package com.finsana.app.transporte

import android.content.res.AssetManager
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.IOException

/**
 * Sirve el frontend construido (carpeta `assets/www`) bajo el origen local. Las rutas sin extensión (las del enrutador de la
 * SPA, p. ej. `/movimientos`) devuelven `index.html`. Nunca sale de `assets/www` ni sigue rutas con `..`.
 */
class ManejadorWww(private val assets: AssetManager) : WebViewAssetLoader.PathHandler {

    override fun handle(path: String): WebResourceResponse? {
        var ruta = path.trimStart('/')
        if (ruta.contains("..") || ruta.contains('\\')) return null
        if (ruta.isEmpty() || '.' !in ruta.substringAfterLast('/')) ruta = "index.html"
        val flujo = try {
            assets.open("www/$ruta")
        } catch (e: IOException) {
            return null
        }
        val tipo = tipoDe(ruta)
        return WebResourceResponse(tipo, if (tipo.startsWith("text/") || tipo.contains("json") || tipo.contains("javascript") || tipo.contains("svg")) "utf-8" else null, flujo)
    }

    private fun tipoDe(ruta: String): String = when (ruta.substringAfterLast('.').lowercase()) {
        "html" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "webmanifest" -> "application/manifest+json"
        "png" -> "image/png"
        "svg" -> "image/svg+xml"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        "woff" -> "font/woff"
        else -> "application/octet-stream"
    }
}
