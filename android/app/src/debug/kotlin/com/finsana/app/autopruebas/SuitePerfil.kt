package com.finsana.app.autopruebas

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import com.finsana.app.Servicios
import com.finsana.app.api.UsuarioLocal
import com.finsana.finanzas.domain.DatosPerfil
import com.finsana.finanzas.domain.EnfoqueFinanciero
import com.finsana.finanzas.domain.NivelExplicacion
import com.finsana.finanzas.domain.PerfilFinanciero
import com.finsana.finanzas.domain.PerfilRepositorio
import com.finsana.finanzas.domain.PerfilService
import com.finsana.finanzas.domain.VistaPreferida
import java.time.Instant
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.Respaldo
import com.finsana.app.respaldo.Fase
import com.finsana.app.autopruebas.SuiteRespaldo.abrirArchivo
import com.finsana.app.autopruebas.SuiteRespaldo.esperar
import com.finsana.app.autopruebas.SuiteRespaldo.exportarA
import com.finsana.app.autopruebas.SuiteRespaldo.fotografia
import com.finsana.app.autopruebas.SuiteRespaldo.poblar
import com.finsana.app.autopruebas.SuiteRespaldo.uri

/**
 * Perfil financiero (Etapa 1) sobre SQLite REAL: migración 3 -> 4, persistencia tras reiniciar, respaldo v4 y v3, validación estricta,
 * reglas (gastos activo; análisis requiere deudas y reserva) y que el perfil NO cambia ningún resultado del análisis.
 */
object SuitePerfil {

    private fun escalar(bd: SQLiteDatabase, sql: String): String? =
        bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun perfil(
        enfoque: String = "COMPLETO", vista: String = "DETALLADA", explicacion: String = "VARIAS_OPCIONES",
        gastos: Boolean = true, deudas: Boolean = true, reserva: Boolean = true, inversiones: Boolean = false, analisis: Boolean = true,
    ): Map<String, Any?> = mapOf(
        "enfoque" to enfoque, "vista" to vista, "explicacion" to explicacion, "moduloGastos" to gastos, "moduloDeudas" to deudas,
        "moduloReserva" to reserva, "moduloInversiones" to inversiones, "moduloAnalisis" to analisis,
    )

    private fun guardar(s: Servicios, cuerpo: Map<String, Any?>) = esperar(llamar(s, "PUT", "/api/v1/perfil", cuerpo), 200, contexto = "guardar perfil")

    private fun noConfigurado(s: Servicios, mensaje: String) {
        val r = llamar(s, "GET", "/api/v1/perfil")
        esperar(r, 200, contexto = mensaje)
        igual(false, r.mapa["configurado"], "$mensaje: configurado")
        igual(null, r.mapa["perfil"], "$mensaje: perfil")
    }

    private fun perfilActual(s: Servicios): Map<*, *> {
        val r = llamar(s, "GET", "/api/v1/perfil")
        igual(true, r.mapa["configurado"], "configurado")
        return r.mapa["perfil"] as Map<*, *>
    }

    /** Contenido de las tablas de la versión 3, como texto exacto (sirve en una base v3 y en una v4). */
    private fun volcado(bd: SQLiteDatabase): String = buildString {
        for (t in Respaldo.tablasDe(3)) {
            bd.rawQuery("SELECT * FROM $t ORDER BY rowid", null).use { c ->
                while (c.moveToNext()) appendLine("$t: " + (0 until c.columnCount).joinToString("|") { c.getString(it) ?: "∅" })
            }
        }
    }

    /** Quita campos que cambian en cada cálculo (identificadores y marcas de tiempo) para comparar dos análisis. */
    private fun sinVolatiles(v: Any?): Any? = when (v) {
        is Map<*, *> -> v.entries.filter { it.key !in setOf("id", "analisisId", "creadoEn") }.associate { it.key to sinVolatiles(it.value) }
        is List<*> -> v.map { sinVolatiles(it) }
        else -> v
    }

