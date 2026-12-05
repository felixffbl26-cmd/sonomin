package com.sonomin

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Una versión nueva publicada en GitHub Releases. */
data class VersionNueva(
    val versionCode: Int,
    val nombre: String,
    val notas: String,
    val urlApk: String,
    val sha256: String,
    val tamanoBytes: Long
)

sealed class EstadoActualizacion {
    object Nada : EstadoActualizacion()
    object Buscando : EstadoActualizacion()
    object AlDia : EstadoActualizacion()
    data class Disponible(val v: VersionNueva) : EstadoActualizacion()
    data class Descargando(val v: VersionNueva, val progreso: Float) : EstadoActualizacion()
    data class Lista(val v: VersionNueva, val ruta: String) : EstadoActualizacion()
    data class Error(val mensaje: String) : EstadoActualizacion()
}

/**
 * Actualización automática desde GitHub Releases (repositorio público). GitHub Actions compila y firma el APK y
 * publica la versión con el tag "app-<versionCode>" y una línea "sha256: <hex>" en la descripción.
 * Android siempre pide una confirmación para instalar: la app descarga, comprueba la huella y abre el instalador.
 */
object Actualizador {
    const val REPO = "felixffbl26-cmd/sonomin"

    fun versionActual(context: Context): Int = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
    } catch (e: Exception) { 0 }

    fun nombreActual(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    /** Pregunta a GitHub cuál es la última versión. Devuelve null si ya está al día; lanza Exception si no pudo preguntar. */
    suspend fun buscar(context: Context): VersionNueva? = withContext(Dispatchers.IO) {
        val con = (URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "SONOMIN-app")
        }
        try {
            if (con.responseCode == 404) return@withContext null          // todavía no hay ninguna versión publicada
            if (con.responseCode !in 200..299) throw java.io.IOException("GitHub respondió ${con.responseCode}")
            val j = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            val tag = j.optString("tag_name", "")
            val codigo = Regex("(\\d+)$").find(tag)?.value?.toIntOrNull() ?: return@withContext null
            if (codigo <= versionActual(context)) return@withContext null
            val activos = j.optJSONArray("assets") ?: return@withContext null
            var url = ""; var tam = 0L
            for (i in 0 until activos.length()) {
                val a = activos.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); tam = a.optLong("size"); break }
            }
            if (url.isEmpty()) return@withContext null
            val notas = j.optString("body", "")
            val sha = Regex("sha256:\\s*([0-9a-fA-F]{64})").find(notas)?.groupValues?.get(1)?.lowercase() ?: ""
            VersionNueva(codigo, j.optString("name", tag), notas.lines().filterNot { it.trim().startsWith("sha256:") }.joinToString("\n").trim(), url, sha, tam)
        } finally {
            con.disconnect()
        }
    }

    /** Descarga el APK a la caché de la app y comprueba su SHA-256. Devuelve la ruta del archivo. */
    suspend fun descargar(context: Context, v: VersionNueva, progreso: (Float) -> Unit): String = withContext(Dispatchers.IO) {
        val carpeta = File(context.cacheDir, "actualizaciones").apply { mkdirs() }
        carpeta.listFiles()?.forEach { it.delete() }
        val destino = File(carpeta, "sonomin-${v.versionCode}.apk")
        val con = (URL(v.urlApk).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SONOMIN-app")
        }
        try {
            if (con.responseCode !in 200..299) throw java.io.IOException("Descarga rechazada (${con.responseCode})")
            val total = con.contentLengthLong.takeIf { it > 0 } ?: v.tamanoBytes
            val md = java.security.MessageDigest.getInstance("SHA-256")
            con.inputStream.use { entrada ->
                destino.outputStream().use { salida ->
                    val buf = ByteArray(64 * 1024)
                    var leido = 0L
                    while (true) {
                        val n = entrada.read(buf)
                        if (n <= 0) break
                        salida.write(buf, 0, n); md.update(buf, 0, n)
                        leido += n
                        if (total > 0) progreso((leido.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            val huella = md.digest().joinToString("") { "%02x".format(it) }
            if (v.sha256.isNotEmpty() && huella != v.sha256) {
                destino.delete()
                throw java.io.IOException("El archivo descargado no coincide con su huella SHA-256: se descartó.")
            }
            destino.absolutePath
        } catch (e: CancellationException) {
            destino.delete(); throw e
        } finally {
            con.disconnect()
        }
    }

    fun puedeInstalar(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Abre el permiso "instalar apps desconocidas" de SONOMIN (una sola vez). */
    fun pedirPermisoInstalar(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Abre el instalador de Android con el APK ya verificado. */
    fun instalar(context: Context, ruta: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(ruta))
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
