package com.finsana.verificacion

import com.finsana.difuso.domain.EntradaDifusa
import com.finsana.finanzas.domain.Calculo
import com.finsana.finanzas.domain.CategoriaMovimiento
import com.finsana.finanzas.domain.DatosMovimiento
import com.finsana.finanzas.domain.EstadoPeriodo
import com.finsana.finanzas.domain.FiltroMovimientos
import com.finsana.finanzas.domain.FlujoPeriodo
import com.finsana.finanzas.domain.GastoReferenciaService
import com.finsana.finanzas.domain.IndicadorFinancieroService
import com.finsana.finanzas.domain.MetodoGastoReferencia
import com.finsana.finanzas.domain.MotivoNoCalculo
import com.finsana.finanzas.domain.Movimiento
import com.finsana.finanzas.domain.MovimientoRepositorio
import com.finsana.finanzas.domain.Niveles
import com.finsana.finanzas.domain.Pagina
import com.finsana.finanzas.domain.ParametrosModelo
import com.finsana.finanzas.domain.Periodo
import com.finsana.finanzas.domain.PeriodoRepositorio
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.ProcedenciaSaldos
import com.finsana.finanzas.domain.ReferenciaGasto
import com.finsana.finanzas.domain.SaldoPeriodo
import com.finsana.finanzas.domain.TipoMovimiento
import com.finsana.finanzas.domain.TotalMovimientos
import com.finsana.finanzas.domain.VersionModelo
import com.finsana.referencia.MotorDifusoReferencia
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

/** Acceso a los recursos empaquetados en el APK (`assets`). */
fun interface Recursos {
    fun bytes(ruta: String): ByteArray
}

/** Avance del cálculo; se llama desde el hilo de trabajo. */
fun interface Progreso {
    fun informar(hechos: Long, total: Long, etapa: String)
}

/** Cuenta comprobaciones y discrepancias de una sección y guarda los primeros ejemplos. */
class Comparador(val seccion: String) {
    var comprobaciones = 0L
        private set
    var fallos = 0L
        private set
    val ejemplos = ArrayList<String>()
    var milisegundos = 0L

    /** Igualdad de BITS de dos `double` (0 ulp; distingue 0.0 de -0.0 y no admite tolerancia). */
    fun bits(contexto: String, esperado: Double, obtenido: Double) {
        comprobaciones++
        if (esperado.toRawBits() != obtenido.toRawBits()) {
            fallo("$contexto: esperado $esperado [${hex(esperado)}], obtenido $obtenido [${hex(obtenido)}]")
        }
    }

    /** Igualdad exacta (cadenas decimales, nombres, enteros, listas). */
    fun igual(contexto: String, esperado: Any?, obtenido: Any?) {
        comprobaciones++
        if (esperado != obtenido) fallo("$contexto: esperado <$esperado>, obtenido <$obtenido>")
    }

    fun fallo(mensaje: String) {
        fallos++
        if (ejemplos.size < MAX_EJEMPLOS) ejemplos += mensaje
    }

    companion object {
        const val MAX_EJEMPLOS = 25
        fun hex(d: Double): String = "0x%016x".format(d.toRawBits())
    }
}

/** Observaciones que no son fallos por sí mismas (p. ej. `Double.toString` distinto del de JDK 25). */
class Observacion(val nombre: String, val descripcion: String) {
    var casos = 0L
    var distintos = 0L
    val ejemplos = ArrayList<String>()

    fun registrar(igual: Boolean, ejemplo: () -> String) {
        casos++
        if (!igual) {
            distintos++
            if (ejemplos.size < Comparador.MAX_EJEMPLOS) ejemplos += ejemplo()
        }
    }
}

class ResultadoControl(val inyectadas: Int, val detectadas: Int, val detalle: List<String>) {
    val correcto: Boolean get() = inyectadas > 0 && inyectadas == detectadas
}

