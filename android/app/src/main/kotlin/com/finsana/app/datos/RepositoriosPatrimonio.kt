package com.finsana.app.datos

import android.content.ContentValues
import android.database.Cursor
import com.finsana.finanzas.domain.Activo
import com.finsana.finanzas.domain.ActivoRepositorio
import com.finsana.finanzas.domain.DatosActivo
import com.finsana.finanzas.domain.DatosDeuda
import com.finsana.finanzas.domain.DatosPasivo
import com.finsana.finanzas.domain.Deuda
import com.finsana.finanzas.domain.DeudaRepositorio
import com.finsana.finanzas.domain.EdicionActivo
import com.finsana.finanzas.domain.EdicionDeuda
import com.finsana.finanzas.domain.Pasivo
import com.finsana.finanzas.domain.PasivoRepositorio
import com.finsana.finanzas.domain.PosicionActual
import com.finsana.finanzas.domain.PosicionPatrimonial
import com.finsana.finanzas.domain.PosicionPatrimonialRepositorio
import com.finsana.finanzas.domain.TipoActivo
import com.finsana.finanzas.domain.TipoDeuda
import java.math.BigDecimal
import java.text.Collator
import java.time.Instant
import java.util.Locale

/*
 * Repositorios SQLite de patrimonio: implementan los puertos del núcleo. Reglas comunes:
 * - TODA consulta lleva el propietario (`usuario_id`); no existe una búsqueda por id a secas. Ajeno o inexistente = null/false.
 * - Los importes se enlazan como TEXTO decimal (nunca como número) y las sumas se hacen aquí, con BigDecimal.
 * - Lo que se devuelve es lo que quedó guardado (se vuelve a leer), así una creación y una consulta posterior coinciden.
 * - No hay bloqueos por fila: la exclusión la dan el hilo de datos y la transacción (ver TransaccionesLocales).
 */

private val COLACION: Collator = Collator.getInstance(Locale("es", "MX"))

/** Orden estable y cercano al del backend: por nombre (sin distinguir mayúsculas ni acentos como letras distintas) y luego por id. */
private fun <T> List<T>.porNombreYId(nombre: (T) -> String, id: (T) -> Long): List<T> =
    sortedWith(Comparator { a, b -> COLACION.compare(nombre(a), nombre(b)).let { if (it != 0) it else id(a).compareTo(id(b)) } })

private fun Cursor.texto(i: Int): String = getString(i)

private fun Cursor.textoONulo(i: Int): String? = if (isNull(i)) null else getString(i)

private fun Cursor.bool(i: Int): Boolean = getInt(i) != 0

// ------------------------------------------------------------------------------------------------------ deudas

class DeudaRepositorioSqlite(private val almacen: Almacen) : DeudaRepositorio {

    private val columnas = "id, usuario_id, nombre, tipo, saldo_actual, pago_mensual, tasa_interes_anual, activa"

    private fun fila(c: Cursor) = Deuda(
        id = c.getLong(0),
        usuarioId = c.getLong(1),
        nombre = c.texto(2),
        tipo = TipoDeuda.valueOf(c.texto(3)),
        saldoActual = Formatos.leerDecimal(c.texto(4)),
        pagoMensual = Formatos.leerDecimal(c.texto(5)),
        tasaInteresAnual = c.textoONulo(6)?.let { Formatos.leerDecimal(it) },
        activa = c.bool(7),
    )

    override fun buscar(usuarioId: Long, id: Long): Deuda? =
        almacen.consultar("SELECT $columnas FROM deuda WHERE id = ? AND usuario_id = ?", id.toString(), usuarioId.toString(), mapa = ::fila).firstOrNull()

    override fun listar(usuarioId: Long, activa: Boolean?): List<Deuda> {
        val todas = if (activa == null) {
            almacen.consultar("SELECT $columnas FROM deuda WHERE usuario_id = ?", usuarioId.toString(), mapa = ::fila)
        } else {
            almacen.consultar("SELECT $columnas FROM deuda WHERE usuario_id = ? AND activa = ?", usuarioId.toString(), if (activa) "1" else "0", mapa = ::fila)
        }
        return todas.porNombreYId({ it.nombre }, { it.id })
    }

