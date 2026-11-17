package com.finsana.app.cuentas.autopruebas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.finsana.app.Composicion
import com.finsana.app.api.ApiLocal
import com.finsana.app.api.ControlAbierto
import com.finsana.app.api.Respuesta
import com.finsana.app.api.Ruta
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.api.rutasAnalisis
import com.finsana.app.api.rutasBasicas
import com.finsana.app.api.rutasMovimientos
import com.finsana.app.api.rutasPatrimonio
import com.finsana.app.api.rutasPerfil
import com.finsana.app.api.rutasPeriodos
import com.finsana.app.api.rutasRequisitos
import com.finsana.app.api.rutasRespaldo
import com.finsana.app.cuentas.ControlPorLista
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.cuentas.CuentaCerradaException
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.FabricaServiciosDeCuenta
import com.finsana.app.cuentas.GestorCuentas
import com.finsana.app.cuentas.ServiciosDeCuenta
import com.finsana.app.cuentas.rutaPospuesto
import com.finsana.app.json.Json
import com.finsana.app.sesion.DespachadorDePuente
import com.finsana.app.sesion.SesionPrueba
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ProcesadorPuente
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.TipoActivo
import java.math.BigDecimal
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Autopruebas del emulador de la ETAPA 3 (sesión y cierre de cuenta) con SQLite real y el hilo de datos real. UIDs simulados; nunca se abre
 * `finsana.db`. Cada caso limpia SOLO los archivos de las identidades que creó y falla (sin limpiar) si encuentra restos previos de ellas.
 */
object SuiteSesion {

    private fun uid(n: Int) = "cccccccc-0000-4000-8000-%012d".format(n)

    private fun gestorReal(ctx: Context) = GestorCuentas(
        FabricaServiciosDeCuenta(ctx, Composicion.reloj, FabricaServiciosDeCuenta.bytesFcl(ctx), ControlRestrictivoPrueba.control, EjecutorDatos::exigirHilo),
        EjecutorDatos::exigirHilo,
    )

    /** Ejecuta en el hilo de datos y devuelve el resultado (o relanza el error). */
    private fun <T> enDatos(bloque: () -> T): T = try {
        EjecutorDatos.hilo.submit(Callable { bloque() }).get(30, TimeUnit.SECONDS)
    } catch (e: java.util.concurrent.ExecutionException) {
        throw e.cause ?: e
    }

    private fun peticion(metodo: String, url: String, cuerpo: Map<String, Any?>? = null) =
        Json.escribir(mapOf("id" to "n1", "metodo" to metodo, "url" to url, "cuerpo" to cuerpo?.let { Json.escribir(it) }))

    private fun estado(respuesta: String) = (Json.leer(respuesta) as Map<*, *>)["estado"].toString().toInt()

    private fun activo(nombre: String) = mapOf("nombre" to nombre, "tipo" to "LIQUIDO", "valor" to "10.00")

    private fun nombresDeActivos(ctx: Context, id: CuentaId): List<String> {
        val bd = SQLiteDatabase.openDatabase(directorioBases(ctx).resolve(id.nombreDeBase()).path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            return bd.rawQuery("SELECT nombre FROM activo ORDER BY id", null).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
        } finally {
            bd.close()
        }
    }

    private fun conLimpieza(ctx: Context, ids: List<CuentaId>, cuerpo: () -> Unit) {
        val prefijos = ids.map { it.nombreDeBase() }
        val restos = archivosConPrefijo(ctx, prefijos)
        if (restos.isNotEmpty()) throw FalloCuentas("hay restos previos de estas identidades de prueba (no se limpian): ${describirRestos(restos)}")
        try {
            cuerpo()
        } finally {
            borrarPrefijos(ctx, prefijos)
        }
    }

