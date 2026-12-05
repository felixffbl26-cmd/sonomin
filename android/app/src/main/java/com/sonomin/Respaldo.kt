package com.sonomin

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Clips de audio cortos (WAV mono 16 bit). Solo existen si la persona los activó. */
object ClipAudio {
    fun carpeta(context: Context): File = File(context.filesDir, "clips").apply { mkdirs() }

    fun guardar(context: Context, uuid: String, muestras: ShortArray, fs: Int): String {
        val archivo = File(carpeta(context), "clip_${uuid.take(8)}.wav")
        val datos = muestras.size * 2
        val b = ByteArrayOutputStream(44 + datos)
        fun i32(v: Int) { b.write(v and 255); b.write((v shr 8) and 255); b.write((v shr 16) and 255); b.write((v shr 24) and 255) }
        fun i16(v: Int) { b.write(v and 255); b.write((v shr 8) and 255) }
        b.write("RIFF".toByteArray()); i32(36 + datos); b.write("WAVE".toByteArray())
        b.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(fs); i32(fs * 2); i16(2); i16(16)
        b.write("data".toByteArray()); i32(datos)
        for (s in muestras) i16(s.toInt())
        archivo.writeBytes(b.toByteArray())
        return archivo.absolutePath
    }
}

/**
 * Respaldo diario dentro del celular: un CSV completo con la huella SHA-256 de cada medición, en
 * Documentos/SONOMIN (Android 10+, sobrevive aunque se desinstale la app) o en la carpeta de la app (Android 8-9).
 * Es una copia más: la oficial sigue siendo la nube (y su copia nocturna en Google Drive).
 */
object RespaldoLocal {
    private val fechaDia = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun hoy(): String = fechaDia.format(Date())

    /** Texto del respaldo: el mismo CSV de exportación más un manifiesto de huellas al final. */
    fun contenido(ms: List<Medicion>): String {
        val sb = StringBuilder(Exportador.csv(ms))
        sb.append("\n# MANIFIESTO DE INTEGRIDAD (SHA-256 por medición)\n")
        sb.append("# uuid,huella_sha256\n")
        for (m in ms.sortedBy { it.inicioMs }) sb.append("# ").append(m.uuid).append(',').append(m.huella.ifBlank { Huella.de(m) }).append('\n')
        val resumen = Huella.sha256(ms.sortedBy { it.inicioMs }.joinToString("\n") { it.uuid + it.huella }.toByteArray())
        sb.append("# huella_global,").append(resumen).append('\n')
        return sb.toString()
    }

    /** Devuelve el lugar donde quedó el archivo, o null si no pudo escribirse. */
    suspend fun hacer(context: Context, ms: List<Medicion>): String? = withContext(Dispatchers.IO) {
        if (ms.isEmpty()) return@withContext null
        val nombre = "SONOMIN_respaldo_${hoy()}.csv"
        val bytes = contenido(ms).toByteArray(Charsets.UTF_8)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val tabla = MediaStore.Files.getContentUri("external")
                val ruta = Environment.DIRECTORY_DOCUMENTS + "/SONOMIN"
                // el respaldo del mismo dia se reemplaza (la medicion nueva debe quedar incluida)
                resolver.query(tabla, arrayOf(MediaStore.MediaColumns._ID),
                    "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(nombre, "$ruta%"), null)?.use { c ->
                    while (c.moveToNext()) {
                        try { resolver.delete(android.content.ContentUris.withAppendedId(tabla, c.getLong(0)), null, null) } catch (_: Exception) {}
                    }
                }
                val valores = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, nombre)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, ruta)
                }
                val uri = resolver.insert(MediaStore.Files.getContentUri("external"), valores) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return@withContext null
                "Documentos/SONOMIN/$nombre"
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "SONOMIN").apply { mkdirs() }
                val f = File(dir, nombre)
                f.writeBytes(bytes)
                f.absolutePath
            }
        } catch (e: Exception) {
            android.util.Log.w("SONOMIN", "respaldo local: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Guarda y abre la hoja de compartir de Android (ahí aparece "Guardar en Drive"). */
    fun compartir(context: Context, ms: List<Medicion>) {
        val nombre = Exportador.nombreArchivo("SONOMIN_respaldo", "csv")
        val arch = Exportador.guardar(context, nombre, "text/csv", contenido(ms).toByteArray(Charsets.UTF_8))
        Exportador.compartir(context, arch)
    }
}
