package com.finsana.app.autopruebas

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.finsana.app.Servicios
import com.finsana.app.datos.Migraciones
import com.finsana.app.datos.TransaccionRevertidaException
import com.finsana.app.json.Json
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import com.finsana.shared.domain.RecursoNoEncontradoException
import java.io.IOException
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Bloque 2: patrimonio sobre SQLite REAL. Cubre esquema y migración inicial, claves foráneas, restricciones, decimales exactos,
 * persistencia tras reiniciar, la política transaccional con el motor real (rollback, rollback-only, lectura y escritura),
 * aislamiento por propietario, la posición actual y el contrato HTTP de punta a punta por el puente.
 */
object SuitePatrimonio {

    private val T0 = "2026-11-03T19:00:00.000000Z"

    private fun contar(s: Servicios, tabla: String): Long =
        s.almacen.bd.rawQuery("SELECT count(*) FROM $tabla", null).use { it.moveToFirst(); it.getLong(0) }

    private fun escalar(bd: SQLiteDatabase, sql: String): String? =
        bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun dinero(v: String) = BigDecimal(v)

    private fun activo(nombre: String = "Cuenta", tipo: TipoActivo = TipoActivo.LIQUIDO, valor: String = "100.00") = DatosActivo(nombre, tipo, dinero(valor))

    private fun deuda(nombre: String = "Tarjeta", saldo: String = "1000.00", cuota: String = "100.00", activa: Boolean = true, tasa: String? = null) =
        DatosDeuda(nombre, TipoDeuda.TARJETA_CREDITO, dinero(saldo), dinero(cuota), tasa?.let { dinero(it) }, activa)

    private fun insertarDeuda(
        bd: SQLiteDatabase, usuario: Any = "1", nombre: String = "d", tipo: String = "OTRA", saldo: String = "1.00", pago: String = "1.00",
        tasa: String? = null, activa: Int = 1, creado: String = T0, actualizado: String = T0,
    ) = bd.execSQL(
        "INSERT INTO deuda (usuario_id, nombre, tipo, saldo_actual, pago_mensual, tasa_interes_anual, activa, creado_en, actualizado_en) VALUES (?,?,?,?,?,?,?,?,?)",
        arrayOf(usuario, nombre, tipo, saldo, pago, tasa, activa, creado, actualizado),
    )

