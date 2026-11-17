package com.finsana.app.cuentas.autopruebas

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.finsana.app.Composicion
import com.finsana.app.api.UsuarioLocal
import com.finsana.app.cuentas.ControlRestrictivoPrueba
import com.finsana.app.cuentas.CuentaCerradaException
import com.finsana.app.cuentas.CuentaId
import com.finsana.app.cuentas.FabricaServiciosDeCuenta
import com.finsana.app.cuentas.GestorCuentas
import com.finsana.app.cuentas.ServiciosDeCuenta
import com.finsana.app.json.Json
import com.finsana.app.sesion.DespachadorDePuente
import com.finsana.app.sesion.SesionPrueba
import com.finsana.app.transporte.EjecutorDatos
import com.finsana.app.transporte.ProcesadorPuente
import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.difuso.domain.MotorDifusoException
import com.finsana.difuso.domain.MotorDifusoService
import com.finsana.difuso.domain.ResultadoDifuso
import com.finsana.finanzas.domain.AnalisisFinanciero
import com.finsana.finanzas.domain.AnalisisRepositorio
import com.finsana.finanzas.domain.AnalisisService
import com.finsana.finanzas.domain.GeneradorRecomendacionesPorReglas
import com.finsana.finanzas.domain.NuevoAnalisis
import java.math.BigDecimal
import java.time.YearMonth
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ETAPA 4: autopruebas del emulador (SQLite real, hilo de datos real) del RECORRIDO MÍNIMO del sistema experto por cuenta: registrar un activo y los
 * movimientos de un mes, declarar los saldos al cierre, cerrar el mes, consultar los requisitos y generar el análisis. NO crea código de producto: usa
 * las rutas y los servicios que ya existen, a través del procesador de la cuenta (con el control restrictivo de 38 rutas). Identidades simuladas;
 * nunca se abre `finsana.db`. Cada caso limpia SOLO los archivos de las identidades que creó y falla (sin limpiar) si encuentra restos previos de ellas.
 */
object SuiteRecorrido {

    private fun uid(n: Int) = "cccccccc-0000-4000-8000-%012d".format(n)

    private fun gestorReal(ctx: Context) = GestorCuentas(
        FabricaServiciosDeCuenta(ctx, Composicion.reloj, FabricaServiciosDeCuenta.bytesFcl(ctx), ControlRestrictivoPrueba.control, EjecutorDatos::exigirHilo),
        EjecutorDatos::exigirHilo,
    )