class Informe(
    val construccion: String,
    val integridad: Comparador,
    val control: ResultadoControl,
    val secciones: List<Comparador>,
    /** Uso del puerto Transacciones: contado y juzgado APARTE de los vectores v1. */
    val puerto: Comparador,
    val observaciones: List<Observacion>,
    val milisegundosTotales: Long,
) {
    /** Veredicto de los vectores v1 (integridad, control negativo y comparaciones). No incluye [puerto]. */
    val veredicto: String
        get() = when {
            !control.correcto -> "CONTROL_NEGATIVO_FALLIDO"
            integridad.fallos > 0 -> "INTEGRIDAD_FALLIDA"
            secciones.any { it.fallos > 0 } -> "DISCREPANCIAS"
            else -> "COINCIDE"
        }

    val veredictoPuerto: String get() = if (puerto.fallos == 0L) "COINCIDE" else "DISCREPANCIAS"

    companion object {
        const val ALCANCE_PUERTO = "Uso del puerto Transacciones; no valida atomicidad ni persistencia"
    }
}

/**
 * Ejecuta en Android el motor de referencia y el dominio real del backend (compilado sin cambios) contra los vectores
 * dorados v1, y compara bit a bit o por igualdad exacta de cadena. No escribe datos financieros ni usa la red.
 */
class Verificador(private val recursos: Recursos, private val progreso: Progreso) {

