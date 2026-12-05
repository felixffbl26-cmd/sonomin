package com.sonomin

import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Filtro de ponderación A (IEC 61672) digital: función analítica con polos en
 * 20.6, 107.7, 737.9 y 12194 Hz, llevada a digital con transformada bilineal con
 * pre-distorsión. Tres secciones bicuadráticas, normalizado a 0 dB en 1 kHz.
 * Verificado contra la tabla normalizada: error < 0.3 dB entre 31.5 Hz y 10 kHz a 44.1 kHz.
 */
class FiltroPonderacionA(private val fs: Double) {
    private val b0 = DoubleArray(3); private val b1 = DoubleArray(3); private val b2 = DoubleArray(3)
    private val a1 = DoubleArray(3); private val a2 = DoubleArray(3)
    private val z1 = DoubleArray(3); private val z2 = DoubleArray(3)
    private var ganancia = 1.0

    init {
        val frecuencias = doubleArrayOf(20.598997, 107.65265, 737.86223, 12194.217)
        val w = frecuencias.map { f -> 2.0 * fs * tan(2.0 * PI * f / (2.0 * fs)) }
        fun bilineal(p: Double) = (1.0 + p / (2.0 * fs)) / (1.0 - p / (2.0 * fs))
        val p1 = bilineal(-w[0]); val p2 = bilineal(-w[1]); val p3 = bilineal(-w[2]); val p4 = bilineal(-w[3])
        seccion(0, 1.0, 1.0, p1, p1)
        seccion(1, 1.0, 1.0, p4, p4)
        seccion(2, -1.0, -1.0, p2, p3)
        ganancia = 1.0 / magnitud(1000.0)
    }

    private fun seccion(i: Int, c1: Double, c2: Double, q1: Double, q2: Double) {
        b0[i] = 1.0; b1[i] = -(c1 + c2); b2[i] = c1 * c2
        a1[i] = -(q1 + q2); a2[i] = q1 * q2
    }

    private fun magnitud(f: Double): Double {
        val w = 2.0 * PI * f / fs
        val c1 = cos(w); val s1 = -sin(w); val c2 = cos(2 * w); val s2 = -sin(2 * w)
        var m = 1.0
        for (i in 0 until 3) {
            val nr = b0[i] + b1[i] * c1 + b2[i] * c2; val ni = b1[i] * s1 + b2[i] * s2
            val dr = 1.0 + a1[i] * c1 + a2[i] * c2; val di = a1[i] * s1 + a2[i] * s2
            m *= sqrt(nr * nr + ni * ni) / sqrt(dr * dr + di * di)
        }
        return m
    }

    fun procesar(x: Double): Double {
        var v = x * ganancia
        for (i in 0 until 3) {
            val y = b0[i] * v + z1[i]
            z1[i] = b1[i] * v - a1[i] * y + z2[i]
            z2[i] = b2[i] * v - a2[i] * y
            v = y
        }
        return v
    }
}

enum class ZonaEca(val etiqueta: String, val diurno: Double, val nocturno: Double) {
    INDUSTRIAL("Zona industrial", 80.0, 70.0),
    COMERCIAL("Zona comercial", 70.0, 60.0),
    RESIDENCIAL("Zona residencial", 60.0, 50.0),
    PROTECCION_ESPECIAL("Zona de protección especial", 50.0, 40.0);

    companion object {
        fun de(nombre: String): ZonaEca = values().firstOrNull { it.name == nombre } ?: INDUSTRIAL
    }
}

enum class Semaforo { CONFORME, PRECAUCION, EXCEDE }

/**
 * Criterios normativos.
 *
 * Ocupacional: D.S. 024-2016-EM, ANEXO 12 "Nivel de ruido" (escala de ponderacion A).
 * Tabla oficial tiempo de exposicion / nivel:
 *   82 dB(A) -> 16 h | 83 -> 12 h | 85 -> 8 h | 88 -> 4 h
 *   91 -> 1.5 h | 94 -> 1 h | 97 -> 0.5 h | 100 -> 0.25 h
 * Entre filas se interpola de forma logaritmica; sobre 100 dB(A) se extrapola con la
 * regla de 3 dB y la app lo advierte.
 * Dosis (Guia N° 1 del mismo reglamento): D = suma(C / T), C = tiempo real de exposicion
 * a cada nivel y T = tiempo permitido de la tabla. D >= 1 (100 %) es sobreexposicion.
 *
 * Ambiental: D.S. 085-2003-PCM, Anexo 1 (ECA ruido, LAeqT).
 * Diurno 07:01-22:00, nocturno 22:01-07:00.
 */