    fun suite(): Suite = Suite("Perfil financiero").apply {

        // Criterio 5 de docs/personalizacion.md: `PUT /perfil` atómico, con un fallo simulado EN EL MEDIO del guardado (la fila ya se escribió dentro de la
        // transacción y el servicio falla antes de confirmar): con un perfil nuevo queda AUSENTE; con uno existente, la versión ANTERIOR completa.
        caso("un fallo en el medio del guardado deja el perfil nuevo AUSENTE y el existente en su versión anterior completa; el siguiente guardado normal funciona") { e ->
            val s = e.nueva("p01.db")
            val conFallo = PerfilService(
                object : PerfilRepositorio {
                    override fun buscar(usuarioId: Long): PerfilFinanciero? = s.perfiles.buscar(usuarioId)
                    override fun guardar(usuarioId: Long, datos: DatosPerfil, ahora: Instant): PerfilFinanciero {
                        s.perfiles.guardar(usuarioId, datos, ahora) // la escritura ocurre de verdad dentro de la transacción…
                        throw IllegalStateException("fallo simulado en el medio del guardado") // …y el guardado falla antes de confirmarse
                    }
                },
                s.reloj,
                s.transacciones,
            )
            fun datos(enfoque: EnfoqueFinanciero, vista: VistaPreferida) = DatosPerfil(enfoque, vista, NivelExplicacion.VARIAS_OPCIONES, true, true, true, false, true)
            // perfil NUEVO: el guardado falla a medias -> sigue sin perfil (ausente, no parcial)
            noConfigurado(s, "antes")
            val error = runCatching { conFallo.reemplazar(UsuarioLocal.ID, datos(EnfoqueFinanciero.DEUDAS, VistaPreferida.SENCILLA)) }.exceptionOrNull()
            afirmar(error is IllegalStateException) { "el fallo simulado debía propagarse: $error" }
            noConfigurado(s, "tras el fallo con un perfil nuevo")
            igual(0L, s.almacen.bd.rawQuery("SELECT COUNT(*) FROM perfil_financiero", null).use { it.moveToFirst(); it.getLong(0) }, "ninguna fila parcial en la tabla")
            // perfil EXISTENTE: el reemplazo falla a medias -> queda la versión anterior COMPLETA
            guardar(s, perfil(enfoque = "AHORRO", vista = "DETALLADA", explicacion = "VARIAS_OPCIONES"))
            val anterior = perfilActual(s)
            val error2 = runCatching { conFallo.reemplazar(UsuarioLocal.ID, datos(EnfoqueFinanciero.RESERVA, VistaPreferida.SENCILLA)) }.exceptionOrNull()
            afirmar(error2 is IllegalStateException) { "el fallo simulado debía propagarse: $error2" }
            igual(anterior, perfilActual(s), "la versión anterior completa (incluidas las fechas) tras el fallo con un perfil existente")
            // y la base sigue sirviendo: un guardado normal funciona y reemplaza entero
            guardar(s, perfil(enfoque = "RESERVA", vista = "SENCILLA", explicacion = "SOLO_ALERTAS"))
            val nuevo = perfilActual(s)
            igual("RESERVA", nuevo["enfoque"], "el guardado normal posterior")
            igual("SENCILLA", nuevo["vista"], "el guardado normal posterior")
        }

        // B2: «Configurar después» solo existe en las cuentas de la variante `prueba`. La app personal (estos servicios, sin rutas adicionales) no la registra.
        caso("la ruta PUT /personalizacion/pospuesto no existe en la app personal: 404, con y sin cuerpo, y no toca el perfil") { e ->
            val s = e.nueva("p00.db")
            for (metodo in listOf("PUT", "GET", "POST", "DELETE")) {
                val r = llamar(s, metodo, "/api/v1/personalizacion/pospuesto")
                igual(404, r.estado, "$metodo sin cuerpo")
                igual("RUTA_NO_ENCONTRADA", r.codigo, "$metodo: código")
            }
            igual(404, llamar(s, "PUT", "/api/v1/personalizacion/pospuesto", emptyMap()).estado, "PUT con cuerpo vacío")
            igual(404, llamar(s, "PUT", "/api/v1/personalizacion/pospuesto?uid=x").estado, "PUT con parámetro")
            noConfigurado(s, "tras intentar la ruta")
        }

        caso("la migración 3 -> 4 conserva todos los datos, agrega la tabla del perfil y no crea ninguna fila") { e ->
            e.contexto.deleteDatabase("p0.db")
            val v3 = e.abrir("p0.db", 3)
            poblar(v3)
            igual("3", escalar(v3.almacen.bd, "PRAGMA user_version"), "versión previa")
            afirmar(escalar(v3.almacen.bd, "SELECT name FROM sqlite_master WHERE name='perfil_financiero'") == null) { "no debía existir en la versión 3" }
            val antes = volcado(v3.almacen.bd)
            afirmar(antes.lines().size > 15) { "el volcado previo debe tener datos de todas las tablas" }
            v3.almacen.close()

            val v4 = e.abrir("p0.db")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(v4.almacen.bd, "PRAGMA user_version"), "versión tras migrar")
            igual("5", Migraciones.VERSION_ACTUAL.toString(), "la versión actual es la 5")
            igual(antes, volcado(v4.almacen.bd), "todas las tablas anteriores quedan idénticas")
            igual("0", escalar(v4.almacen.bd, "SELECT count(*) FROM perfil_financiero"), "sin perfil: no se crea ninguno solo")
            igual("0", escalar(v4.almacen.bd, "SELECT count(*) FROM uso_sugerencia"), "sin contadores: no se crea ninguna fila sola")
            noConfigurado(v4, "tras migrar")
            // Los disparadores de inmutabilidad siguen ahí.
            val disparadores = v4.almacen.bd.rawQuery("SELECT name FROM sqlite_master WHERE type='trigger'", null)
                .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            igual(setOf("analisis_inmutable", "recomendacion_inmutable"), disparadores, "disparadores")
        }

