package com.sonomin

import java.util.Calendar
import kotlin.math.pow
import kotlin.math.sqrt

data class ResumenPunto(
    val punto: String,
    val ambito: String,
    val n: Int,
    val leq: Double,
    val lmax: Double,
    val este: Double?,
    val norte: Double?,
    val cota: Double?,
    val zonaEca: String,
    val horasExposicion: Double
) {
    val tiempoPermitidoH: Double get() = Norma.tiempoPermitidoH(leq)
    val dosisPct: Double get() = Norma.dosisPct(leq, horasExposicion)
}

data class ResumenGeneral(
    val n: Int,
    val leqGlobal: Double,
    val maximo: Double,
    val nExcede: Int,
    val nPrecaucion: Int,
    val nConforme: Int,
    val nSinCalibrar: Int,
    val nSaturadas: Int
)

data class PuntoMapa(val nombre: String, val este: Double, val norte: Double, val nivel: Double)

private val SUFIJO_SECUENCIA = Regex("-(T\\d{3,}|M\\d{3,}|H\\d{2,})$")

/** Nombre de la estacion base: quita el sufijo de secuencia -T001 (recorrido), -M001 (monitoreo) o -H01 (jornada). */
fun estacionDe(punto: String): String {
    val limpio = punto.trim()
    return limpio.replace(SUFIJO_SECUENCIA, "").trim().ifBlank { limpio }
}

data class Rejilla(
    val eMin: Double, val eMax: Double, val nMin: Double, val nMax: Double,
    val columnas: Int, val filas: Int, val valores: Array<DoubleArray>
)

data class Prediccion(val nivel: Double, val vecinos: List<Pair<PuntoMapa, Double>>)

data class Validacion(val rmse: Double, val errorMedioAbs: Double, val n: Int, val detalle: List<Triple<String, Double, Double>>)

data class Regresion(val a: Double, val b: Double, val r2: Double, val n: Int)

object Analisis {

    fun resumen(ms: List<Medicion>): ResumenGeneral {
        if (ms.isEmpty()) return ResumenGeneral(0, 0.0, 0.0, 0, 0, 0, 0, 0)
        val sem = ms.map { Norma.semaforo(it.leq) }
        return ResumenGeneral(
            n = ms.size,
            leqGlobal = Niveles.leq(ms.map { it.leq }),
            maximo = ms.maxOf { it.lmax },
            nExcede = sem.count { it == Semaforo.EXCEDE },
            nPrecaucion = sem.count { it == Semaforo.PRECAUCION },
            nConforme = sem.count { it == Semaforo.CONFORME },
            nSinCalibrar = ms.count { !it.calibrado },
            nSaturadas = ms.count { it.saturacionPct > 1.0 }
        )
    }

    /** Agrupa por punto de medición; el Leq del punto es la media energética de sus mediciones. */
    fun porPunto(ms: List<Medicion>): List<ResumenPunto> =
        ms.groupBy { it.punto.trim().ifBlank { "(sin nombre)" } }.map { (nombre, lista) ->
            val conCoord = lista.filter { it.este != null && it.norte != null }
            ResumenPunto(
                punto = nombre,
                ambito = lista.first().ambito,
                n = lista.size,
                leq = Niveles.leq(lista.map { it.leq }),
                lmax = lista.maxOf { it.lmax },
                este = if (conCoord.isEmpty()) null else conCoord.map { it.este!! }.average(),
                norte = if (conCoord.isEmpty()) null else conCoord.map { it.norte!! }.average(),
                cota = lista.mapNotNull { it.cota }.let { if (it.isEmpty()) null else it.average() },
                zonaEca = lista.first().zonaEca,
                horasExposicion = lista.map { it.horasExposicion }.average()
            )
        }.sortedByDescending { it.leq }

    fun porFuente(ms: List<Medicion>): List<Pair<String, Double>> =
        ms.groupBy { it.fuenteRuido.ifBlank { "Sin especificar" } }
            .map { (f, l) -> f to Niveles.leq(l.map { it.leq }) }
            .sortedByDescending { it.second }

    /** Perfil horario: Leq por hora del día (0–23); null si no hay datos. */
    fun perfilHorario(ms: List<Medicion>): Array<Double?> {
        val grupos = Array(24) { mutableListOf<Double>() }
        val c = Calendar.getInstance()
        for (m in ms) {
            c.timeInMillis = m.inicioMs
            grupos[c.get(Calendar.HOUR_OF_DAY)].add(m.leq)
        }
        return Array(24) { h -> if (grupos[h].isEmpty()) null else Niveles.leq(grupos[h]) }
    }