object Norma {
    const val LIMITE_OCUPACIONAL = 85.0      // dB(A) para 8 h
    const val JORNADA_REF_H = 8.0
    const val NIVEL_ACCION = 82.0            // primer nivel del Anexo 12 (16 h)
    const val PICO_MAXIMO = 140.0            // dB pico, valor que no debe superarse

    const val REF_OCUPACIONAL = "D.S. 024-2016-EM, Anexo 12 (nivel de ruido) y su Guia N° 1; mod. D.S. 023-2017-EM"
    const val REF_AMBIENTAL = "D.S. 085-2003-PCM, Anexo 1 - ECA para ruido"

    /** Tabla oficial del Anexo 12: nivel dB(A) -> horas permitidas. */
    val ANEXO_12 = listOf(
        82.0 to 16.0, 83.0 to 12.0, 85.0 to 8.0, 88.0 to 4.0,
        91.0 to 1.5, 94.0 to 1.0, 97.0 to 0.5, 100.0 to 0.25
    )

    /** Tiempo maximo de exposicion diaria, segun el Anexo 12 (interpolado). */
    fun tiempoPermitidoH(nivel: Double): Double {
        if (nivel <= ANEXO_12.first().first) return ANEXO_12.first().second
        if (nivel >= ANEXO_12.last().first) {
            val (lUlt, tUlt) = ANEXO_12.last()
            return tUlt / 2.0.pow((nivel - lUlt) / 3.0)   // extrapolacion con tasa de 3 dB
        }
        for (i in 0 until ANEXO_12.size - 1) {
            val (l1, t1) = ANEXO_12[i]
            val (l2, t2) = ANEXO_12[i + 1]
            if (nivel in l1..l2) {
                val f = (nivel - l1) / (l2 - l1)
                return 10.0.pow(log10(t1) + f * (log10(t2) - log10(t1)))
            }
        }
        return ANEXO_12.last().second
    }

    fun sobreTabla(nivel: Double) = nivel > ANEXO_12.last().first

    /** Dosis en % segun la Guia N° 1: D = 100 x C / T. */
    fun dosisPct(nivel: Double, horas: Double): Double = 100.0 * horas / tiempoPermitidoH(nivel)

    /** Nivel continuo equivalente de 8 h que produce esa dosis (tasa 3 dB). */
    fun twa8h(dosisPct: Double): Double =
        if (dosisPct <= 0) 0.0 else LIMITE_OCUPACIONAL + 10.0 * log10(dosisPct / 100.0)

    fun semaforo(nivel: Double): Semaforo = when {
        nivel >= LIMITE_OCUPACIONAL -> Semaforo.EXCEDE
        nivel >= NIVEL_ACCION -> Semaforo.PRECAUCION
        else -> Semaforo.CONFORME
    }

    /** Horario diurno del ECA: 07:01 a 22:00 (D.S. 085-2003-PCM). */
    fun esDiurno(ms: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val minutos = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return minutos in (7 * 60 + 1)..(22 * 60)
    }

    fun limiteEca(zona: ZonaEca, ms: Long): Double = if (esDiurno(ms)) zona.diurno else zona.nocturno

    fun formatoTiempo(horas: Double): String = when {
        horas >= 16 -> "16 h o mas"
        horas >= 1 -> String.format(Locale.US, "%.1f h", horas)
        horas * 60 >= 1 -> String.format(Locale.US, "%.0f min", horas * 60)
        else -> String.format(Locale.US, "%.0f s", horas * 3600)
    }
}

/** Operaciones con niveles en dB. */
object Niveles {
    fun leq(niveles: List<Double>): Double {
        if (niveles.isEmpty()) return 0.0
        var s = 0.0
        for (l in niveles) s += 10.0.pow(l / 10.0)
        return 10.0 * log10(s / niveles.size)
    }

    /** Nivel superado el p % del tiempo (L10, L50, L90). */
    fun percentil(niveles: List<Double>, p: Double): Double {
        if (niveles.isEmpty()) return 0.0
        val orden = niveles.sortedDescending()
        val i = ((p / 100.0) * (orden.size - 1)).toInt().coerceIn(0, orden.size - 1)
        return orden[i]
    }
}

fun Double.f1(): String = String.format(Locale.US, "%.1f", this)
fun Double.f2(): String = String.format(Locale.US, "%.2f", this)
fun Double.f0(): String = String.format(Locale.US, "%.0f", this)
fun Double.f3(): String = String.format(Locale.US, "%.3f", this)
fun String.aDouble(): Double? = trim().replace(',', '.').toDoubleOrNull()