    private val sha256 = { b: ByteArray -> MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) } }
    private var hechos = 0L
    private var total = 1L
    private var etapa = ""

    private fun avanzar(n: Long = 1) {
        hechos += n
        if (hechos % 200 == 0L || hechos == total) progreso.informar(hechos, total, etapa)
    }

    private fun leerJson(ruta: String): J = LectorJson(String(recursos.bytes(ruta), Charsets.UTF_8)).leer()

    fun ejecutar(): Informe {
        val inicio = System.nanoTime()
        etapa = "Integridad de los vectores"
        progreso.informar(0, 1, etapa)
        val construccionTexto = String(recursos.bytes("construccion.json"), Charsets.UTF_8)
        val construccion = LectorJson(construccionTexto).leer().obj()
        val manifiesto = leerJson("vectores/v1/manifiesto.json").obj()

        val integridad = Comparador("integridad").also { comprobarIntegridad(it, manifiesto, construccion) }
        val fcl = String(recursos.bytes("fcl/finsana.fcl"), Charsets.UTF_8)
        val motor = MotorDifusoReferencia(fcl)

        etapa = "Leyendo vectores"
        progreso.informar(0, 1, etapa)
        val membresia = leerJson("vectores/v1/membresia.json").obj()
        val conjuntosMotor = listOf("motor-casos.json", "motor-frontera.json", "motor-aleatorio.json")
            .associateWith { leerJson("vectores/v1/$it").obj()["casos"].arr() }
        val puntajes = leerJson("vectores/v1/puntajes.json").obj()["casos"].arr()
        val indicadores = leerJson("vectores/v1/indicadores.json").obj()["casos"].arr()
        val gasto = leerJson("vectores/v1/gasto-referencia.json").obj()["casos"].arr()

        // Recuento de elementos contra el manifiesto (detecta vectores truncados o incompletos).
        val elementos = manifiesto["archivos"].arr().associate { it.obj()["nombre"].str() to it.obj()["elementos"].num().int() }
        conjuntosMotor.forEach { (nombre, casos) -> integridad.igual("elementos de $nombre", elementos[nombre], casos.size) }
        integridad.igual("elementos de puntajes.json", elementos["puntajes.json"], puntajes.size)
        integridad.igual("elementos de indicadores.json", elementos["indicadores.json"], indicadores.size)
        integridad.igual("elementos de gasto-referencia.json", elementos["gasto-referencia.json"], gasto.size)
        val valoresMembresia = membresia["entradas"].arr().sumOf { e -> e.obj()["terminos"].obj().campos.values.sumOf { it.arr().size } } +
            membresia["salidas"].arr().sumOf { e -> e.obj()["terminos"].obj().campos.values.sumOf { it.arr().size } }
        integridad.igual("elementos de membresia.json", elementos["membresia.json"], valoresMembresia)

        total = valoresMembresia.toLong() + conjuntosMotor.values.sumOf { it.size.toLong() } + puntajes.size + indicadores.size + gasto.size
        hechos = 0

        val toStringArt = Observacion(
            "double_toString_android_vs_jdk25",
            "Double.toString del runtime de Android frente al literal escrito por Double.toString de JDK 25 (más corto). " +
                "BigDecimal.valueOf parte de esa cadena; si difiere, puede cambiar el redondeo a 6 o 2 decimales.",
        )

        etapa = "Control negativo"
        progreso.informar(0, total, etapa)
        val control = controlNegativo(motor, conjuntosMotor.getValue("motor-casos.json").first().obj())

        val secciones = ArrayList<Comparador>()
        val puerto = Comparador("uso-puerto-transacciones")
        secciones += medir(Comparador("membresia")) { compararMembresia(it, motor, membresia) }
        conjuntosMotor.forEach { (nombre, casos) ->
            secciones += medir(Comparador(nombre.removeSuffix(".json"))) { c ->
                etapa = "Motor: $nombre"
                casos.forEachIndexed { i, caso -> compararCasoMotor(c, motor, caso.obj(), "#$i", toStringArt); avanzar() }
            }
        }
        secciones += medir(Comparador("puntajes")) { c -> etapa = "Puntajes y niveles"; puntajes.forEachIndexed { i, p -> compararPuntaje(c, p.obj(), "#$i", toStringArt); avanzar() } }
        secciones += medir(Comparador("indicadores")) { c -> etapa = "Indicadores"; indicadores.forEachIndexed { i, x -> compararIndicador(c, x.obj(), "#$i"); avanzar() } }
        secciones += medir(Comparador("gasto-referencia")) { c -> etapa = "Gasto de referencia"; gasto.forEachIndexed { i, x -> compararGasto(c, puerto, x.obj(), "#$i"); avanzar() } }

        progreso.informar(total, total, "Terminado")
        return Informe(construccionTexto, integridad, control, secciones, puerto, listOf(toStringArt), (System.nanoTime() - inicio) / 1_000_000)
    }

    private inline fun medir(c: Comparador, bloque: (Comparador) -> Unit): Comparador {
        val t = System.nanoTime()
        bloque(c)
        c.milisegundos = (System.nanoTime() - t) / 1_000_000
        return c
    }

    // ------------------------------------------------------------ integridad

    private fun comprobarIntegridad(c: Comparador, manifiesto: JObj, construccion: JObj) {
        c.igual("formato del manifiesto", "finsana-vectores-dorados", manifiesto["formato"].str())
        c.igual("versión del manifiesto", "1", manifiesto["version"].num().literal)
        c.igual("VersionModelo del dominio compilado", manifiesto["versionModelo"].str(), VersionModelo.completa)
        c.igual("SHA-256 del FCL empaquetado", manifiesto["fcl"].obj()["sha256"].str(), sha256(recursos.bytes("fcl/finsana.fcl")))
        val listados = manifiesto["archivos"].arr().map { it.obj() }
        listados.forEach { a ->
            val nombre = a["nombre"].str()
            c.igual("SHA-256 de $nombre", a["sha256"].str(), sha256(recursos.bytes("vectores/v1/$nombre")))
        }
        // El manifiesto no se describe a sí mismo: se compara con la huella registrada al compilar.
        val registrados = construccion["vectores"].arr().associate { it.obj()["ruta"].str().substringAfterLast('/') to it.obj()["sha256"].str() }
        c.igual("SHA-256 de manifiesto.json (registrado al compilar)", registrados["manifiesto.json"], sha256(recursos.bytes("vectores/v1/manifiesto.json")))
        c.igual("archivos empaquetados = manifiesto + manifiesto.json", (listados.map { it["nombre"].str() } + "manifiesto.json").sorted(), registrados.keys.sorted())
    }

    // ------------------------------------------------------------ control negativo

    /**
     * Inyecta discrepancias conocidas por los MISMOS caminos de comparación que se usan con los datos reales y exige que
     * cada una produzca exactamente un fallo. Si no, el comparador no es fiable y el veredicto es CONTROL_NEGATIVO_FALLIDO.
     */
    private fun controlNegativo(motor: MotorDifusoReferencia, casoReal: JObj): ResultadoControl {
        val detalle = ArrayList<String>()
        var detectadas = 0
        var inyectadas = 0
        val ignorar = Observacion("ignorada", "")

        /**
         * Ejecuta la comparación sin alterar (línea base) y la alterada, cada una con su comparador. Se exige que la
         * alterada tenga EXACTAMENTE un fallo más que la base: así una discrepancia real del dispositivo en el mismo caso
         * no se confunde con un fallo del comparador.
         */
        fun inyectar(nombre: String, base: (Comparador) -> Unit, alterada: (Comparador) -> Unit) {
            inyectadas++
            val cb = Comparador("base").also(base)
            val ca = Comparador("alterada").also(alterada)
            val nuevos = ca.fallos - cb.fallos
            if (nuevos == 1L) detectadas++
            detalle += "$nombre: base=${cb.fallos} alterada=${ca.fallos} -> detectados=$nuevos (se esperaba 1)" +
                (ca.ejemplos.lastOrNull()?.let { "\n    $it" } ?: "")
        }

        inyectar("1 ulp en un double", { it.bits("control", 1.0, 1.0) }, { it.bits("control", 1.0, Math.nextUp(1.0)) })
        inyectar("cadena decimal distinta", { it.igual("control", "12.50", "12.50") }, { it.igual("control", "12.50", "12.51") })
        val b = recursos.bytes("vectores/v1/motor-casos.json")
        val alterado = b.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        inyectar("SHA-256 con un bit cambiado", { it.igual("control", sha256(b), sha256(b)) }, { it.igual("control", sha256(b), sha256(alterado)) })

        val salud = casoReal["salud"].obj()
        val saludAlterada = JObj(salud.campos + ("bruto" to JNum(Math.nextUp(salud["bruto"].num().double()).toString())))
        inyectar(
            "puntaje bruto de salud del primer caso real + 1 ulp",
            { compararCasoMotor(it, motor, casoReal, "control", ignorar) },
            { compararCasoMotor(it, motor, JObj(casoReal.campos + ("salud" to saludAlterada)), "control", ignorar) },
        )

        val traza = casoReal["traza"].arr()
        val primera = traza.first().arr()
        val reglaAlterada = JArr(listOf(primera[0], primera[1], JNum(Math.nextDown(primera[2].num().double()).toString()), primera[3]))
        inyectar(
            "grado de la primera regla del primer caso real − 1 ulp",
            { compararCasoMotor(it, motor, casoReal, "control", ignorar) },
            { compararCasoMotor(it, motor, JObj(casoReal.campos + ("traza" to JArr(listOf(reglaAlterada) + traza.drop(1)))), "control", ignorar) },
        )

        // 1.00 * 100 / 800 = 0.125 -> HALF_UP -> 0.13. Con 0.12 como esperado (lo que daría HALF_EVEN), el comparador
        // debe señalarlo.
        fun indicador(esperado: String) = JObj(
            mapOf(
                "tipo" to JStr("cargaDeuda"),
                "entrada" to JObj(mapOf("cuotasPrevistas" to JStr("1.00"), "ingresosNetos" to JStr("800.00"))),
                "resultado" to JObj(mapOf("valor" to JStr(esperado))),
            ),
        )
        inyectar("indicador HALF_UP con esperado 0.12 en vez de 0.13", { compararIndicador(it, indicador("0.13"), "control") }, { compararIndicador(it, indicador("0.12"), "control") })

        return ResultadoControl(inyectadas, detectadas, detalle)
    }

    // ------------------------------------------------------------ membresía

    private fun compararMembresia(c: Comparador, motor: MotorDifusoReferencia, m: JObj) {
        etapa = "Pertenencia (entradas)"
        m["entradas"].arr().forEach { ev ->
            val v = ev.obj()
            val nombre = v["variable"].str()
            val variable = motor.entradas.getValue(nombre)
            val desde = v["x"].obj()["desdeCentesimas"].num().int()
            v["terminos"].obj().campos.forEach { (termino, valores) ->
                val t = variable.terminos.getValue(termino)
                valores.arr().forEachIndexed { k, esperado ->
                    val x = BigDecimal.valueOf((desde + k).toLong(), 2).toDouble()
                    c.bits("$nombre.$termino x=${desde + k}/100", esperado.num().double(), t.mu(x))
                    avanzar()
                }
            }
        }
        etapa = "Pertenencia (salidas)"
        m["salidas"].arr().forEach { sv ->
            val v = sv.obj()
            val nombre = v["variable"].str()
            val variable = motor.salidas.getValue(nombre)
            val xs = motor.abscisas(nombre)
            val rango = requireNotNull(variable.rango)
            c.igual("$nombre puntos", v["puntos"].num().int(), xs.size)
            c.bits("$nombre paso", v["paso"].num().double(), (rango.endInclusive - rango.start) / xs.size)
            v["x"].arr().forEachIndexed { i, x -> c.bits("$nombre x[$i]", x.num().double(), xs[i]) }
            v["terminos"].obj().campos.forEach { (termino, valores) ->
                val t = variable.terminos.getValue(termino)
                valores.arr().forEachIndexed { i, esperado -> c.bits("$nombre.$termino x[$i]", esperado.num().double(), t.mu(xs[i])); avanzar() }
            }
        }
    }

    // ------------------------------------------------------------ motor, puntajes y niveles

    private fun compararCasoMotor(c: Comparador, motor: MotorDifusoReferencia, caso: JObj, id: String, obs: Observacion) {
        val e = caso["e"].arr().map { it.str() }
        val ev = caso["ev"].arr().map { it.num().double() }
        // Igual que AnalisisService: indicador (BigDecimal, escala 2) -> toDouble -> EntradaDifusa -> recortada().
        val entrada = EntradaDifusa(BigDecimal(e[0]).toDouble(), BigDecimal(e[1]).toDouble(), BigDecimal(e[2]).toDouble()).recortada()
        c.bits("$id ev.tasa", ev[0], entrada.tasaExcedente)
        c.bits("$id ev.carga", ev[1], entrada.cargaDeuda)
        c.bits("$id ev.cobertura", ev[2], entrada.coberturaEmergencia)

        val r = motor.evaluar(mapOf("tasa_ahorro" to entrada.tasaExcedente, "deuda_ingreso" to entrada.cargaDeuda, "meses_emergencia" to entrada.coberturaEmergencia))
        compararSalida(c, "$id salud", caso["salud"].obj(), r.valores.getValue("salud_financiera"), { Niveles.salud(it).name }, obs)
        compararSalida(c, "$id riesgo", caso["riesgo"].obj(), r.valores.getValue("riesgo_financiero"), { Niveles.riesgo(it).name }, obs)

        // Traza como la produce el adaptador: reglas con grado > 0, ordenadas por bloque y número.
        val obtenida = r.activaciones.filter { it.grado > 0.0 }.sortedWith(compareBy({ it.bloque }, { it.numero }))
        val esperada = caso["traza"].arr().map { it.arr() }
        c.igual("$id traza: reglas activas", esperada.map { "${it[0].str()}#${it[1].num().int()}" }, obtenida.map { "${it.bloque}#${it.numero}" })
        esperada.zip(obtenida).forEach { (x, o) ->
            val regla = "${o.bloque}#${o.numero}"
            c.bits("$id traza $regla grado", x[2].num().double(), o.grado)
            c.igual("$id traza $regla grado a 6 decimales", x[3].str(), BigDecimal.valueOf(o.grado).setScale(6, RoundingMode.HALF_UP).toPlainString())
        }
    }

    private fun compararSalida(c: Comparador, id: String, esperado: JObj, bruto: Double, nivel: (BigDecimal) -> String, obs: Observacion) {
        val literal = esperado["bruto"].num()
        c.bits("$id bruto", literal.double(), bruto)
        obs.registrar(literal.literal == bruto.toString()) { "$id: JDK 25 \"${literal.literal}\", Android \"$bruto\"" }
        val mostrado = ParametrosModelo.puntajeMostrado(bruto)
        c.igual("$id original (6 dec)", esperado["original"].str(), ParametrosModelo.puntajeOriginal(bruto).toPlainString())
        c.igual("$id mostrado (2 dec)", esperado["mostrado"].str(), mostrado.toPlainString())
        c.igual("$id nivel", esperado["nivel"].str(), nivel(mostrado))
    }

    private fun compararPuntaje(c: Comparador, p: JObj, id: String, obs: Observacion) {
        val literal = p["bruto"].num()
        val d = literal.double()
        obs.registrar(p["corto"].str() == d.toString()) { "puntajes $id: JDK 25 \"${p["corto"].str()}\", Android \"$d\"" }
        c.igual("$id valor binario exacto", p["exacto"].str(), BigDecimal(d).toPlainString())
        val mostrado = ParametrosModelo.puntajeMostrado(d)
        c.igual("$id original (6 dec)", p["original"].str(), ParametrosModelo.puntajeOriginal(d).toPlainString())
        c.igual("$id mostrado (2 dec)", p["mostrado"].str(), mostrado.toPlainString())
        c.igual("$id nivel salud", p["nivelSalud"].str(), Niveles.salud(mostrado).name)
        c.igual("$id nivel riesgo", p["nivelRiesgo"].str(), Niveles.riesgo(mostrado).name)
    }

    // ------------------------------------------------------------ indicadores (IndicadorFinancieroService real)

    private val indicadores = IndicadorFinancieroService()

    private fun texto(calculo: Calculo): String = when (calculo) {
        is Calculo.Valor -> "valor:" + calculo.valor.toPlainString()
        is Calculo.NoCalculable -> "noCalculable:" + calculo.motivo.name
    }

    private fun esperado(resultado: JObj): String =
        resultado.opcional("valor")?.let { "valor:" + it.str() } ?: ("noCalculable:" + resultado["noCalculable"].str())

    private fun compararIndicador(c: Comparador, caso: JObj, id: String) {
        val tipo = caso["tipo"].str()
        val e = caso["entrada"].obj()
        fun bd(clave: String) = BigDecimal(e[clave].str())
        val obtenido: Calculo = when (tipo) {
            "tasaExcedente" -> {
                val f = FlujoPeriodo(bd("ingresosNetos"), bd("gastosConsumo"), bd("pagosDeudaReales"))
                c.igual("$id egresosTotales", caso["egresosTotales"].str(), f.egresosTotales.toPlainString())
                c.igual("$id excedente", caso["excedente"].str(), f.excedente.toPlainString())
                indicadores.tasaExcedente(f)
            }
            "cargaDeuda" -> indicadores.cargaDeuda(bd("cuotasPrevistas"), bd("ingresosNetos"))
            "coberturaEmergencia" -> {
                val esencial = e["gastoEsencialMensual"].strONulo()
                val ref = if (esencial == null) {
                    ReferenciaGasto.NoDisponible(MotivoNoCalculo.SIN_REFERENCIA_DE_GASTO)
                } else {
                    ReferenciaGasto.Disponible(MetodoGastoReferencia.ESTIMADO_USUARIO, emptyList(), BigDecimal(esencial), bd("cuotasPrevistas"))
                }
                indicadores.coberturaEmergencia(bd("reservaEmergencia"), ref)
            }
            "deudaActivos" -> {
                val p = PosicionPatrimonial(
                    bd("activosTotales"), bd("activosLiquidos"), bd("inversiones"), bd("reservaEmergencia"),
                    bd("saldoDeudas"), bd("pasivosRegistrados"), BigDecimal.ZERO,
                )
                c.igual("$id pasivosTotales", caso["pasivosTotales"].str(), p.pasivosTotales.toPlainString())
                indicadores.deudaActivos(p)
            }
            else -> throw IllegalArgumentException("Tipo de indicador desconocido: $tipo")
        }
        c.igual("$id $tipo", esperado(caso["resultado"].obj()), texto(obtenido))
    }

    // ------------------------------------------------------------ gasto de referencia (GastoReferenciaService real)

    /** Registradora del puerto Transacciones: solo anota entradas. No valida atomicidad ni persistencia. */
    private val transacciones = TransaccionesRegistradora()

    private fun compararGasto(c: Comparador, puerto: Comparador, caso: JObj, id: String) {
        val mes = YearMonth.parse(caso["mesAnalizado"].str())
        val anteriores = caso["anteriores"].arr().map { it.obj() }
        val estados = anteriores.mapNotNull { a -> a["estado"].strONulo()?.let { YearMonth.parse(a["mes"].str()) to EstadoPeriodo.valueOf(it) } }.toMap()
        val totales = anteriores.associate { a ->
            YearMonth.parse(a["mes"].str()) to a["totales"].arr().map { t ->
                val x = t.arr()
                TotalMovimientos(TipoMovimiento.valueOf(x[0].str()), x[1].strONulo()?.let { CategoriaMovimiento.valueOf(it) }, BigDecimal(x[2].str()), 1)
            }
        }
        val saldo = SaldoPeriodo(
            periodoId = 1, fechaSaldo = mes.atEndOfMonth(), capturadoEn = Instant.EPOCH,
            procedencia = ProcedenciaSaldos.DECLARADO_USUARIO,
            // Mismos valores que Fixtures.posicion del backend; el servicio solo usa las cuotas previstas.
            posicion = PosicionPatrimonial(
                BigDecimal("100000"), BigDecimal("10000"), BigDecimal("5000"), BigDecimal("7200"),
                BigDecimal("20000"), BigDecimal("5000"), BigDecimal(caso["cuotasPrevistas"].str()),
            ),
            gastoEsencialEstimado = caso["gastoEsencialEstimado"].strONulo()?.let { BigDecimal(it) },
            requiereReconfirmacion = false,
        )
        transacciones.reiniciar()
        val ref = GastoReferenciaService(MovimientosEnMemoria(totales), PeriodosEnMemoria(estados), transacciones).calcular(1L, mes, saldo)
        // Una comprobación del puerto por caso (contada aparte de v1): una sola entrada de lectura, nueva y no anidada,
        // con el nombre que ya usaba @Transactional. El literal es a propósito: detecta un cambio de nombre.
        puerto.igual(
            "$id entradas al puerto",
            listOf("lectura:nueva:com.finsana.finanzas.domain.GastoReferenciaService.calcular"),
            transacciones.entradas.map { it.toString() },
        )
        val esperado = caso["resultado"].obj()
        when (ref) {
            is ReferenciaGasto.Disponible -> {
                c.igual("$id tipo de resultado", "disponible", if (esperado.opcional("metodo") != null) "disponible" else "noDisponible")
                if (esperado.opcional("metodo") != null) {
                    c.igual("$id metodo", esperado["metodo"].str(), ref.metodo.name)
                    c.igual("$id mesesUtilizados", esperado["mesesUtilizados"].arr().map { it.str() }, ref.mesesUtilizados.map { it.toString() })
                    c.igual("$id gastoEsencialMensual", esperado["gastoEsencialMensual"].str(), ref.gastoEsencialMensual.toPlainString())
                    c.igual("$id cuotasPrevistas", esperado["cuotasPrevistas"].str(), ref.cuotasPrevistas.toPlainString())
                    c.igual("$id gastoReferenciaMensual", esperado["gastoReferenciaMensual"].str(), ref.gastoReferenciaMensual.toPlainString())
                }
            }
            is ReferenciaGasto.NoDisponible -> c.igual("$id noDisponible", esperado.opcional("noDisponible")?.str(), ref.motivo.name)
        }
    }
}

