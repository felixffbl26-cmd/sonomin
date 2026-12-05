package com.sonomin

import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/**
 * Espectro por bandas de tercio de octava (31,5 Hz a 16 kHz, 28 bandas), sin ponderación (Z).
 * Se calcula con una FFT de 8192 puntos (ventana Hann) sobre las últimas muestras de cada bloque de 125 ms
 * y se suman las potencias de los bins que caen dentro de cada banda (bordes = centro · 2^(±1/6)).
 * Es una estimación para análisis (no sustituye un filtro IEC 61260 clase 1), y queda guardada con cada medición.
 */
object Espectro {
    val CENTROS = doubleArrayOf(
        31.5, 40.0, 50.0, 63.0, 80.0, 100.0, 125.0, 160.0, 200.0, 250.0, 315.0, 400.0, 500.0, 630.0,
        800.0, 1000.0, 1250.0, 1600.0, 2000.0, 2500.0, 3150.0, 4000.0, 5000.0, 6300.0, 8000.0,
        10000.0, 12500.0, 16000.0
    )
    val BANDAS: Int get() = CENTROS.size

    /** Texto guardado: niveles en dB por banda, un decimal, separados por '|' (mismo orden que CENTROS). */
    fun aTexto(niveles: DoubleArray): String = niveles.joinToString("|") { String.format(java.util.Locale.US, "%.1f", it) }

    fun deTexto(t: String): DoubleArray? {
        if (t.isBlank()) return null
        val p = t.split('|').mapNotNull { it.toDoubleOrNull() }
        return if (p.size == BANDAS) p.toDoubleArray() else null
    }

    /** Acumula potencia media por banda a lo largo de un tramo y la convierte a dB al terminar. */
    class Acumulador {
        private val suma = DoubleArray(BANDAS)
        private var n = 0
        fun agregar(potencias: DoubleArray?) {
            if (potencias == null || potencias.size != BANDAS) return
            for (i in 0 until BANDAS) suma[i] += potencias[i]
            n++
        }
        fun vacio() = n == 0
        /** Nivel por banda en dB(Z) = 10·log10(potencia media) + ajuste de calibración del celular. */
        fun niveles(offsetCal: Double): DoubleArray? {
            if (n == 0) return null
            return DoubleArray(BANDAS) { i -> 10.0 * log10((suma[i] / n).coerceAtLeast(1e-13)) + offsetCal }
        }
    }
}

/** Analizador en línea: guarda las últimas N muestras y devuelve la potencia media por banda de tercio. */
class AnalizadorTercios(private val fs: Double) {
    private val n = 8192
    private val ventana = DoubleArray(n) { 0.5 - 0.5 * cos(2.0 * PI * it / n) }
    private val sumaV2 = ventana.sumOf { it * it }
    private val anillo = DoubleArray(n)
    private var pos = 0
    private var llenas = 0
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private val cosT = DoubleArray(n / 2) { cos(2.0 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { -sin(2.0 * PI * it / n) }
    private val desde = IntArray(Espectro.BANDAS)
    private val hasta = IntArray(Espectro.BANDAS)   // exclusivo

    init {
        val df = fs / n
        val f = 2.0.pow(1.0 / 6.0)
        for (b in 0 until Espectro.BANDAS) {
            val c = Espectro.CENTROS[b]
            var a = Math.ceil(c / f / df).toInt().coerceAtLeast(1)
            var z = Math.ceil(c * f / df).toInt().coerceAtMost(n / 2 - 1)
            if (z <= a) { a = Math.round(c / df).toInt().coerceIn(1, n / 2 - 2); z = a + 1 }
            desde[b] = a; hasta[b] = z
        }
    }

    fun agregar(buf: ShortArray, cantidad: Int) {
        for (i in 0 until cantidad) {
            anillo[pos] = buf[i] / 32768.0
            pos = (pos + 1) % n
        }
        llenas = (llenas + cantidad).coerceAtMost(n)
    }

    /** Potencia media (muestras normalizadas ±1) por banda; null si todavía no hay 8192 muestras. */
    fun bandas(): DoubleArray? {
        if (llenas < n) return null
        for (i in 0 until n) { re[i] = anillo[(pos + i) % n] * ventana[i]; im[i] = 0.0 }
        fft()
        val salida = DoubleArray(Espectro.BANDAS)
        val norma = 2.0 / (n * sumaV2)
        for (b in 0 until Espectro.BANDAS) {
            var s = 0.0
            for (k in desde[b] until hasta[b]) s += re[k] * re[k] + im[k] * im[k]
            salida[b] = s * norma
        }
        return salida
    }

    private fun fft() {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val paso = n / len
            val mitad = len / 2
            var i = 0
            while (i < n) {
                for (k in 0 until mitad) {
                    val wr = cosT[k * paso]; val wi = sinT[k * paso]
                    val a = i + k; val b = a + mitad
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                }
                i += len
            }
            len = len shl 1
        }
    }
}

/**
 * Huella de integridad: SHA-256 de los campos que definen la medición, en un formato fijo (enteros y textos)
 * para que la página y el respaldo nocturno puedan recalcularla y comprobar que nada cambió.
 * Debe coincidir con huella() de SONOMIN_nube/procesamiento/respaldo_drive.py.
 */
object Huella {
    private const val SEP = "\u001F"

    private fun c2(v: Double): Long = Math.floor(v * 100.0 + 0.5).toLong()

    fun cadena(m: Medicion): String = listOf(
        "v1", m.uuid, m.inicioMs.toString(), Math.floor(m.duracionS * 1000.0 + 0.5).toLong().toString(),
        m.proyecto, m.punto, c2(m.leq).toString(), c2(m.lmax).toString(), c2(m.lmin).toString(),
        c2(m.l10).toString(), c2(m.l50).toString(), c2(m.l90).toString(), c2(m.offsetCal).toString(),
        if (m.calibrado) "1" else "0", m.serie, m.espectro, m.evaluador
    ).joinToString(SEP)

    fun de(m: Medicion): String = sha256(cadena(m).toByteArray(Charsets.UTF_8))

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