    private fun <T> enDatos(bloque: () -> T): T = try {
        EjecutorDatos.hilo.submit(Callable { bloque() }).get(60, TimeUnit.SECONDS)
    } catch (e: java.util.concurrent.ExecutionException) {
        throw e.cause ?: e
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

    // ------------------------------------------------------------------------------------------------ cliente de las rutas (por el procesador de la cuenta)
    private class Resp(val estado: Int, val cuerpo: Any?, val texto: String)

    private class Cliente(private val proc: ProcesadorPuente) {
        fun llamar(metodo: String, ruta: String, cuerpo: Map<String, Any?>? = null): Resp {
            val msg = Json.escribir(mapOf("id" to "n1", "metodo" to metodo, "url" to "/api/v1$ruta", "cuerpo" to cuerpo?.let { Json.escribir(it) }))
            val sobre = Json.leer(proc.procesar(msg)) as Map<*, *>
            val texto = sobre["cuerpo"] as? String
            return Resp(sobre["estado"].toString().toInt(), texto?.let { Json.leer(it) }, texto ?: "")
        }
    }

    private fun Resp.mapa(): Map<*, *> = cuerpo as? Map<*, *> ?: throw FalloCuentas("se esperaba un objeto JSON (estado $estado): ${texto.take(200)}")
    private fun Resp.esperar(estadoEsperado: Int, que: String): Resp {
        if (estado != estadoEsperado) throw FalloCuentas("$que: se esperaba estado $estadoEsperado y fue $estado: ${texto.take(300)}")
        return this
    }

    // ------------------------------------------------------------------------------------------------ datos de prueba (los mismos tipos de datos que ya existen)
    private class Movimiento(val tipo: String, val monto: String, val dia: Int, val categoria: String)

    private class Datos(
        val activo: Pair<String, String>,
        val movimientos: List<Movimiento>,
        val liquidos: String, val reserva: String, val deudas: String, val cuotas: String, val estimado: String,
    )

    /** Los datos del mes de octubre de `analizar.mjs`. */
    private val ANA = Datos(
        "Cuenta de A" to "5000",
        listOf(Movimiento("INGRESO", "10000", 1, "SALARIO"), Movimiento("GASTO", "1200", 3, "VIVIENDA"), Movimiento("GASTO", "350.50", 5, "SERVICIOS"),
            Movimiento("GASTO", "2000", 10, "ALIMENTACION"), Movimiento("GASTO", "500", 12, "ENTRETENIMIENTO")),
        liquidos = "5000", reserva = "3000", deudas = "1000", cuotas = "600", estimado = "3550.50",
    )

    /** Entradas DISTINTAS: menos ingresos, más deuda, sin reserva. */
    private val BETO = Datos(
        "Cuenta de B" to "800",
        listOf(Movimiento("INGRESO", "6000", 1, "SALARIO"), Movimiento("GASTO", "3000", 3, "VIVIENDA"), Movimiento("GASTO", "800", 10, "ALIMENTACION"),
            Movimiento("GASTO", "200", 12, "ENTRETENIMIENTO")),
        liquidos = "800", reserva = "0", deudas = "20000", cuotas = "2500", estimado = "3800",
    )

    private fun mesTerminado(): YearMonth = YearMonth.now(Composicion.reloj).minusMonths(1)

    /** Registra el activo y los movimientos, declara los saldos al cierre del mes, cierra el mes y comprueba los requisitos. NO genera el análisis. */
    private fun prepararMes(c: Cliente, mes: YearMonth, d: Datos) {
        c.llamar("POST", "/activos", mapOf("nombre" to d.activo.first, "tipo" to "LIQUIDO", "valor" to d.activo.second)).esperar(201, "crear activo")
        for (m in d.movimientos) {
            c.llamar("POST", "/movimientos", mapOf("tipo" to m.tipo, "monto" to m.monto, "fecha" to mes.atDay(m.dia).toString(), "categoria" to m.categoria))
                .esperar(201, "crear movimiento ${m.categoria}")
        }
        c.llamar("GET", "/periodos/$mes/saldos/sugeridos").esperar(200, "saldos sugeridos")
        c.llamar(
            "PUT", "/periodos/$mes/saldos",
            mapOf(
                "fechaSaldo" to mes.atEndOfMonth().toString(), "procedencia" to "DECLARADO_USUARIO", "activosTotales" to d.liquidos, "activosLiquidos" to d.liquidos,
                "inversiones" to "0", "reservaEmergencia" to d.reserva, "saldoDeudas" to d.deudas, "pasivosRegistrados" to "0", "cuotasPrevistas" to d.cuotas,
                "gastoEsencialEstimado" to d.estimado,
            ),
        ).esperar(200, "declarar saldos")
        c.llamar("POST", "/periodos/$mes/cerrar").esperar(200, "cerrar el mes")
        val req = c.llamar("GET", "/periodos/$mes/requisitos-analisis").esperar(200, "requisitos").mapa()
        if (req["puedeAnalizar"] != true) throw FalloCuentas("los requisitos deben decir que se puede analizar: ${(req["motivos"])}")
    }

    private fun analizar(c: Cliente, mes: YearMonth): Map<*, *> = c.llamar("POST", "/periodos/$mes/analisis").esperar(201, "generar el análisis").mapa()

    /** Forma canónica de un resultado, sin lo que cambia entre ejecuciones (ids e instantes). Sirve para comparar resultados. */
    private fun canonico(x: Any?): String = when (x) {
        is Map<*, *> -> x.entries.filter { (it.key as String) !in IGNORADOS }.sortedBy { it.key as String }.joinToString(",", "{", "}") { "${it.key}=${canonico(it.value)}" }
        is List<*> -> x.joinToString(",", "[", "]") { canonico(it) }
        is BigDecimal -> x.stripTrailingZeros().toPlainString()
        else -> x.toString()
    }

    private val IGNORADOS = setOf("id", "creadoEn", "capturadoEn", "periodoCerradoEn", "analisisId")

    // ------------------------------------------------------------------------------------------------ lectura directa del archivo de una cuenta (solo lectura)
    private fun escalar(ctx: Context, id: CuentaId, sql: String): String? {
        val bd = SQLiteDatabase.openDatabase(directorioBases(ctx).resolve(id.nombreDeBase()).path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            return bd.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }
        } finally {
            bd.close()
        }
    }

