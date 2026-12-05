package com.sonomin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Camara de evidencia: toma la foto sin intervencion del usuario al iniciar cada medicion
 * y le imprime encima los datos de la medicion (proyecto, punto, coordenadas, fecha y nivel).
 */
class Camara(private val context: Context) {

    private var captura: ImageCapture? = null
    private var vista: Preview? = null
    private val visores = mutableListOf<PreviewView>()   // el último agregado es el que muestra la imagen
    var disponible: Boolean = false
        private set

    fun iniciar(duenio: LifecycleOwner, alTerminar: (Boolean) -> Unit = {}) {
        val futuro = ProcessCameraProvider.getInstance(context)
        futuro.addListener({
            try {
                val proveedor = futuro.get()
                val ic = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val pv = Preview.Builder().build()
                proveedor.unbindAll()
                proveedor.bindToLifecycle(duenio, CameraSelector.DEFAULT_BACK_CAMERA, pv, ic)
                vista = pv
                mostrarEnVisor()
                captura = ic
                disponible = true
                alTerminar(true)
            } catch (e: Exception) {
                Log.w("SONOMIN", "camara no disponible: ${e.message}")
                captura = null
                disponible = false
                alTerminar(false)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun detener() {
        try {
            ProcessCameraProvider.getInstance(context).get().unbindAll()
        } catch (_: Exception) {
        }
        captura = null
        vista = null
        disponible = false
    }

    /** Conecta la vista previa al visor más reciente (o la desconecta si no hay ninguno). Hilo principal. */
    private fun mostrarEnVisor() {
        val v = vista ?: return
        val pv = visores.lastOrNull()
        v.setSurfaceProvider(pv?.surfaceProvider)
    }

    fun agregarVisor(pv: PreviewView) {
        if (pv !in visores) visores += pv
        mostrarEnVisor()
    }

    fun quitarVisor(pv: PreviewView) {
        visores -= pv
        mostrarEnVisor()
    }

    /** Toma una foto y devuelve la ruta del archivo, o null si no se pudo. */
    suspend fun tomar(nombre: String): String? {
        val ic = captura ?: return null
        val carpeta = File(context.getExternalFilesDir(null), "fotos").apply { mkdirs() }
        val archivo = File(carpeta, "$nombre.jpg")
        val opciones = ImageCapture.OutputFileOptions.Builder(archivo).build()
        return suspendCancellableCoroutine { cont ->
            try {
                ic.takePicture(opciones, ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(resultado: ImageCapture.OutputFileResults) {
                            if (cont.isActive) cont.resume(archivo.absolutePath)
                        }

                        override fun onError(e: ImageCaptureException) {
                            Log.w("SONOMIN", "error de foto: ${e.message}")
                            if (cont.isActive) cont.resume(null)
                        }
                    })
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    companion object {
        private const val LADO_DECODIFICADO = 2000     // lado largo maximo al decodificar
        private const val LADO_FINAL = 1600            // lado largo maximo de la foto sellada
        private const val LADO_REINTENTO = 1200        // segundo intento, con menos memoria

        /**
         * Imprime sobre la foto las lineas de datos (sello de evidencia) y la deja derecha.
         * - Decodifica reducida (inSampleSize): en celulares de 48-108 MP la foto completa no cabe en memoria.
         * - Aplica la orientacion EXIF: muchos celulares (Xiaomi/Redmi/Poco, Samsung...) guardan la foto
         *   "de costado" con una etiqueta de giro que BitmapFactory ignora y que se pierde al recomprimir.
         * - Escribe en un temporal y lo renombra sobre la original: si algo falla, la foto original queda intacta.
         * Atrapa Throwable (incluye OutOfMemoryError). Si el primer intento falla, reintenta mas pequena.
         * Devuelve true solo si la foto quedo sellada. Llamar fuera del hilo principal (Dispatchers.IO).
         */
        fun sellar(ruta: String, lineas: List<String>): Boolean {
            if (intentarSellar(ruta, lineas, LADO_DECODIFICADO, LADO_FINAL)) return true
            Log.w("SONOMIN", "primer intento de sello fallido; se reintenta con ${LADO_REINTENTO} px")
            System.gc()
            return intentarSellar(ruta, lineas, LADO_REINTENTO, LADO_REINTENTO)
        }

        /** inSampleSize (potencia de 2) para que el lado largo decodificado no pase de [ladoMax]. */
        fun muestreoPara(ancho: Int, alto: Int, ladoMax: Int): Int {
            var muestreo = 1
            val largo = maxOf(ancho, alto)
            while (largo / muestreo > ladoMax) muestreo *= 2
            return muestreo
        }

        /** Decodifica una foto reducida (lado largo aprox. <= ladoMax), o null si no se puede. */
        fun decodificarReducida(ruta: String, ladoMax: Int): Bitmap? = try {
            val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(ruta, limites)
            if (limites.outWidth <= 0 || limites.outHeight <= 0) null
            else BitmapFactory.decodeFile(ruta, BitmapFactory.Options().apply {
                inSampleSize = muestreoPara(limites.outWidth, limites.outHeight, ladoMax)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } catch (t: Throwable) {
            Log.w("SONOMIN", "no se pudo leer la foto: ${t.message}")
            null
        }

        private fun intentarSellar(ruta: String, lineas: List<String>, ladoDecodificado: Int, ladoFinal: Int): Boolean {
            val archivo = File(ruta)
            val temporal = File(archivo.parentFile, archivo.name + ".tmp")
            var fuente: Bitmap? = null
            var salida: Bitmap? = null
            try {
                if (!archivo.exists() || archivo.length() == 0L) return false

                // 1) solo dimensiones, para elegir el muestreo sin cargar la foto
                val limites = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(ruta, limites)
                if (limites.outWidth <= 0 || limites.outHeight <= 0) return false

                // 2) orientacion EXIF (se lee antes de reescribir el archivo)
                val orientacion = try {
                    ExifInterface(ruta).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } catch (t: Throwable) {
                    ExifInterface.ORIENTATION_NORMAL
                }

                // 3) decodificacion reducida
                val opciones = BitmapFactory.Options().apply {
                    inSampleSize = muestreoPara(limites.outWidth, limites.outHeight, ladoDecodificado)
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val leida: Bitmap = BitmapFactory.decodeFile(ruta, opciones) ?: return false
                fuente = leida

                // 4) matriz: giro/espejo EXIF + escala, trasladada para que la imagen empiece en (0, 0)
                val matriz = matrizOrientacion(orientacion)
                val limitesGirados = RectF(0f, 0f, leida.width.toFloat(), leida.height.toFloat())
                matriz.mapRect(limitesGirados)
                val anchoGirado = limitesGirados.width()
                val altoGirado = limitesGirados.height()
                if (anchoGirado < 1f || altoGirado < 1f) return false
                val factor = minOf(1f, ladoFinal / maxOf(anchoGirado, altoGirado))
                matriz.postTranslate(-limitesGirados.left, -limitesGirados.top)
                matriz.postScale(factor, factor)
                val ancho = Math.round(anchoGirado * factor).coerceAtLeast(1)
                val alto = Math.round(altoGirado * factor).coerceAtLeast(1)

                // 5) lienzo SIEMPRE mutable: bitmap nuevo y la foto dibujada encima
                val destino = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
                salida = destino
                val lienzo = Canvas(destino)
                lienzo.drawColor(Color.BLACK)
                lienzo.drawBitmap(leida, matriz, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
                leida.recycle()
                fuente = null

                // 6) banda de datos al pie
                dibujarBanda(lienzo, ancho, alto, lineas)

                // 7) JPEG 85 a un temporal y luego se reemplaza la original
                if (temporal.exists()) temporal.delete()
                val comprimida = FileOutputStream(temporal).use { flujo ->
                    val ok = destino.compress(Bitmap.CompressFormat.JPEG, 85, flujo)
                    flujo.flush()
                    try { flujo.fd.sync() } catch (e: Throwable) { }
                    ok
                }
                if (!comprimida || temporal.length() == 0L) {
                    temporal.delete()
                    return false
                }
                copiarExif(ruta, temporal)
                if (!temporal.renameTo(archivo)) {
                    // algunos almacenamientos no permiten renombrar encima: se copia y se borra el temporal
                    temporal.inputStream().use { entrada -> FileOutputStream(archivo).use { entrada.copyTo(it) } }
                    temporal.delete()
                }
                return true
            } catch (t: Throwable) {
                Log.w("SONOMIN", "no se pudo sellar la foto (${t.javaClass.simpleName}): ${t.message}")
                try { if (temporal.exists()) temporal.delete() } catch (e: Throwable) { }
                return false
            } finally {
                try { fuente?.recycle() } catch (e: Throwable) { }
                try { salida?.recycle() } catch (e: Throwable) { }
            }
        }

        /** Matriz que deja derecha una foto segun su etiqueta EXIF de orientacion. */
        private fun matrizOrientacion(orientacion: Int): Matrix {
            val m = Matrix()
            when (orientacion) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> { m.setRotate(180f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
                else -> { }
            }
            return m
        }

        /**
         * Banda semitransparente al pie con las lineas de datos. El tamano de letra depende del lado
         * CORTO de la foto, para que se lea igual en vertical y en horizontal; las lineas que no caben
         * se parten por palabras y, si sobran lineas, la ultima termina en "…".
         */
        private fun dibujarBanda(lienzo: Canvas, ancho: Int, alto: Int, lineas: List<String>) {
            if (lineas.isEmpty()) return
            val corto = minOf(ancho, alto).toFloat()
            var tam = (corto * 0.032f).coerceAtLeast(12f)
            val texto = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.MONOSPACE }
            val titulo = Paint(texto).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
            var filas: List<Pair<String, Boolean>> = emptyList()
            var margen = 0f
            var interlinea = 0f
            var alturaBanda = 0f
            // si la banda ocupara mas del 45 % de la foto, se reduce la letra (hasta 4 veces)
            for (intento in 0 until 5) {
                texto.textSize = tam
                titulo.textSize = tam
                margen = tam * 0.6f
                interlinea = tam * 1.18f
                val disponible = ancho - 2 * margen
                val maxFilas = 14
                val todas = ArrayList<Pair<String, Boolean>>()
                lineas.forEachIndexed { i, l ->
                    val p = if (i == 0) titulo else texto
                    partir(l, p, disponible).forEach { todas += it to (i == 0) }
                }
                filas = if (todas.size <= maxFilas) todas else {
                    val recorte = ArrayList(todas.subList(0, maxFilas))
                    val (ultima, esTitulo) = recorte[maxFilas - 1]
                    recorte[maxFilas - 1] = elipsis(ultima, if (esTitulo) titulo else texto, disponible, forzar = true) to esTitulo
                    recorte
                }
                alturaBanda = margen * 1.6f + interlinea * filas.size
                if (alturaBanda <= alto * 0.45f || intento == 4) break
                tam *= 0.82f
            }
            val franja = (tam * 0.18f).coerceAtLeast(3f)
            val arriba = (alto - alturaBanda).coerceAtLeast(0f)
            lienzo.drawRect(0f, arriba, ancho.toFloat(), alto.toFloat(), Paint().apply { color = Color.argb(190, 8, 20, 35) })
            lienzo.drawRect(0f, arriba, ancho.toFloat(), arriba + franja, Paint().apply { color = Color.rgb(46, 204, 113) })
            var y = arriba + franja + margen * 0.5f + tam
            for ((l, esTitulo) in filas) {
                lienzo.drawText(l, margen, y, if (esTitulo) titulo else texto)
                y += interlinea
            }
        }

        /** Parte una linea en trozos que caben en [ancho], cortando preferentemente en espacios. */
        private fun partir(linea: String, p: Paint, ancho: Float): List<String> {
            if (ancho <= 0f) return listOf(linea)
            if (p.measureText(linea) <= ancho) return listOf(linea)
            val out = ArrayList<String>()
            var resto = linea.trim()
            var guarda = 0
            while (resto.isNotEmpty() && guarda < 50) {
                guarda++
                val n = p.breakText(resto, true, ancho, null)
                if (n >= resto.length) { out += resto; break }
                var corte = resto.lastIndexOf(' ', n.coerceAtLeast(1))
                if (corte <= 0 || corte > n) corte = n.coerceAtLeast(1)
                out += resto.substring(0, corte).trimEnd()
                resto = resto.substring(corte).trimStart()
            }
            return out
        }

        /** Recorta el texto para que quepa con "…" al final. */
        private fun elipsis(s: String, p: Paint, ancho: Float, forzar: Boolean): String {
            if (!forzar && p.measureText(s) <= ancho) return s
            var t = s.trimEnd()
            while (t.isNotEmpty() && p.measureText("$t…") > ancho) t = t.dropLast(1)
            return "$t…"
        }

        /** Copia fecha, equipo y GPS de la foto original a la sellada (la orientacion queda "normal"). */
        private fun copiarExif(origen: String, destino: File) {
            try {
                val a = ExifInterface(origen)
                val b = ExifInterface(destino.absolutePath)
                val etiquetas = listOf(
                    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
                    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
                    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
                    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
                    ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
                    ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP
                )
                for (e in etiquetas) a.getAttribute(e)?.let { b.setAttribute(e, it) }
                b.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                b.saveAttributes()
            } catch (t: Throwable) {
                // no es critico: la foto ya esta derecha y sellada
                Log.w("SONOMIN", "no se copiaron los datos EXIF: ${t.message}")
            }
        }

        fun nombreFoto(punto: String): String {
            val limpio = punto.replace(Regex("[^A-Za-z0-9_-]"), "_").take(20)
            return "SONOMIN_${limpio}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}"
        }
    }
}
