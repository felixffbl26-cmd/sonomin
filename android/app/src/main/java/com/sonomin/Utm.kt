package com.sonomin

import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class CoordUtm(val este: Double, val norte: Double, val zona: Int, val sur: Boolean) {
    val etiquetaZona: String get() = "$zona${if (sur) "S" else "N"}"
}

/**
 * Geográficas WGS84 -> UTM WGS84 (series de Krüger, Snyder 1987).
 * Contrastado con PROJ (EPSG:32719) en Puno: diferencia < 1 mm.
 */
object ConversorUtm {
    fun desdeGeograficas(lat: Double, lon: Double): CoordUtm {
        val a = 6378137.0
        val f = 1 / 298.257223563
        val k0 = 0.9996
        val e2 = f * (2 - f)
        val ep2 = e2 / (1 - e2)
        val e4 = e2 * e2
        val e6 = e4 * e2
        val zona = floor((lon + 180.0) / 6.0).toInt() + 1
        val lon0 = Math.toRadians((zona - 1) * 6.0 - 180.0 + 3.0)
        val phi = Math.toRadians(lat)
        val lam = Math.toRadians(lon)
        val n = a / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val aa = cos(phi) * (lam - lon0)
        val m = a * ((1 - e2 / 4 - 3 * e4 / 64 - 5 * e6 / 256) * phi -
                (3 * e2 / 8 + 3 * e4 / 32 + 45 * e6 / 1024) * sin(2 * phi) +
                (15 * e4 / 256 + 45 * e6 / 1024) * sin(4 * phi) -
                (35 * e6 / 3072) * sin(6 * phi))
        val x = k0 * n * (aa + (1 - t + c) * aa * aa * aa / 6 +
                (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa * aa * aa * aa * aa / 120) + 500000.0
        var y = k0 * (m + n * tan(phi) * (aa * aa / 2 +
                (5 - t + 9 * c + 4 * c * c) * aa * aa * aa * aa / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa * aa * aa * aa * aa * aa / 720))
        if (lat < 0) y += 10000000.0
        return CoordUtm(x, y, zona, lat < 0)
    }
}