    private fun conteos(ctx: Context, id: CuentaId): Map<String, Long> = listOf("analisis_financiero", "recomendacion", "movimiento", "activo", "saldo_periodo", "registro_mensual")
        .associateWith { escalar(ctx, id, "SELECT count(*) FROM $it")!!.toLong() }

    fun casos(): List<CasoCuentas> = listOf(

        CasoCuentas("[Recorrido] Ana, Beto y una tercera cuenta con las mismas entradas que Ana: cada análisis queda solo en su base y el resultado es determinista") { ctx ->
            val ana = CuentaId.de(uid(91))
            val beto = CuentaId.de(uid(92))
            val copia = CuentaId.de(uid(93))
            conLimpieza(ctx, listOf(ana, beto, copia)) {
                val mes = mesTerminado()
                val gestor = gestorReal(ctx)

                // ---- Ana: recorrido completo y dos cálculos del mismo mes
                var s = gestor.abrir(ana.uid).recursos().servicios
                var c = Cliente(s.procesador)
                prepararMes(c, mes, ANA)
                val a1 = analizar(c, mes)
                val a2 = analizar(c, mes)
                igual(canonico(a1), canonico(a2), "mismas entradas en la misma cuenta: el segundo cálculo da el mismo resultado")
                val lista = c.llamar("GET", "/periodos/$mes/analisis").esperar(200, "historial de Ana").mapa()
                igual("2", lista["total"].toString(), "el historial de Ana conserva los dos análisis (cada cálculo agrega uno)")
                val idA1 = (a1["id"] as BigDecimal).toLong()
                igual(canonico(a1), canonico(c.llamar("GET", "/analisis/$idA1").esperar(200, "leer el análisis de Ana").mapa()), "leer un análisis guardado devuelve lo mismo que se calculó")
                val rA = a1["resultado"]
                val saludAna = canonico(rA)
                // Los requisitos son SOLO LECTURA: no crean ni cambian nada.
                gestor.cerrarActual()
                val antesReq = conteos(ctx, ana)
                s = gestor.abrir(ana.uid).recursos().servicios
                c = Cliente(s.procesador)
                c.llamar("GET", "/periodos/$mes/requisitos-analisis").esperar(200, "requisitos")
                gestor.cerrarActual()
                igual(antesReq, conteos(ctx, ana), "consultar los requisitos no cambia ninguna tabla")

                // ---- Beto: entradas distintas, mismo recorrido
                s = gestor.abrir(beto.uid).recursos().servicios
                c = Cliente(s.procesador)
                igual(0, (c.llamar("GET", "/periodos/$mes/analisis").esperar(200, "historial de Beto vacío").mapa()["total"] as BigDecimal).toInt(), "Beto no ve ningún análisis de Ana")
                prepararMes(c, mes, BETO)
                val b1 = analizar(c, mes)
                afirmar(canonico(a1) != canonico(b1), { "entradas distintas deben dar resultados distintos" })
                afirmar(canonico(a1["resultado"]) != canonico(b1["resultado"]), { "el RESULTADO del modelo (salud y riesgo) debe diferir entre entradas distintas" })
                afirmar(canonico(a1["indicadores"]) != canonico(b1["indicadores"]), { "los indicadores deben diferir entre entradas distintas" })
                // Los ids locales se repiten en cada base (ambas empiezan en 1) y aun así cada una devuelve LO SUYO.
                val idB1 = (b1["id"] as BigDecimal).toLong()
                igual(idA1, idB1, "los ids locales coinciden entre bases (cada una empieza en 1)")
                igual(canonico(b1), canonico(c.llamar("GET", "/analisis/$idB1").esperar(200, "leer el análisis de Beto").mapa()), "el análisis con el mismo id es el de Beto, no el de Ana")
                igual(listOf("Cuenta de B"), (c.llamar("GET", "/activos").esperar(200, "activos de Beto").cuerpo as List<*>).map { (it as Map<*, *>)["nombre"] }, "Beto ve solo su activo")
                gestor.cerrarActual()

                // ---- Tercera cuenta con las MISMAS entradas que Ana: resultado idéntico
                s = gestor.abrir(copia.uid).recursos().servicios
                c = Cliente(s.procesador)
                prepararMes(c, mes, ANA)
                val k1 = analizar(c, mes)
                igual(canonico(a1), canonico(k1), "mismas entradas en otra cuenta: el mismo resultado")
                gestor.cerrarActual()

                // ---- Ana otra vez: sus datos siguen y nada de Beto aparece
                s = gestor.abrir(ana.uid).recursos().servicios
                c = Cliente(s.procesador)
                igual("2", c.llamar("GET", "/periodos/$mes/analisis").esperar(200, "historial de Ana").mapa()["total"].toString(), "Ana conserva sus dos análisis")
                igual(saludAna, canonico(c.llamar("GET", "/analisis/$idA1").esperar(200, "leer").mapa()["resultado"]), "el resultado de Ana no cambió tras pasar por otras cuentas")
                igual(listOf("Cuenta de A"), (c.llamar("GET", "/activos").esperar(200, "activos de Ana").cuerpo as List<*>).map { (it as Map<*, *>)["nombre"] }, "Ana ve solo su activo")
                gestor.cerrarActual()

                // ---- Evidencia en los ARCHIVOS (solo lectura): cada base contiene solo lo suyo
                val cAna = conteos(ctx, ana)
                val cBeto = conteos(ctx, beto)
                val cCopia = conteos(ctx, copia)
                igual(2L, cAna.getValue("analisis_financiero"), "análisis en la base de Ana")
                igual(1L, cBeto.getValue("analisis_financiero"), "análisis en la base de Beto")
                igual(1L, cCopia.getValue("analisis_financiero"), "análisis en la base de la tercera cuenta")
                igual(5L, cAna.getValue("movimiento"), "movimientos de Ana")
                igual(4L, cBeto.getValue("movimiento"), "movimientos de Beto")
                afirmar(cAna.getValue("recomendacion") >= 1L && cBeto.getValue("recomendacion") >= 1L, { "cada análisis guarda sus recomendaciones" })
                igual("0", escalar(ctx, ana, "SELECT count(*) FROM activo WHERE nombre = 'Cuenta de B'"), "la base de Ana no tiene el activo de Beto")
                igual("0", escalar(ctx, beto, "SELECT count(*) FROM activo WHERE nombre = 'Cuenta de A'"), "la base de Beto no tiene el activo de Ana")
                igual(ana.huella, escalar(ctx, ana, "SELECT huella_uid FROM propiedad_cuenta"), "la marca de la base de Ana es la suya")
                igual(beto.huella, escalar(ctx, beto, "SELECT huella_uid FROM propiedad_cuenta"), "la marca de la base de Beto es la suya")
                MedidasCuentas.nota("EVIDENCIA aislamiento: análisis Ana=${cAna["analisis_financiero"]} (recomendaciones ${cAna["recomendacion"]}), Beto=${cBeto["analisis_financiero"]} (recomendaciones ${cBeto["recomendacion"]}), tercera=${cCopia["analisis_financiero"]}; mismas entradas => resultado idéntico; entradas distintas => resultado distinto")
            }
        },

        CasoCuentas("[Recorrido] solo se puede analizar un mes ya terminado y cerrado, con saldos declarados: lo demás se rechaza sin crear nada") { ctx ->
            val id = CuentaId.de(uid(94))
            conLimpieza(ctx, listOf(id)) {
                val actual = YearMonth.now(Composicion.reloj)
                val abierto = actual.minusMonths(1)
                val sinSaldos = actual.minusMonths(2)
                val futuro = actual.plusMonths(1)
                val gestor = gestorReal(ctx)
                val c = Cliente(gestor.abrir(id.uid).recursos().servicios.procesador)
                // Mes en curso: sin terminar. Los requisitos lo dicen y el análisis se rechaza.
                val reqActual = c.llamar("GET", "/periodos/$actual/requisitos-analisis").esperar(200, "requisitos del mes en curso").mapa()
                igual(false, reqActual["mesTerminado"], "el mes en curso no está terminado")
                igual(false, reqActual["puedeAnalizar"], "el mes en curso no se puede analizar")
                igual(409, c.llamar("POST", "/periodos/$actual/analisis").estado, "analizar el mes en curso")
                val cerrarActual = c.llamar("POST", "/periodos/$actual/cerrar").estado
                afirmar(cerrarActual in 400..499, { "cerrar el mes en curso debe rechazarse (fue $cerrarActual)" })
                // Mes futuro.
                val analizarFuturo = c.llamar("POST", "/periodos/$futuro/analisis").estado
                afirmar(analizarFuturo in 400..499, { "analizar un mes futuro debe rechazarse (fue $analizarFuturo)" })
                // Mes ya terminado pero ABIERTO.
                val reqAbierto = c.llamar("GET", "/periodos/$abierto/requisitos-analisis").esperar(200, "requisitos del mes abierto").mapa()
                igual(true, reqAbierto["mesTerminado"], "el mes anterior ya terminó")
                igual(false, reqAbierto["puedeAnalizar"], "abierto no se puede analizar")
                igual("PERIODO_NO_CERRADO", ((reqAbierto["motivos"] as List<*>).first() as Map<*, *>)["codigo"], "el primer motivo es que sigue abierto")
                igual(409, c.llamar("POST", "/periodos/$abierto/analisis").estado, "analizar un mes terminado pero abierto")
                // Mes terminado y CERRADO pero sin saldos declarados.
                val cerrarSinSaldos = c.llamar("POST", "/periodos/$sinSaldos/cerrar").estado
                if (cerrarSinSaldos == 200) {
                    val r = c.llamar("POST", "/periodos/$sinSaldos/analisis")
                    igual(422, r.estado, "analizar un mes cerrado sin saldos declarados")
                    afirmar(r.texto.contains("SALDOS_NO_DECLARADOS"), { "el rechazo debe nombrar SALDOS_NO_DECLARADOS: ${r.texto.take(300)}" })
                } else {
                    afirmar(cerrarSinSaldos in 400..499, { "cerrar sin saldos: respuesta inesperada $cerrarSinSaldos" })
                    MedidasCuentas.nota("MEDIDA cerrar un mes sin saldos declarados se rechazó con el estado $cerrarSinSaldos")
                }
                gestor.cerrarActual()
                igual(0L, conteos(ctx, id).getValue("analisis_financiero"), "ningún intento rechazado creó un análisis")
                igual(0L, conteos(ctx, id).getValue("recomendacion"), "ni recomendaciones")
            }
        },

        CasoCuentas("[Recorrido] el motor falla a mitad del análisis: no se guarda NADA (ni análisis ni recomendaciones) y después el cálculo real funciona", fueraDelHilo = false) { ctx ->
            val id = CuentaId.de(uid(97))
            conLimpieza(ctx, listOf(id)) {
                val mes = mesTerminado()
                val gestor = gestorReal(ctx)
                val servicios = gestor.abrir(id.uid).recursos().servicios
                val c = Cliente(servicios.procesador)
                prepararMes(c, mes, ANA)
                val roto = object : MotorDifusoService {
                    override val huellaModelo: String get() = servicios.motor.huellaModelo
                    override fun evaluar(entrada: EntradaDifusa): ResultadoDifuso = throw MotorDifusoException("falla simulada del motor")
                }
                val conMotorRoto = AnalisisService(
                    servicios.periodos, servicios.periodoService, servicios.resumenService, servicios.gastoReferenciaService, servicios.indicadorService, roto,
                    GeneradorRecomendacionesPorReglas(), servicios.analisisRepositorio, servicios.reloj, servicios.transacciones,
                )
                val error = try { conMotorRoto.calcular(UsuarioLocal.ID, mes); null } catch (e: Throwable) { e }
                afirmar(error is MotorDifusoException, { "debía fallar el motor y fue $error" })
                gestor.cerrarActual()
                val tras = conteos(ctx, id)
                igual(0L, tras.getValue("analisis_financiero"), "tras el fallo del motor no hay análisis")
                igual(0L, tras.getValue("recomendacion"), "ni recomendaciones")
                val c2 = Cliente(gestor.abrir(id.uid).recursos().servicios.procesador)
                analizar(c2, mes)
                gestor.cerrarActual()
                val fin = conteos(ctx, id)
                igual(1L, fin.getValue("analisis_financiero"), "con el motor real se guarda un análisis")
                afirmar(fin.getValue("recomendacion") >= 1L, { "y sus recomendaciones" })
                MedidasCuentas.nota("EVIDENCIA atomicidad (motor que falla): análisis=0 y recomendaciones=0 tras el fallo; después análisis=1 y recomendaciones=${fin["recomendacion"]}")
            }
        },


        CasoCuentas("[Recorrido] fallo justo DESPUÉS de guardar el análisis, dentro de la transacción: se revierte todo (ni análisis ni recomendaciones) y la cuenta sigue sana") { ctx ->
            val id = CuentaId.de(uid(98))
            conLimpieza(ctx, listOf(id)) {
                val mes = mesTerminado()
                val gestor = gestorReal(ctx)
                val servicios = gestor.abrir(id.uid).recursos().servicios
                val c = Cliente(servicios.procesador)
                prepararMes(c, mes, ANA)
                val real = servicios.analisisRepositorio
                // Guarda de verdad (análisis y recomendaciones) y FALLA a continuación, todavía dentro de la transacción del cálculo.
                val queFallaTrasGuardar = object : AnalisisRepositorio by real {
                    override fun guardar(usuarioId: Long, analisis: NuevoAnalisis): AnalisisFinanciero {
                        real.guardar(usuarioId, analisis)
                        throw IllegalStateException("falla simulada tras guardar")
                    }
                }
                val conFallo = AnalisisService(
                    servicios.periodos, servicios.periodoService, servicios.resumenService, servicios.gastoReferenciaService, servicios.indicadorService, servicios.motor,
                    GeneradorRecomendacionesPorReglas(), queFallaTrasGuardar, servicios.reloj, servicios.transacciones,
                )
                val error = try { conFallo.calcular(UsuarioLocal.ID, mes); null } catch (e: Throwable) { e }
                afirmar(error is IllegalStateException, { "debía propagarse el fallo simulado y fue $error" })
                gestor.cerrarActual()
                val tras = conteos(ctx, id)
                igual(0L, tras.getValue("analisis_financiero"), "tras el fallo posterior a guardar no queda ningún análisis")
                igual(0L, tras.getValue("recomendacion"), "ni recomendaciones")
                val c2 = Cliente(gestor.abrir(id.uid).recursos().servicios.procesador)
                analizar(c2, mes)
                gestor.cerrarActual()
                val fin = conteos(ctx, id)
                igual(1L, fin.getValue("analisis_financiero"), "con el repositorio real se guarda un análisis")
                afirmar(fin.getValue("recomendacion") >= 1L, { "y sus recomendaciones" })
                MedidasCuentas.nota("EVIDENCIA atomicidad (fallo tras guardar, dentro de la transacción): se escribió el análisis y SE REVIRTIÓ (análisis=0, recomendaciones=0); después análisis=1, recomendaciones=${fin["recomendacion"]}")
            }
        },

        CasoCuentas("[Recorrido] cerrar la cuenta con un análisis EN CURSO: termina entero (análisis y recomendaciones), lo encolado no escribe y lo tardío se descarta", fueraDelHilo = true) { ctx ->
            val ids = listOf(CuentaId.de(uid(95)), CuentaId.de(uid(96)))
            conLimpieza(ctx, ids) {
                val mes = mesTerminado()
                for ((variante, id) in ids.withIndex()) {
                    // variante 0: la sesión deja de ser vigente (se descarta todo lo tardío); variante 1: solo bloquea la guardia de la cuenta
                    val gestor = gestorReal(ctx)
                    val servicios: ServiciosDeCuenta = enDatos { gestor.abrir(id.uid).recursos() }
                    enDatos { prepararMes(Cliente(servicios.servicios.procesador), mes, ANA) }
                    val iniciada = CountDownLatch(1)
                    val seguir = CountDownLatch(1)
                    val s = servicios.servicios
                    val bloqueante = object : MotorDifusoService {
                        override val huellaModelo: String get() = s.motor.huellaModelo
                        override fun evaluar(entrada: EntradaDifusa): ResultadoDifuso {
                            iniciada.countDown() // el análisis ya está dentro de su transacción, a medias
                            seguir.await(60, TimeUnit.SECONDS)
                            return s.motor.evaluar(entrada)
                        }
                    }
                    val enCurso = AnalisisService(
                        s.periodos, s.periodoService, s.resumenService, s.gastoReferenciaService, s.indicadorService, bloqueante,
                        GeneradorRecomendacionesPorReglas(), s.analisisRepositorio, s.reloj, s.transacciones,
                    )
                    val calculo = EjecutorDatos.hilo.submit(Callable { enCurso.calcular(UsuarioLocal.ID, mes) })
                    afirmar(iniciada.await(20, TimeUnit.SECONDS), { "el análisis en curso no llegó a empezar" })

                    // Peticiones reales, encoladas DETRÁS del análisis en curso.
                    val vigente = AtomicBoolean(true)
                    val entregadas = ConcurrentLinkedQueue<String>()
                    val enLinea = Executor { it.run() }
                    val despachador = DespachadorDePuente({ gestor.actual()?.recursos()?.servicios?.procesador }, SesionPrueba.sinCuenta, EjecutorDatos.hilo, enLinea) { variante == 1 || vigente.get() }
                    repeat(2) {
                        despachador.despachar(Json.escribir(mapOf("id" to "n1", "metodo" to "POST", "url" to "/api/v1/periodos/$mes/analisis", "cuerpo" to null))) {
                            entregadas += (Json.leer(it) as Map<*, *>)["estado"].toString()
                        }
                    }
                    // Cierre en dos fases: bloqueo inmediato y cierre en el hilo de datos, DETRÁS de lo que ya estaba en la cola.
                    if (variante == 0) vigente.set(false)
                    gestor.bloquearActual()
                    val cierre = EjecutorDatos.hilo.submit { gestor.cerrarActual() }
                    seguir.countDown()
                    val resultado = calculo.get(60, TimeUnit.SECONDS)
                    cierre.get(60, TimeUnit.SECONDS)
                    enDatos { }

                    val tras = conteos(ctx, id)
                    igual(1L, tras.getValue("analisis_financiero"), "variante $variante: el análisis en curso terminó entero y no se creó ningún otro")
                    igual(
                        (resultado.contenido.recomendaciones.size).toLong(), tras.getValue("recomendacion"),
                        "variante $variante: se guardaron TODAS las recomendaciones del análisis (nada a medias)",
                    )
                    if (variante == 0) {
                        igual(emptyList<String>(), entregadas.toList(), "variante 0: nada tardío llega a la página")
                    } else {
                        igual(listOf("401", "401"), entregadas.toList(), "variante 1: las peticiones encoladas las niega el control bloqueado")
                    }
                    igual(null, enDatos { gestor.actual() }, "variante $variante: sin cuenta activa")
                    val vieja = try { enDatos { servicios.servicios.activoService.listar(UsuarioLocal.ID) }; null } catch (e: Throwable) { e }
                    afirmar(vieja is CuentaCerradaException, { "variante $variante: los servicios viejos deben fallar con CuentaCerradaException y fue $vieja" })
                    MedidasCuentas.nota("EVIDENCIA atomicidad y cierre seguro (variante $variante): análisis=${tras["analisis_financiero"]}, recomendaciones=${tras["recomendacion"]} (de ${resultado.contenido.recomendaciones.size}); encoladas=${entregadas.toList()}")
                }
            }
        },
    )
}