    override fun crear(usuarioId: Long, datos: DatosDeuda, ahora: Instant): Deuda {
        val instante = Formatos.instante(ahora)
        val valores = ContentValues().apply {
            put("usuario_id", usuarioId)
            put("nombre", datos.nombre)
            put("tipo", datos.tipo.name)
            put("saldo_actual", Formatos.decimal(datos.saldoActual))
            put("pago_mensual", Formatos.decimal(datos.pagoMensual))
            put("tasa_interes_anual", datos.tasaInteresAnual?.let { Formatos.decimal(it) })
            put("activa", if (datos.activa) 1 else 0)
            put("creado_en", instante)
            put("actualizado_en", instante)
        }
        val id = almacen.bd.insertOrThrow("deuda", null, valores)
        return checkNotNull(buscar(usuarioId, id)) { "La deuda recién creada no se encuentra" }
    }

    override fun editar(usuarioId: Long, id: Long, edicion: EdicionDeuda, ahora: Instant): Deuda? {
        // Se localiza por (id, propietario); el propietario y el saldo no se tocan aquí.
        val valores = ContentValues().apply {
            put("nombre", edicion.nombre)
            put("tipo", edicion.tipo.name)
            put("pago_mensual", Formatos.decimal(edicion.pagoMensual))
            put("tasa_interes_anual", edicion.tasaInteresAnual?.let { Formatos.decimal(it) })
            put("activa", if (edicion.activa) 1 else 0)
            put("actualizado_en", Formatos.instante(ahora))
        }
        if (almacen.bd.update("deuda", valores, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) == 0) return null
        return buscar(usuarioId, id)
    }

    override fun actualizarSaldo(usuarioId: Long, id: Long, nuevoSaldo: BigDecimal, ahora: Instant): Boolean {
        val valores = ContentValues().apply {
            put("saldo_actual", Formatos.decimal(nuevoSaldo))
            put("actualizado_en", Formatos.instante(ahora))
        }
        return almacen.bd.update("deuda", valores, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) > 0
    }
}

// ------------------------------------------------------------------------------------------------------ activos

class ActivoRepositorioSqlite(private val almacen: Almacen) : ActivoRepositorio {

    private val columnas = "id, usuario_id, nombre, tipo, valor, es_reserva_emergencia"

    private fun fila(c: Cursor) = Activo(
        id = c.getLong(0),
        usuarioId = c.getLong(1),
        nombre = c.texto(2),
        tipo = TipoActivo.valueOf(c.texto(3)),
        valor = Formatos.leerDecimal(c.texto(4)),
        esReservaEmergencia = c.bool(5),
    )

    override fun buscar(usuarioId: Long, id: Long): Activo? =
        almacen.consultar("SELECT $columnas FROM activo WHERE id = ? AND usuario_id = ?", id.toString(), usuarioId.toString(), mapa = ::fila).firstOrNull()

    override fun listar(usuarioId: Long): List<Activo> =
        almacen.consultar("SELECT $columnas FROM activo WHERE usuario_id = ?", usuarioId.toString(), mapa = ::fila).porNombreYId({ it.nombre }, { it.id })

    override fun crear(usuarioId: Long, datos: DatosActivo, ahora: Instant): Activo {
        val instante = Formatos.instante(ahora)
        val valores = ContentValues().apply {
            put("usuario_id", usuarioId)
            put("nombre", datos.nombre)
            put("tipo", datos.tipo.name)
            put("valor", Formatos.decimal(datos.valor))
            put("es_reserva_emergencia", 0)
            put("creado_en", instante)
            put("actualizado_en", instante)
        }
        val id = almacen.bd.insertOrThrow("activo", null, valores)
        return checkNotNull(buscar(usuarioId, id)) { "El activo recién creado no se encuentra" }
    }