        // Alcance D: la versión 5 solo añade los contadores de la sugerencia (solo números).
        caso("la migración 4 -> 5 conserva datos y perfil; los contadores rechazan valores incoherentes y viajan en el respaldo; uno anterior los deja en cero") { e ->
            e.contexto.deleteDatabase("p6.db")
            val v4 = e.abrir("p6.db", 4)
            poblar(v4)
            guardar(v4, perfil(vista = "SENCILLA", enfoque = "AHORRO"))
            val perfilAntes = perfilActual(v4)
            val antes = volcado(v4.almacen.bd)
            igual("4", escalar(v4.almacen.bd, "PRAGMA user_version"), "versión previa")
            afirmar(escalar(v4.almacen.bd, "SELECT name FROM sqlite_master WHERE name='uso_sugerencia'") == null) { "no debía existir en la versión 4" }
            v4.almacen.close()

            val v5 = e.abrir("p6.db")
            igual(antes, volcado(v5.almacen.bd), "los datos anteriores quedan idénticos")
            igual(perfilAntes, perfilActual(v5), "el perfil queda idéntico")
            val bd = v5.almacen.bd
            lanza<SQLiteConstraintException>("más aceptadas que mostradas") { bd.execSQL("INSERT INTO uso_sugerencia VALUES (1,5,2,3)") }
            lanza<SQLiteConstraintException>("más mostradas que movimientos") { bd.execSQL("INSERT INTO uso_sugerencia VALUES (1,1,2,0)") }
            lanza<SQLiteConstraintException>("negativo") { bd.execSQL("INSERT INTO uso_sugerencia VALUES (1,-1,-1,-1)") }
            lanza<SQLiteConstraintException>("texto en un contador") { bd.execSQL("INSERT INTO uso_sugerencia VALUES (1,'concepto',0,0)") }
            bd.execSQL("INSERT INTO uso_sugerencia VALUES (1,7,4,3)")

            val archivo = exportarA(v5, e, "p6")
            igual(1, Respaldo.interpretar(archivo).contenido.conteo("uso_sugerencia"), "el archivo trae los contadores")
            val destino = e.nueva("p6b.db")
            val st = abrirArchivo(destino, "p6")
            igual(Fase.VALIDADO, st.fase, "validado: ${st.mensaje}")
            igual(Fase.RESTAURADO, destino.respaldo.confirmarRestauracion(st.huella!!).fase, "restaurado")
            igual("7|4|3", escalar(destino.almacen.bd, "SELECT con_concepto || '|' || mostradas || '|' || aceptadas FROM uso_sugerencia"), "contadores restaurados")

            // Un respaldo de esquema 4 no trae contadores: al restaurarlo quedan en cero.
            val actual = destino.transacciones.lectura("prueba") { Respaldo.leer(destino.almacen.bd) }
            val sinContadores = Respaldo.Contenido(actual.tablas.filterKeys { it in Respaldo.tablasDe(4) }, actual.secuencias)
            e.archivos.archivos[uri("p6-v4").toString()] = Respaldo.serializar(sinContadores, 4, e.reloj.instant())
            val st4 = abrirArchivo(destino, "p6-v4")
            igual(Fase.VALIDADO, st4.fase, "validado v4: ${st4.mensaje}")
            igual(Fase.RESTAURADO, destino.respaldo.confirmarRestauracion(st4.huella!!).fase, "restaurado v4")
            igual("0", escalar(destino.almacen.bd, "SELECT count(*) FROM uso_sugerencia"), "sin contadores tras restaurar un respaldo anterior")
            igual(perfilAntes, perfilActual(destino), "el perfil del respaldo v4 se restaura")
        }