/** Puerto simulado: solo responde `totales` del mes pedido; cualquier otra operación es un error de la prueba. */
private class MovimientosEnMemoria(private val porMes: Map<YearMonth, List<TotalMovimientos>>) : MovimientoRepositorio {
    override fun totales(usuarioId: Long, desde: LocalDate, hastaExclusivo: LocalDate): List<TotalMovimientos> {
        val mes = YearMonth.from(desde)
        require(desde == mes.atDay(1) && hastaExclusivo == mes.plusMonths(1).atDay(1)) { "Rango inesperado $desde..$hastaExclusivo" }
        return porMes[mes] ?: emptyList()
    }

    override fun guardar(usuarioId: Long, datos: DatosMovimiento, ahora: Instant): Movimiento = noUsado()
    override fun buscar(usuarioId: Long, id: Long): Movimiento? = noUsado()
    override fun reemplazar(usuarioId: Long, id: Long, datos: DatosMovimiento, ahora: Instant): Movimiento? = noUsado()
    override fun eliminar(usuarioId: Long, id: Long): Boolean = noUsado()
    override fun listar(usuarioId: Long, filtro: FiltroMovimientos, pagina: Int, tamano: Int): Pagina<Movimiento> = noUsado()
    override fun totalesFiltrados(usuarioId: Long, filtro: FiltroMovimientos): List<TotalMovimientos> = noUsado()
}

/** Puerto simulado: solo responde `estados`. No hay bloqueos ni transacciones en esta prueba. */
private class PeriodosEnMemoria(private val estados: Map<YearMonth, EstadoPeriodo>) : PeriodoRepositorio {
    override fun estados(usuarioId: Long, meses: Collection<YearMonth>): Map<YearMonth, EstadoPeriodo> = estados.filterKeys { it in meses }

    override fun obtenerOCrearBloqueado(usuarioId: Long, mes: YearMonth, ahora: Instant): Periodo = noUsado()
    override fun buscarBloqueado(usuarioId: Long, mes: YearMonth): Periodo? = noUsado()
    override fun buscar(usuarioId: Long, mes: YearMonth): Periodo? = noUsado()
    override fun guardarEstado(periodo: Periodo, estado: EstadoPeriodo, cerradoEn: Instant?, ahora: Instant): Periodo = noUsado()
}

private fun noUsado(): Nothing = throw UnsupportedOperationException("Operación no usada por esta verificación")