    fun suite(): Suite = Suite("Patrimonio").apply {

        // ---------------------------------------------------------------------------------------------- esquema y migración
        caso("la migración inicial crea el esquema, la versión, el usuario local y activa las claves foráneas") { e ->
            val s = e.nueva("a1.db")
            val bd = s.almacen.bd
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(bd, "PRAGMA user_version"), "user_version")
            igual("1", escalar(bd, "PRAGMA foreign_keys"), "claves foráneas activas")
            val tablas = bd.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null)
                .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            igual(setOf("usuario", "deuda", "activo", "pasivo", "registro_mensual", "saldo_periodo", "movimiento", "analisis_financiero", "recomendacion", "perfil_financiero", "uso_sugerencia"), tablas, "tablas")
            igual("Yo", escalar(bd, "SELECT nombre FROM usuario WHERE id = 1"), "usuario local")
            igual("FULL", mapOf("0" to "OFF", "1" to "NORMAL", "2" to "FULL", "3" to "EXTRA")[escalar(bd, "PRAGMA synchronous")], "durabilidad")
        }

        caso("una base de una versión más nueva que la app se rechaza sin tocarla") { e ->
            val s = e.nueva("a2.db")
            s.activoService.crear(1, activo("Caja"))
            val ruta = e.contexto.getDatabasePath("a2.db").path
            s.almacen.close()
            SQLiteDatabase.openDatabase(ruta, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
            lanza<IllegalStateException>("abrir una base más nueva") { e.abrir("a2.db").almacen.bd }
            SQLiteDatabase.openDatabase(ruta, null, SQLiteDatabase.OPEN_READONLY).use {
                igual("99", escalar(it, "PRAGMA user_version"), "la versión no se modificó")
                igual("Caja", escalar(it, "SELECT nombre FROM activo"), "los datos siguen ahí")
            }
        }

        // Regresión de la etapa 2.1: el único cambio compartido es un parámetro OPCIONAL del manejador de errores. Sin él, la app personal conserva
        // el comportamiento por omisión de Android, que ante un archivo CORRUPTO lo borra y lo recrea vacío (riesgo conocido, no cambia aquí).
        caso("Almacen sin manejador inyectado conserva el comportamiento por omisión ante corrupción y no tiene tabla de marca") { e ->
            val nombre = "a3.db"
            val archivo = e.contexto.getDatabasePath(nombre)
            e.contexto.deleteDatabase(nombre)
            archivo.parentFile?.mkdirs()
            archivo.writeBytes(ByteArray(8192) { (it % 251).toByte() })
            val s = e.abrir(nombre) // sin manejador: el de Android borra el archivo corrupto y crea uno nuevo
            val bd = s.almacen.bd
            igual(Migraciones.VERSION_ACTUAL.toString(), escalar(bd, "PRAGMA user_version"), "base recreada con el esquema actual")
            igual("1", escalar(bd, "SELECT count(*) FROM usuario"), "solo el usuario local (base vacía de datos)")
            igual("0", escalar(bd, "SELECT count(*) FROM sqlite_master WHERE name = 'propiedad_cuenta'"), "la base de la app personal no tiene la tabla de marca")
            igual("0", escalar(bd, "SELECT count(*) FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'propiedad_cuenta%'"), "ni sus disparadores")
        }

        // ---------------------------------------------------------------------------------------------- restricciones
        caso("las claves foráneas rechazan un propietario inexistente y el borrado del usuario arrastra sus datos") { e ->
            val s = e.nueva("b1.db")
            val bd = s.almacen.bd
            lanza<SQLiteConstraintException>("deuda de un usuario inexistente") { insertarDeuda(bd, usuario = "99") }
            bd.execSQL("INSERT INTO usuario (id, email, nombre, creado_en) VALUES (2, 'otro@x', 'Otro', '2026-01-01')")
            s.activoService.crear(2, activo("De otro"))
            igual(1L, contar(s, "activo"), "activo del usuario 2")
            bd.execSQL("DELETE FROM usuario WHERE id = 2")
            igual(0L, contar(s, "activo"), "ON DELETE CASCADE")
        }

        caso("las restricciones CHECK rechazan importes mal formados, nombres inválidos, tipos desconocidos y reservas no líquidas") { e ->
            val s = e.nueva("b2.db")
            val bd = s.almacen.bd
            listOf("-1.00", "1e5", "1.2.3", "", "abc", " 1.00", "1.00 ").forEach { malo ->
                lanza<SQLiteConstraintException>("importe '$malo'") { insertarDeuda(bd, saldo = malo) }
            }
            lanza<SQLiteConstraintException>("tasa mal formada") { insertarDeuda(bd, tasa = "-5") }
            lanza<SQLiteConstraintException>("nombre vacío") { insertarDeuda(bd, nombre = "   ") }
            lanza<SQLiteConstraintException>("nombre de 121 caracteres") { insertarDeuda(bd, nombre = "x".repeat(121)) }
            lanza<SQLiteConstraintException>("tipo desconocido") { insertarDeuda(bd, tipo = "OTRO_TIPO") }
            lanza<SQLiteConstraintException>("activa fuera de 0 y 1") { insertarDeuda(bd, activa = 2) }
            lanza<SQLiteConstraintException>("instante mal formado") { insertarDeuda(bd, creado = "2026-11-03") }
            lanza<SQLiteConstraintException>("reserva en un activo que no es líquido") {
                bd.execSQL("INSERT INTO activo (usuario_id, nombre, tipo, valor, es_reserva_emergencia, creado_en, actualizado_en) VALUES (1,'c','INMUEBLE','1.00',1,'$T0','$T0')")
            }
            insertarDeuda(bd, saldo = "123456789012.99", tasa = "9999.99") // el límite válido sí entra
            igual(1L, contar(s, "deuda"), "solo la fila válida")
        }

        // ---------------------------------------------------------------------------------------------- decimales y fechas
        caso("el dinero se guarda como texto decimal exacto y las sumas no pierden precisión") { e ->
            val s = e.nueva("c1.db")
            s.activoService.crear(1, activo("Grande", valor = "999999999999.99"))
            s.activoService.crear(1, activo("Uno", valor = "0.10"))
            s.activoService.crear(1, activo("Dos", valor = "0.20"))
            val bd = s.almacen.bd
            igual("text", escalar(bd, "SELECT typeof(valor) FROM activo WHERE nombre='Grande'"), "tipo almacenado")
            igual("999999999999.99", escalar(bd, "SELECT valor FROM activo WHERE nombre='Grande'"), "valor máximo sin pérdida")
            igual("0.10", escalar(bd, "SELECT valor FROM activo WHERE nombre='Uno'"), "0.10 conserva sus decimales")
            igual(BigDecimal("1000000000000.29"), s.posicion.actual(1).posicion.activosTotales, "suma exacta")
            val pequena = e.nueva("c1b.db")
            pequena.activoService.crear(1, activo("Uno", valor = "0.10"))
            pequena.activoService.crear(1, activo("Dos", valor = "0.20"))
            igual(BigDecimal("0.30"), pequena.posicion.actual(1).posicion.activosTotales, "0.10 + 0.20 = 0.30 (con double sería 0.30000000000000004)")
        }

        caso("los instantes se guardan con 6 decimales fijos, en UTC y en orden cronológico") { e ->
            val s = e.nueva("c2.db")
            s.activoService.crear(1, activo("A"))
            val creado = escalar(s.almacen.bd, "SELECT creado_en FROM activo")!!
            igual(27, creado.length, "longitud fija")
            igual("2026-11-03T19:00:00.000000Z", creado, "instante de negocio (reloj fijo)")
            val antes = com.finsana.app.datos.Formatos.instante(Instant.parse("2026-11-03T19:00:00Z"))
            val despues = com.finsana.app.datos.Formatos.instante(Instant.parse("2026-11-03T19:00:00.5Z"))
            afirmar(antes < despues) { "el orden alfabético debe ser el cronológico ($antes vs $despues)" }
        }

        // ---------------------------------------------------------------------------------------------- persistencia
        caso("los datos sobreviven a cerrar y volver a abrir la base (reinicio de la app)") { e ->
            val s = e.nueva("d1.db")
            val a = s.activoService.crear(1, activo("Ahorro", valor = "2500.50"))
            s.activoService.definirReservaEmergencia(1, a.id, true)
            val d = s.deudaService.crear(1, deuda("Auto", saldo = "9000.00", cuota = "450.25", tasa = "12.50"))
            s.deudaService.actualizarSaldo(1, d.id, dinero("8500.00"))
            val p = s.pasivoService.crear(1, DatosPasivo("Préstamo familiar", dinero("300.00")))
            s.almacen.close()

            val r = e.abrir("d1.db")
            igual(listOf(a.copy(esReservaEmergencia = true)), r.activoService.listar(1), "activos tras reabrir")
            igual(dinero("8500.00"), r.deudaService.obtener(1, d.id).saldoActual, "saldo actualizado")
            igual(dinero("12.50"), r.deudaService.obtener(1, d.id).tasaInteresAnual, "tasa")
            igual(listOf(p), r.pasivoService.listar(1), "pasivos tras reabrir")
            igual(a.id, r.activoService.crear(1, activo("Otro")).id - 1, "los identificadores siguen su secuencia")
        }

        // ---------------------------------------------------------------------------------------------- transacciones reales
        caso("una escritura confirmada es visible y lo escrito dentro de una transacción se lee dentro de ella") { e ->
            val s = e.nueva("e1.db")
            s.transacciones.escritura("x") {
                s.activos.crear(1, activo("Dentro"), Instant.parse("2026-11-03T19:00:00Z"))
                igual(1, s.transacciones.lectura("leer") { s.activos.listar(1).size }, "lectura unida ve lo escrito")
            }
            igual(1L, contar(s, "activo"), "confirmada")
        }

        caso("RuntimeException y Error revierten todas las escrituras de la transacción") { e ->
            val s = e.nueva("e2.db")
            val re = lanza<IllegalStateException>("RuntimeException") {
                s.transacciones.escritura("x") {
                    s.activoService.crear(1, activo("A"))
                    s.pasivoService.crear(1, DatosPasivo("P", dinero("1.00")))
                    throw IllegalStateException("falla")
                }
            }
            igual("falla", re.message, "se relanza la misma excepción")
            lanza<AssertionError>("Error") {
                s.transacciones.escritura("x") { s.activoService.crear(1, activo("B")); throw AssertionError("error") }
            }
            igual(0L, contar(s, "activo"), "activos")
            igual(0L, contar(s, "pasivo"), "pasivos")
            s.activoService.crear(1, activo("Despues"))
            igual(1L, contar(s, "activo"), "la siguiente transacción funciona")
        }

        caso("una excepción comprobada confirma lo escrito y se relanza la misma instancia") { e ->
            val s = e.nueva("e3.db")
            val original = IOException("comprobada")
            val lanzada = lanza<IOException>("comprobada") { s.transacciones.escritura("x") { s.activoService.crear(1, activo("A")); throw original } }
            afirmar(lanzada === original) { "no es la misma instancia" }
            igual(1L, contar(s, "activo"), "se confirmó")
        }

        caso("un fallo en un bloque unido, aunque se capture, deja la exterior en rollback-only y no queda nada") { e ->
            val s = e.nueva("e4.db")
            lanza<TransaccionRevertidaException>("rollback-only") {
                s.transacciones.escritura("externa") {
                    s.activoService.crear(1, activo("Escrito antes"))
                    runCatching { s.transacciones.escritura("interna") { s.pasivoService.crear(1, DatosPasivo("P", dinero("1.00"))); error("falla interna") } }
                    s.activoService.crear(1, activo("Escrito despues")) // la exterior sigue ejecutándose...
                }
            }
            igual(0L, contar(s, "activo"), "ningún activo") // ...pero NADA se confirma
            igual(0L, contar(s, "pasivo"), "ningún pasivo")
        }

        caso("una escritura dentro de una lectura falla siempre, no escribe nada y deja la conexión usable") { e ->
            val s = e.nueva("e5.db")
            lanza<SQLiteException>("INSERT dentro de lectura") {
                s.transacciones.lectura("externa") { s.activoService.crear(1, activo("No debe quedar")) }
            }
            igual(0L, contar(s, "activo"), "no se escribió")
            // También las modificaciones (el caso que en el backend se descartaba en silencio, H5): ahora fallan y no cambian nada.
            val a = s.activoService.crear(1, activo("Original", valor = "10.00"))
            lanza<SQLiteException>("UPDATE dentro de lectura") {
                s.transacciones.lectura("externa") { s.activoService.editar(1, a.id, com.finsana.finanzas.domain.EdicionActivo("Cambiado", dinero("99.00"))) }
            }
            igual("Original", s.activoService.obtener(1, a.id).nombre, "el UPDATE no cambió nada")
            lanza<SQLiteException>("DELETE dentro de lectura") { s.transacciones.lectura("externa") { s.activoService.eliminar(1, a.id) } }
            igual(1L, contar(s, "activo"), "el DELETE no borró nada")
            igual("0", escalar(s.almacen.bd, "PRAGMA query_only"), "el modo de solo lectura se apagó")
            s.activoService.crear(1, activo("Ya se puede escribir"))
            igual(2L, contar(s, "activo"), "la siguiente escritura funciona")
        }

        caso("una violación de clave foránea dentro de la transacción revierte las escrituras anteriores") { e ->
            val s = e.nueva("e6.db")
            lanza<SQLiteConstraintException>("clave foránea") {
                s.transacciones.escritura("x") {
                    s.activoService.crear(1, activo("Se revierte"))
                    insertarDeuda(s.almacen.bd, usuario = "99")
                }
            }
            igual(0L, contar(s, "activo"), "el activo se revirtió")
        }

        casoFueraDelHilo("el acceso a los datos desde otro hilo falla de inmediato (protocolo del hilo único)") { e ->
            val s = com.finsana.app.transporte.EjecutorDatos.hilo.submit<Servicios> { e.nueva("e7.db") }.get()
            val error = arrayOfNulls<Throwable>(2)
            val h1 = Thread { runCatching { s.activoService.listar(1) }.onFailure { error[0] = it } }
            val h2 = Thread { runCatching { s.almacen.bd }.onFailure { error[1] = it } }
            listOf(h1, h2).forEach { it.start(); it.join() }
            afirmar(error[0] is IllegalStateException) { "servicio desde otro hilo: ${error[0]}" }
            afirmar(error[1] is IllegalStateException) { "base desde otro hilo: ${error[1]}" }
        }

        casoFueraDelHilo("muchas peticiones simultáneas por el ejecutor de datos se serializan sin perder ni mezclar datos") { e ->
            val s = com.finsana.app.transporte.EjecutorDatos.hilo.submit<Servicios> { e.nueva("e8.db") }.get()
            val hilos = 8
            val porHilo = 25
            val listos = CountDownLatch(hilos)
            val arranque = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(hilos)
            val fallos = java.util.concurrent.atomic.AtomicInteger()
            repeat(hilos) { h ->
                pool.execute {
                    arranque.await()
                    repeat(porHilo) { i ->
                        // Igual que PuenteWeb: cada mensaje se entrega al hilo de datos.
                        val ok = com.finsana.app.transporte.EjecutorDatos.hilo.submit<Boolean> {
                            llamar(s, "POST", "/api/v1/pasivos", mapOf("nombre" to "p$h-$i", "monto" to "1.00")).estado == 201
                        }.get()
                        if (!ok) fallos.incrementAndGet()
                    }
                    listos.countDown()
                }
            }
            arranque.countDown()
            afirmar(listos.await(60, TimeUnit.SECONDS)) { "las peticiones no terminaron a tiempo" }
            pool.shutdown()
            igual(0, fallos.get(), "peticiones fallidas")
            val total = com.finsana.app.transporte.EjecutorDatos.hilo.submit<Long> { contar(s, "pasivo") }.get()
            igual((hilos * porHilo).toLong(), total, "pasivos guardados")
        }

        // ---------------------------------------------------------------------------------------------- aislamiento y posición
        caso("un usuario no ve, edita ni elimina los datos de otro (ajeno e inexistente son indistinguibles)") { e ->
            val s = e.nueva("f1.db")
            s.almacen.bd.execSQL("INSERT INTO usuario (id, email, nombre, creado_en) VALUES (2, 'otro@x', 'Otro', '2026-01-01')")
            val a = s.activoService.crear(1, activo("Mio"))
            val d = s.deudaService.crear(1, deuda("Mia"))
            val p = s.pasivoService.crear(1, DatosPasivo("Mio", dinero("5.00")))
            igual(null, s.activos.buscar(2, a.id), "buscar activo ajeno")
            igual(emptyList(), s.activos.listar(2), "listar ajenos")
            igual(null, s.activos.editar(2, a.id, com.finsana.finanzas.domain.EdicionActivo("x", dinero("1.00")), Instant.now()), "editar ajeno")
            igual(false, s.activos.eliminar(2, a.id), "eliminar ajeno")
            igual(false, s.deudas.actualizarSaldo(2, d.id, dinero("1.00"), Instant.now()), "saldo de deuda ajena")
            igual(null, s.pasivos.buscar(2, p.id), "buscar pasivo ajeno")
            lanza<RecursoNoEncontradoException>("servicio sobre un recurso ajeno") { s.deudaService.obtener(2, d.id) }
            igual(dinero("0"), s.posicion.actual(2).posicion.activosTotales, "la posición del otro no incluye mis datos")
            igual(a, s.activos.buscar(1, a.id), "yo sí lo veo")
        }

        caso("la posición actual suma exacto, excluye deudas inactivas y ubica la reserva dentro de los líquidos") { e ->
            val s = e.nueva("g1.db")
            val caja = s.activoService.crear(1, activo("Caja", TipoActivo.LIQUIDO, "1000.00"))
            s.activoService.definirReservaEmergencia(1, caja.id, true)
            s.activoService.crear(1, activo("Fondo", TipoActivo.INVERSION, "500.00"))
            s.activoService.crear(1, activo("Casa", TipoActivo.INMUEBLE, "3000.00"))
            s.deudaService.crear(1, deuda("Tarjeta", "200.00", "50.00", activa = true))
            s.deudaService.crear(1, deuda("Vieja", "999.00", "99.00", activa = false))
            s.pasivoService.crear(1, DatosPasivo("Prestamo", dinero("70.00")))
            val actual = s.posicion.actual(1)
            val p = actual.posicion
            igual(dinero("4500.00"), p.activosTotales, "activos totales")
            igual(dinero("1000.00"), p.activosLiquidos, "líquidos")
            igual(dinero("500.00"), p.inversiones, "inversiones")
            igual(dinero("1000.00"), p.reservaEmergencia, "reserva")
            igual(dinero("200.00"), p.saldoDeudas, "saldo de deudas activas")
            igual(dinero("50.00"), p.cuotasPrevistas, "cuotas previstas")
            igual(dinero("70.00"), p.pasivosRegistrados, "pasivos registrados")
            igual(Instant.parse("2026-11-03T19:00:00Z"), actual.actualizadoMasAntiguo, "dato más antiguo")
        }

        caso("sin datos la posición es cero y no hay fecha de actualización") { e ->
            val s = e.nueva("g2.db")
            val actual = s.posicion.actual(1)
            igual(dinero("0"), actual.posicion.activosTotales, "activos totales")
            igual(null, actual.actualizadoMasAntiguo, "sin fecha")
        }

        // ---------------------------------------------------------------------------------------------- contrato HTTP por el puente
        caso("activos: alta, lectura, edición, reserva y baja por el puente, con el formato del backend") { e ->
            val s = e.nueva("h1.db")
            val creado = llamar(s, "POST", "/api/v1/activos", mapOf("nombre" to "Caja", "tipo" to "LIQUIDO", "valor" to "1500"))
            igual(201, creado.estado, "alta")
            igual("1500.00", creado.mapa["valor"], "el importe viaja con 2 decimales como cadena")
            igual(false, creado.mapa["esReservaEmergencia"], "reserva inicial")
            val id = (creado.mapa["id"] as BigDecimal).toLong()
            val lista = llamar(s, "GET", "/api/v1/activos")
            igual(1, lista.lista.size, "lista")
            val editado = llamar(s, "PUT", "/api/v1/activos/$id", mapOf("nombre" to "Caja chica", "valor" to "20.5"))
            igual("20.50", editado.mapa["valor"], "edición")
            igual(true, llamar(s, "PUT", "/api/v1/activos/$id/reserva-emergencia", mapOf("esReserva" to true)).mapa["esReservaEmergencia"], "reserva")
            igual(204, llamar(s, "DELETE", "/api/v1/activos/$id").estado, "baja")
            igual(404, llamar(s, "GET", "/api/v1/activos/$id").estado, "ya no existe")
            igual("RECURSO_NO_ENCONTRADO", llamar(s, "GET", "/api/v1/activos/$id").codigo, "código")
        }

        caso("deudas: alta, filtro por activa, edición, saldo explícito y errores de validación") { e ->
            val s = e.nueva("h2.db")
            val d = llamar(s, "POST", "/api/v1/deudas", mapOf("nombre" to "Tarjeta", "tipo" to "TARJETA_CREDITO", "saldoActual" to "1000", "pagoMensual" to "150.5", "tasaInteresAnual" to "36"))
            igual(201, d.estado, "alta")
            igual(true, d.mapa["activa"], "activa por omisión")
            igual("36.00", d.mapa["tasaInteresAnual"], "tasa")
            val id = (d.mapa["id"] as BigDecimal).toLong()
            llamar(s, "POST", "/api/v1/deudas", mapOf("nombre" to "Vieja", "tipo" to "OTRA", "saldoActual" to "0", "pagoMensual" to "0", "activa" to false))
            igual(1, llamar(s, "GET", "/api/v1/deudas?activa=true").lista.size, "solo activas")
            igual(2, llamar(s, "GET", "/api/v1/deudas").lista.size, "todas")
            igual(400, llamar(s, "GET", "/api/v1/deudas?activa=quizas").estado, "parámetro inválido")
            val saldo = llamar(s, "PATCH", "/api/v1/deudas/$id/saldo", mapOf("saldo" to "875.25"))
            igual("875.25", saldo.mapa["saldoActual"], "saldo")
            val edit = llamar(s, "PUT", "/api/v1/deudas/$id", mapOf("nombre" to "Tarjeta B", "tipo" to "TARJETA_CREDITO", "pagoMensual" to "100", "activa" to false))
            igual(false, edit.mapa["activa"], "desactivada")
            igual("875.25", edit.mapa["saldoActual"], "la edición no toca el saldo")
            igual(null, edit.mapa["tasaInteresAnual"], "tasa nula si no se envía")

            val mala = llamar(s, "POST", "/api/v1/deudas", mapOf("nombre" to "  ", "tipo" to "TARJETA_CREDITO", "saldoActual" to "-5", "pagoMensual" to "1.234"))
            igual(400, mala.estado, "validación")
            igual("VALIDACION_FALLIDA", mala.codigo, "código")
            val campos = (mala.mapa["detalles"] as List<*>).map { (it as Map<*, *>)["campo"] to (it as Map<*, *>)["mensaje"] }.toSet()
            igual(
                setOf("nombre" to "es obligatorio", "saldoActual" to "no puede ser negativo", "pagoMensual" to "admite hasta 12 enteros y 2 decimales"),
                campos, "un detalle por campo",
            )
            igual("CUERPO_INVALIDO", llamar(s, "POST", "/api/v1/deudas", mapOf("nombre" to "x", "tipo" to "NO_EXISTE", "saldoActual" to "1", "pagoMensual" to "1")).codigo, "enumeración inexistente")
            igual("CUERPO_INVALIDO", llamar(s, "POST", "/api/v1/deudas", mapOf("nombre" to "x", "tipo" to "OTRA", "saldoActual" to "1", "pagoMensual" to "1", "usuarioId" to 7)).codigo, "propiedad no permitida (usuarioId)")
        }

        caso("pasivos y errores: 404 de ajenos, 422 de reglas de negocio, 400 de identificadores y rutas que no existen") { e ->
            val s = e.nueva("h3.db")
            val p = llamar(s, "POST", "/api/v1/pasivos", mapOf("nombre" to "Préstamo", "monto" to "300"))
            igual(201, p.estado, "alta")
            val id = (p.mapa["id"] as BigDecimal).toLong()
            igual("300.00", llamar(s, "PUT", "/api/v1/pasivos/$id", mapOf("nombre" to "Préstamo", "monto" to "300")).mapa["monto"], "edición")
            igual(404, llamar(s, "PUT", "/api/v1/pasivos/9999", mapOf("nombre" to "x", "monto" to "1")).estado, "editar inexistente")
            igual(400, llamar(s, "GET", "/api/v1/pasivos/abc").estado, "id no numérico")
            igual("PARAMETRO_INVALIDO", llamar(s, "GET", "/api/v1/pasivos/abc").codigo, "código")
            igual(404, llamar(s, "GET", "/api/v1/nada").estado, "ruta inexistente")
            igual(405, llamar(s, "PATCH", "/api/v1/pasivos").estado, "método no permitido")
            val inversion = llamar(s, "POST", "/api/v1/activos", mapOf("nombre" to "Fondo", "tipo" to "INVERSION", "valor" to "10"))
            val rid = (inversion.mapa["id"] as BigDecimal).toLong()
            val reserva = llamar(s, "PUT", "/api/v1/activos/$rid/reserva-emergencia", mapOf("esReserva" to true))
            igual(422, reserva.estado, "regla de negocio")
            igual("RESERVA_NO_LIQUIDA", reserva.codigo, "código de la regla")
            igual(204, llamar(s, "DELETE", "/api/v1/pasivos/$id").estado, "baja")
        }

        caso("las listas salen ordenadas por nombre, sin distinguir mayúsculas ni acentos, y por id al empatar") { e ->
            val s = e.nueva("h4.db")
            listOf("banco", "Árbol", "casa", "Banco").forEach { llamar(s, "POST", "/api/v1/pasivos", mapOf("nombre" to it, "monto" to "1")) }
            igual(listOf("Árbol", "banco", "Banco", "casa"), llamar(s, "GET", "/api/v1/pasivos").lista.map { (it as Map<*, *>)["nombre"] }, "orden")
        }
    }
}