    override fun editar(usuarioId: Long, id: Long, edicion: EdicionActivo, ahora: Instant): Activo? {
        // Solo nombre y valor: ni el propietario ni el tipo cambian.
        val valores = ContentValues().apply {
            put("nombre", edicion.nombre)
            put("valor", Formatos.decimal(edicion.valor))
            put("actualizado_en", Formatos.instante(ahora))
        }
        if (almacen.bd.update("activo", valores, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) == 0) return null
        return buscar(usuarioId, id)
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean =
        almacen.bd.delete("activo", "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) > 0

    override fun definirReservaEmergencia(usuarioId: Long, id: Long, esReserva: Boolean, ahora: Instant): Boolean {
        val valores = ContentValues().apply {
            put("es_reserva_emergencia", if (esReserva) 1 else 0)
            put("actualizado_en", Formatos.instante(ahora))
        }
        return almacen.bd.update("activo", valores, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) > 0
    }
}

// ------------------------------------------------------------------------------------------------------ pasivos

class PasivoRepositorioSqlite(private val almacen: Almacen) : PasivoRepositorio {

    private val columnas = "id, usuario_id, nombre, monto"

    private fun fila(c: Cursor) = Pasivo(c.getLong(0), c.getLong(1), c.texto(2), Formatos.leerDecimal(c.texto(3)))

    override fun buscar(usuarioId: Long, id: Long): Pasivo? =
        almacen.consultar("SELECT $columnas FROM pasivo WHERE id = ? AND usuario_id = ?", id.toString(), usuarioId.toString(), mapa = ::fila).firstOrNull()

    override fun listar(usuarioId: Long): List<Pasivo> =
        almacen.consultar("SELECT $columnas FROM pasivo WHERE usuario_id = ?", usuarioId.toString(), mapa = ::fila).porNombreYId({ it.nombre }, { it.id })

    override fun crear(usuarioId: Long, datos: DatosPasivo, ahora: Instant): Pasivo {
        val instante = Formatos.instante(ahora)
        val valores = ContentValues().apply {
            put("usuario_id", usuarioId)
            put("nombre", datos.nombre)
            put("monto", Formatos.decimal(datos.monto))
            put("creado_en", instante)
            put("actualizado_en", instante)
        }
        val id = almacen.bd.insertOrThrow("pasivo", null, valores)
        return checkNotNull(buscar(usuarioId, id)) { "El pasivo recién creado no se encuentra" }
    }

    override fun editar(usuarioId: Long, id: Long, datos: DatosPasivo, ahora: Instant): Pasivo? {
        val valores = ContentValues().apply {
            put("nombre", datos.nombre)
            put("monto", Formatos.decimal(datos.monto))
            put("actualizado_en", Formatos.instante(ahora))
        }
        if (almacen.bd.update("pasivo", valores, "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) == 0) return null
        return buscar(usuarioId, id)
    }

    override fun eliminar(usuarioId: Long, id: Long): Boolean =
        almacen.bd.delete("pasivo", "id = ? AND usuario_id = ?", arrayOf(id.toString(), usuarioId.toString())) > 0
}

// ------------------------------------------------------------------------------------------------------ posición actual

/**
 * Posición calculada con los datos vivos (para ayudar a declarar saldos; nunca se guarda sola como histórica).
 * Misma regla que el backend: la reserva está DENTRO de los activos líquidos y de los totales; las deudas inactivas no cuentan;
 * `actualizadoMasAntiguo` es la edición más antigua entre los datos incluidos. Las sumas son exactas (BigDecimal).
 */
class PosicionPatrimonialRepositorioSqlite(private val almacen: Almacen) : PosicionPatrimonialRepositorio {

    override fun actual(usuarioId: Long): PosicionActual {
        val u = usuarioId.toString()
        val activos = almacen.consultar("SELECT tipo, valor, es_reserva_emergencia, actualizado_en FROM activo WHERE usuario_id = ?", u) {
            Triple(TipoActivo.valueOf(it.texto(0)), Formatos.leerDecimal(it.texto(1)), it.bool(2)) to Formatos.leerInstante(it.texto(3))
        }
        val deudas = almacen.consultar("SELECT saldo_actual, pago_mensual, actualizado_en FROM deuda WHERE usuario_id = ? AND activa = 1", u) {
            Triple(Formatos.leerDecimal(it.texto(0)), Formatos.leerDecimal(it.texto(1)), Formatos.leerInstante(it.texto(2)))
        }
        val pasivos = almacen.consultar("SELECT monto, actualizado_en FROM pasivo WHERE usuario_id = ?", u) {
            Formatos.leerDecimal(it.texto(0)) to Formatos.leerInstante(it.texto(1))
        }
        fun suma(valores: List<BigDecimal>) = valores.fold(BigDecimal.ZERO) { a, b -> a + b }

        val posicion = PosicionPatrimonial(
            activosTotales = suma(activos.map { it.first.second }),
            activosLiquidos = suma(activos.filter { it.first.first == TipoActivo.LIQUIDO }.map { it.first.second }),
            inversiones = suma(activos.filter { it.first.first == TipoActivo.INVERSION }.map { it.first.second }),
            reservaEmergencia = suma(activos.filter { it.first.third }.map { it.first.second }),
            saldoDeudas = suma(deudas.map { it.first }),
            pasivosRegistrados = suma(pasivos.map { it.first }),
            cuotasPrevistas = suma(deudas.map { it.second }),
        )
        val masAntiguo = (activos.map { it.second } + deudas.map { it.third } + pasivos.map { it.second }).minOrNull()
        return PosicionActual(posicion, masAntiguo)
    }
}