        caso("el perfil sobrevive a un reinicio y un segundo PUT lo reemplaza entero conservando la fecha de creación") { e ->
            val s = e.nueva("p1.db")
            noConfigurado(s, "base nueva")
            guardar(s, perfil(vista = "SENCILLA", enfoque = "AHORRO"))
            val primero = perfilActual(s)
            s.almacen.close()

            val s2 = e.abrir("p1.db")
            igual(primero, perfilActual(s2), "tras reiniciar es el mismo perfil")
            guardar(s2, perfil(deudas = false, reserva = false, analisis = false, inversiones = true, explicacion = "SOLO_ALERTAS"))
            val segundo = perfilActual(s2)
            igual("DETALLADA", segundo["vista"], "reemplazo completo: vuelve a lo enviado")
            igual("COMPLETO", segundo["enfoque"], "enfoque reemplazado")
            igual(false, segundo["moduloDeudas"], "deudas apagadas")
            igual(true, segundo["moduloInversiones"], "inversiones activadas")
            igual(primero["creadoEn"], segundo["creadoEn"], "creadoEn se conserva")
            igual("1", escalar(s2.almacen.bd, "SELECT count(*) FROM perfil_financiero"), "una sola fila")
        }

        caso("valores inválidos, propiedades desconocidas y reglas se rechazan sin guardar nada") { e ->
            val s = e.nueva("p2.db")
            val u = perfil()
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("usuarioId" to 2)), 400, "CUERPO_INVALIDO", "usuarioId")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("moduloMetas" to true)), 400, "CUERPO_INVALIDO", "metas")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("enfoque" to "TODO")), 400, "CUERPO_INVALIDO", "enfoque inexistente")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("vista" to "sencilla")), 400, "CUERPO_INVALIDO", "minúsculas")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("explicacion" to 7)), 400, "CUERPO_INVALIDO", "tipo equivocado")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("moduloReserva" to "si")), 400, "CUERPO_INVALIDO", "booleano equivocado")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u + ("enfoque" to null)), 400, "VALIDACION_FALLIDA", "nulo")
            esperar(llamar(s, "PUT", "/api/v1/perfil", u - "moduloAnalisis"), 400, "VALIDACION_FALLIDA", "falta un campo")
            esperar(llamar(s, "PUT", "/api/v1/perfil", emptyMap()), 400, "VALIDACION_FALLIDA", "vacío")
            // Reglas de negocio.
            esperar(llamar(s, "PUT", "/api/v1/perfil", perfil(gastos = false, analisis = false)), 422, "MODULO_GASTOS_OBLIGATORIO", "gastos no se desactiva")
            esperar(llamar(s, "PUT", "/api/v1/perfil", perfil(deudas = false)), 422, "ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", "análisis sin deudas")
            esperar(llamar(s, "PUT", "/api/v1/perfil", perfil(reserva = false)), 422, "ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", "análisis sin reserva")
            esperar(llamar(s, "PUT", "/api/v1/perfil", perfil(deudas = false, reserva = false)), 422, "ANALISIS_REQUIERE_DEUDAS_Y_RESERVA", "análisis sin ambas")
            noConfigurado(s, "tras los rechazos")
            igual("0", escalar(s.almacen.bd, "SELECT count(*) FROM perfil_financiero"), "no se guardó nada")
            // Análisis apagado con Deudas y Reserva apagadas SÍ es válido.
            guardar(s, perfil(deudas = false, reserva = false, analisis = false))
            // La base también defiende las dos reglas (defensa adicional).
            val bd = s.almacen.bd
            bd.execSQL("DELETE FROM perfil_financiero")
            val insertar = { gastos: Int, deudas: Int, analisis: Int ->
                bd.execSQL(
                    "INSERT INTO perfil_financiero VALUES (1,'COMPLETO','DETALLADA','UNA_ACCION',$gastos,$deudas,1,0,$analisis," +
                        "'2026-11-03T19:00:00.000000Z','2026-11-03T19:00:00.000000Z')",
                )
            }
            lanza<SQLiteConstraintException>("gastos apagado en la base") { insertar(0, 1, 0) }
            lanza<SQLiteConstraintException>("análisis sin deudas en la base") { insertar(1, 0, 1) }
            insertar(1, 1, 1)
        }

        caso("un respaldo del esquema actual incluye el perfil y lo restaura exacto; el de otra base con otro perfil lo reemplaza") { e ->
            val origen = e.nueva("p3a.db")
            val analisis = poblar(origen)
            guardar(origen, perfil(vista = "SENCILLA", enfoque = "RESERVA", explicacion = "UNA_ACCION", inversiones = true))
            val esperadoPerfil = perfilActual(origen)
            val esperado = fotografia(origen, analisis)
            val archivo = exportarA(origen, e, "p3")
            val interpretado = Respaldo.interpretar(archivo)
            igual(Migraciones.VERSION_ACTUAL, interpretado.esquema, "esquema del archivo")
            igual(1, interpretado.contenido.conteo("perfil_financiero"), "el archivo trae el perfil")

            val destino = e.nueva("p3b.db")
            guardar(destino, perfil(vista = "DETALLADA", enfoque = "DEUDAS", deudas = true, analisis = false))
            val st = abrirArchivo(destino, "p3")
            igual(Fase.VALIDADO, st.fase, "validado: ${st.mensaje}")
            igual(Fase.RESTAURADO, destino.respaldo.confirmarRestauracion(st.huella!!).fase, "restaurado")
            igual(esperadoPerfil, perfilActual(destino), "el perfil restaurado es idéntico (incluidas las fechas)")
            igual(esperado, fotografia(destino, analisis), "los datos restaurados no cambian")
        }

        caso("un respaldo v3 se restaura sin perfil: quita el perfil existente y vuelve al comportamiento actual") { e ->
            val origen = e.nueva("p4a.db")
            val analisis = poblar(origen)
            val esperado = fotografia(origen, analisis)
            val actual = origen.transacciones.lectura("prueba") { Respaldo.leer(origen.almacen.bd) }
            // Un respaldo de la versión 3 no trae la tabla del perfil: se arma con las tablas de la v3 y esquema 3.
            val v3 = Respaldo.Contenido(actual.tablas.filterKeys { it in Respaldo.tablasDe(3) }, actual.secuencias)
            val bytesV3 = Respaldo.serializar(v3, 3, e.reloj.instant())
            igual(3, Respaldo.interpretar(bytesV3).esquema, "el archivo es de esquema 3")
            e.archivos.archivos[uri("p4").toString()] = bytesV3

            val destino = e.nueva("p4b.db")
            guardar(destino, perfil(vista = "SENCILLA", enfoque = "AHORRO", deudas = false, reserva = false, analisis = false))
            val st = abrirArchivo(destino, "p4")
            igual(Fase.VALIDADO, st.fase, "validado: ${st.mensaje}")
            igual(Fase.RESTAURADO, destino.respaldo.confirmarRestauracion(st.huella!!).fase, "restaurado")
            noConfigurado(destino, "tras restaurar un respaldo v3")
            igual("0", escalar(destino.almacen.bd, "SELECT count(*) FROM perfil_financiero"), "sin fila")
            igual(esperado, fotografia(destino, analisis), "los datos del respaldo v3 se restauran completos")
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(destino.almacen.bd, "PRAGMA user_version"), "la base sigue en el esquema actual")
            // Y se puede configurar un perfil después.
            guardar(destino, perfil())
            igual(true, perfilActual(destino)["moduloAnalisis"], "perfil nuevo tras restaurar")
        }

        caso("el mismo análisis produce resultados idénticos con distintos perfiles (el perfil no toca ningún cálculo)") { e ->
            val s = e.nueva("p5.db")
            poblar(s)
            fun analizar(): Any? {
                val r = llamar(s, "POST", "/api/v1/periodos/2026-10/analisis")
                esperar(r, 201, contexto = "analizar")
                return sinVolatiles(r.cuerpo)
            }
            val sinPerfil = analizar()
            guardar(s, perfil(vista = "SENCILLA", enfoque = "AHORRO", explicacion = "SOLO_ALERTAS"))
            val sencillo = analizar()
            guardar(s, perfil(deudas = false, reserva = false, analisis = false, inversiones = true, enfoque = "CONTROL_GASTOS"))
            val apagado = analizar()
            afirmar(sinPerfil is Map<*, *> && (sinPerfil["recomendaciones"] as List<*>).isNotEmpty()) { "el análisis debe traer recomendaciones" }
            igual(sinPerfil, sencillo, "con perfil sencillo")
            igual(sinPerfil, apagado, "con módulos apagados")
        }
    }
}