    fun casos(): List<CasoCuentas> = listOf(

        CasoCuentas("[Personalización] «pospuesto» es por apertura: no se hereda a otra cuenta ni a una reapertura, y cuerpo o parámetros se rechazan") { ctx ->
            val ana = CuentaId.de(uid(91))
            val beto = CuentaId.de(uid(92))
            conLimpieza(ctx, listOf(ana, beto)) {
                val gestor = gestorReal(ctx)
                val url = "/api/v1/personalizacion/pospuesto"
                val a = gestor.abrir(ana.uid).recursos()
                afirmar(!a.estado.estaPospuesto, { "una apertura nueva empieza sin posponer" })
                igual(400, estado(a.servicios.procesador.procesar(peticion("PUT", url, emptyMap()))), "cuerpo vacío {}")
                igual(400, estado(a.servicios.procesador.procesar(peticion("PUT", url, mapOf("uid" to "x", "generacion" to 1)))), "cuerpo con UID y generación")
                igual(400, estado(a.servicios.procesador.procesar(peticion("PUT", "$url?uid=x"))), "parámetro de consulta")
                afirmar(!a.estado.estaPospuesto, { "un 400 no debe cambiar el estado" })
                igual(204, estado(a.servicios.procesador.procesar(peticion("PUT", url))), "primera vez")
                igual(204, estado(a.servicios.procesador.procesar(peticion("PUT", url))), "repetida (idempotente)")
                afirmar(a.estado.estaPospuesto, { "Ana debía quedar pospuesta" })
                gestor.cerrarActual()
                afirmar(a.estado.estaCerrado && !a.estado.estaPospuesto, { "al cerrar, el estado de Ana se cierra y se vacía" })
                // otra cuenta: estado propio y limpio
                val b = gestor.abrir(beto.uid).recursos()
                afirmar(b.estado !== a.estado && b.estado.generacion != a.estado.generacion, { "cada apertura tiene su propio estado y generación" })
                afirmar(!b.estado.estaPospuesto, { "Beto no hereda lo pospuesto por Ana" })
                igual(204, estado(b.servicios.procesador.procesar(peticion("PUT", url))), "Beto pospone")
                afirmar(b.estado.estaPospuesto && !a.estado.estaPospuesto, { "lo de Beto no toca el estado de Ana" })
                gestor.cerrarActual()
                // la misma cuenta, reabierta: apertura nueva
                val a2 = gestor.abrir(ana.uid).recursos()
                afirmar(a2.estado !== a.estado && !a2.estado.estaPospuesto, { "reabrir la misma cuenta empieza sin posponer" })
                // una referencia vieja ya no puede operar: la cuenta anterior responde 401 (control cerrado) y no marca nada
                igual(401, estado(a.servicios.procesador.procesar(peticion("PUT", url))), "servicios de una apertura cerrada")
                afirmar(!a2.estado.estaPospuesto && !a.estado.estaPospuesto, { "una referencia vieja no marca el estado de la apertura nueva" })
                gestor.cerrarActual()
            }
        },

        CasoCuentas("[Sesión] cada ruta del router está en la lista permitida o en la denegada a propósito, y el control real de la cuenta la respeta") { ctx ->
            val id = CuentaId.de(uid(81))
            conLimpieza(ctx, listOf(id)) {
                val gestor = gestorReal(ctx)
                val cuenta = gestor.abrir(id.uid).recursos()
                val s = cuenta.servicios
                val rutas = rutasBasicas(s.reloj, "x") + rutasPatrimonio(s.deudaService, s.activoService, s.pasivoService) + rutasMovimientos(s.movimientoService) +
                    rutasPeriodos(s.periodoService, s.resumenService, s.indicadorService, s.reloj) + rutasAnalisis(s.analisisService) +
                    rutasRequisitos(s.requisitosService) + rutasPerfil(s.perfilService) + rutasRespaldo(s.respaldo) +
                    listOf(rutaPospuesto(cuenta.estado)) // B2: la ruta adicional que solo registran las cuentas de esta variante
                val campo = Ruta::class.java.getDeclaredField("patron").also { it.isAccessible = true }
                val delRouter = rutas.map { it.metodo to (campo.get(it) as Regex).pattern }
                val permitidas = ControlRestrictivoPrueba.RUTAS_PERMITIDAS.map { (m, t) -> m to ControlPorLista.patronDe(t).pattern }
                val denegadas = ControlRestrictivoPrueba.RUTAS_DENEGADAS_A_PROPOSITO.map { (m, t) -> m to ControlPorLista.patronDe(t).pattern }
                igual(44, delRouter.size, "rutas del router (las 43 de siempre más «Configurar después»)")
                igual(38, permitidas.size, "rutas permitidas")
                igual(6, denegadas.size, "rutas denegadas a propósito")
                igual(delRouter.toSet().size, delRouter.size, "el router no repite método y ruta")
                igual(delRouter.toSet(), (permitidas + denegadas).toSet(), "el router y la lista (permitidas + denegadas) deben coincidir exactamente")
                afirmar(permitidas.toSet().intersect(denegadas.toSet()).isEmpty(), { "una ruta no puede estar en las dos listas" })
                // El control REAL de la cuenta (a través de su procesador): lo permitido responde distinto de 401; lo denegado y lo desconocido, 401.
                igual(200, estado(s.procesador.procesar(peticion("GET", "/api/v1/contexto"))), "GET /contexto")
                igual(401, estado(s.procesador.procesar(peticion("GET", "/api/v1/respaldo/estado"))), "GET /respaldo/estado")
                igual(401, estado(s.procesador.procesar(peticion("POST", "/api/v1/respaldo/exportar"))), "POST /respaldo/exportar")
                igual(401, estado(s.procesador.procesar(peticion("POST", "/api/v1/auth/logout"))), "POST /auth/logout")
                igual(401, estado(s.procesador.procesar(peticion("GET", "/api/v1/no-existe"))), "ruta desconocida")
                igual(401, estado(s.procesador.procesar(peticion("DELETE", "/api/v1/deudas/1"))), "método que el router no tiene")
                // B2: el router REAL de la cuenta (el que arma la fábrica) ya trae la ruta nueva; solo PUT, y el resto de métodos los deniega el control.
                igual(204, estado(s.procesador.procesar(peticion("PUT", "/api/v1/personalizacion/pospuesto"))), "PUT /personalizacion/pospuesto")
                afirmar(cuenta.estado.estaPospuesto, { "la ruta debía marcar el estado de ESTA cuenta" })
                igual(401, estado(s.procesador.procesar(peticion("GET", "/api/v1/personalizacion/pospuesto"))), "GET de la ruta nueva")
                igual(401, estado(s.procesador.procesar(peticion("POST", "/api/v1/personalizacion/pospuesto"))), "POST de la ruta nueva")
                igual(401, estado(s.procesador.procesar(peticion("DELETE", "/api/v1/personalizacion/pospuesto"))), "DELETE de la ruta nueva")
                gestor.cerrarActual()
                afirmar(cuenta.estado.estaCerrado && !cuenta.estado.estaPospuesto, { "cerrar la cuenta debía cerrar y vaciar su estado" })
            }
        },

        CasoCuentas("[Sesión] cerrar con una petición en curso y otras en cola: la que corre termina entera, las demás no tocan datos y lo tardío se descarta", fueraDelHilo = true) { ctx ->
            val id = CuentaId.de(uid(82))
            conLimpieza(ctx, listOf(id)) {
                for (variante in 0..1) {
                    // variante 0: la sesión deja de ser vigente (se descarta todo lo tardío); variante 1: solo bloquea la guardia de la cuenta
                    val gestor = gestorReal(ctx)
                    val servicios: ServiciosDeCuenta = enDatos { gestor.abrir(id.uid).recursos() }
                    val iniciada = CountDownLatch(1)
                    val seguir = CountDownLatch(1)
                    val enCurso = ProcesadorPuente(
                        ApiLocal(
                            listOf(
                                Ruta("POST", "/en-curso") {
                                    iniciada.countDown()
                                    seguir.await(30, TimeUnit.SECONDS)
                                    servicios.servicios.activoService.crear(UsuarioLocal.ID, DatosActivo("En curso", TipoActivo.LIQUIDO, BigDecimal("10.00")))
                                    Respuesta.creado(mapOf("ok" to true))
                                },
                            ),
                            ControlAbierto, // la petición ya pasó el control: ya está en marcha
                        ),
                    )
                    val vigente = AtomicBoolean(true)
                    val entregadas = ConcurrentLinkedQueue<String>()
                    val contados = AtomicInteger()
                    val enLinea = Executor { it.run() }
                    val dEnCurso = DespachadorDePuente({ enCurso }, SesionPrueba.sinCuenta, EjecutorDatos.hilo, enLinea) { vigente.get() }
                    val dReal = DespachadorDePuente(
                        { contados.incrementAndGet(); gestor.actual()?.recursos()?.servicios?.procesador },
                        SesionPrueba.sinCuenta, EjecutorDatos.hilo, enLinea,
                    ) { variante == 1 || vigente.get() }

                    dEnCurso.despachar(peticion("POST", "/api/v1/en-curso")) { entregadas += "curso:${estado(it)}" }
                    afirmar(iniciada.await(10, TimeUnit.SECONDS), { "la petición en curso no llegó a empezar" })
                    dReal.despachar(peticion("POST", "/api/v1/activos", activo("Encolada 1"))) { entregadas += "cola:${estado(it)}" }
                    dReal.despachar(peticion("POST", "/api/v1/activos", activo("Encolada 2"))) { entregadas += "cola:${estado(it)}" }
                    // Cierre en dos fases: bloqueo inmediato (cualquier hilo) y cierre en el hilo de datos, DETRÁS de lo que ya estaba en la cola.
                    if (variante == 0) vigente.set(false)
                    gestor.bloquearActual()
                    val cierre = EjecutorDatos.hilo.submit { gestor.cerrarActual() }
                    seguir.countDown()
                    cierre.get(30, TimeUnit.SECONDS)
                    enDatos { }
                    igual(listOf("En curso"), nombresDeActivos(ctx, id), "variante $variante: solo existe la petición que ya estaba en curso (se completó entera)")
                    if (variante == 0) {
                        igual(emptyList<String>(), entregadas.toList(), "variante 0: nada tardío llega a la página")
                        igual(0, contados.get(), "variante 0: las peticiones en cola ni siquiera pidieron los servicios de la cuenta")
                    } else {
                        igual(listOf("curso:201", "cola:401", "cola:401"), entregadas.toList(), "variante 1: la de curso termina bien y las encoladas las niega el control bloqueado")
                        igual(2, contados.get(), "variante 1: las encoladas llegaron al procesador y fueron denegadas por la guardia")
                    }
                    // Toda referencia vieja queda inutilizable.
                    igual(null, enDatos { gestor.actual() }, "variante $variante: sin cuenta activa")
                    igual(401, enDatos { estado(servicios.servicios.procesador.procesar(peticion("GET", "/api/v1/contexto"))) }, "variante $variante: el procesador viejo deniega")
                    val error = try { enDatos { servicios.servicios.activoService.listar(UsuarioLocal.ID) }; null } catch (e: Throwable) { e }
                    afirmar(error is CuentaCerradaException, { "variante $variante: los servicios viejos deben fallar con CuentaCerradaException y fue $error" })
                    // Para la siguiente variante, la cuenta se reabre y se vacía de lo creado: se parte de una base nueva solo en esta identidad propia.
                    if (variante == 0) borrarPrefijos(ctx, listOf(id.nombreDeBase()))
                }
            }
        },
    )
}