    fun puntosMapa(ms: List<Medicion>, ambito: String?): List<PuntoMapa> =
        porPunto(ms.filter { ambito == null || it.ambito == ambito })
            .filter { it.este != null && it.norte != null }
            .map { PuntoMapa(it.punto, it.este!!, it.norte!!, it.leq) }

    // ------------------------------------------------ IDW (ponderación por inverso de la distancia)

    fun idw(puntos: List<PuntoMapa>, e: Double, n: Double, potencia: Double = 2.0, excluir: PuntoMapa? = null): Prediccion? {
        val base = puntos.filter { it !== excluir }
        if (base.isEmpty()) return null
        val dist = base.map { p -> p to sqrt((p.este - e).pow(2) + (p.norte - n).pow(2)) }
        dist.firstOrNull { it.second < 0.01 }?.let { return Prediccion(it.first.nivel, listOf(it.first to 1.0)) }
        val pesos = dist.map { (p, d) -> p to 1.0 / d.pow(potencia) }
        val suma = pesos.sumOf { it.second }
        val nivel = pesos.sumOf { it.first.nivel * it.second } / suma
        val vecinos = pesos.map { it.first to it.second / suma }.sortedByDescending { it.second }.take(4)
        return Prediccion(nivel, vecinos)
    }

    fun rejilla(puntos: List<PuntoMapa>, columnas: Int = 36, filas: Int = 36): Rejilla? {
        if (puntos.size < 3) return null
        var eMin = puntos.minOf { it.este }; var eMax = puntos.maxOf { it.este }
        var nMin = puntos.minOf { it.norte }; var nMax = puntos.maxOf { it.norte }
        val margen = maxOf(eMax - eMin, nMax - nMin, 10.0) * 0.12
        eMin -= margen; eMax += margen; nMin -= margen; nMax += margen
        // mantener proporción 1:1
        val ancho = eMax - eMin; val alto = nMax - nMin
        if (ancho > alto) { val d = (ancho - alto) / 2; nMin -= d; nMax += d } else { val d = (alto - ancho) / 2; eMin -= d; eMax += d }
        val valores = Array(filas) { fila ->
            DoubleArray(columnas) { col ->
                val e = eMin + (col + 0.5) / columnas * (eMax - eMin)
                val n = nMax - (fila + 0.5) / filas * (nMax - nMin)
                idw(puntos, e, n)?.nivel ?: 0.0
            }
        }
        return Rejilla(eMin, eMax, nMin, nMax, columnas, filas, valores)
    }

    /** Validación cruzada dejando uno fuera: cuánto se equivoca el modelo en puntos que no vio. */
    fun validacionCruzada(puntos: List<PuntoMapa>): Validacion? {
        if (puntos.size < 4) return null
        val detalle = puntos.mapNotNull { p ->
            idw(puntos, p.este, p.norte, excluir = p)?.let { Triple(p.nombre, p.nivel, it.nivel) }
        }
        val errores = detalle.map { it.third - it.second }
        return Validacion(
            rmse = sqrt(errores.map { it * it }.average()),
            errorMedioAbs = errores.map { kotlin.math.abs(it) }.average(),
            n = detalle.size,
            detalle = detalle
        )
    }

    // ------------------------------------------------ Tendencia (regresión lineal Leq vs día)

    fun tendencia(ms: List<Medicion>): Regresion? {
        if (ms.size < 3) return null
        val t0 = ms.minOf { it.inicioMs }
        val x = ms.map { (it.inicioMs - t0) / 86_400_000.0 }
        val y = ms.map { it.leq }
        if (x.maxOrNull() == x.minOrNull()) return null
        return regresion(x, y)
    }

    fun regresion(x: List<Double>, y: List<Double>): Regresion {
        val mx = x.average(); val my = y.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in x.indices) {
            sxy += (x[i] - mx) * (y[i] - my); sxx += (x[i] - mx).pow(2); syy += (y[i] - my).pow(2)
        }
        val b = if (sxx == 0.0) 0.0 else sxy / sxx
        val a = my - b * mx
        val r2 = if (sxx == 0.0 || syy == 0.0) 0.0 else (sxy * sxy) / (sxx * syy)
        return Regresion(a, b, r2, x.size)
    }

    // ------------------------------------------------ Simulador de jornada

    data class Tramo(val punto: String, val nivel: Double, val horas: Double) {
        val dosis: Double get() = Norma.dosisPct(nivel, horas)
    }

    fun dosisJornada(tramos: List<Tramo>): Pair<Double, Double> {
        val d = tramos.sumOf { it.dosis }
        return d to Norma.twa8h(d)
    }
}
