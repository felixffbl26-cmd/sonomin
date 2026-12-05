package com.sonomin

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ArchivoExportado(val nombre: String, val ubicacion: String, val uriCompartir: Uri, val mime: String)

object Exportador {
    private val fechaHora = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val sello = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    // ------------------------------------------------------------ CSV

    val COLUMNAS = listOf(
        "id", "uuid", "proyecto", "proyecto_id", "modo", "recorrido_id", "secuencia", "fotos", "foto_sellada", "enviado", "fecha_hora", "fecha", "hora", "turno_eca", "ambito", "punto", "estacion", "labor", "fuente_ruido",
        "este", "norte", "cota", "tipo_cota", "zona_utm", "origen_posicion", "precision_m", "latitud", "longitud",
        "duracion_s", "leq_dba", "lmax_dba", "lmin_dba", "l10_dba", "l50_dba", "l90_dba",
        "zona_eca", "limite_eca_dba", "cumple_eca", "limite_ocupacional_dba", "cumple_ocupacional",
        "tiempo_permitido_h", "horas_exposicion", "dosis_pct",
        "offset_cal_db", "calibrado", "saturacion_pct", "fuente_audio", "evaluador", "observacion", "serie_1s", "espectro_tercios_db", "huella_sha256"
    )

    private fun q(s: String): String = "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\""
    private fun n(v: Double?, dec: Int = 2): String = if (v == null) "" else String.format(Locale.US, "%.${dec}f", v)

    fun csv(ms: List<Medicion>): String {
        val sb = StringBuilder()
        sb.append(COLUMNAS.joinToString(",")).append('\n')
        val dia = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val hora = SimpleDateFormat("HH:mm:ss", Locale.US)
        for (m in ms.sortedBy { it.inicioMs }) {
            val d = Date(m.inicioMs)
            val zona = ZonaEca.de(m.zonaEca)
            val limEca = Norma.limiteEca(zona, m.inicioMs)
            val t = Norma.tiempoPermitidoH(m.leq)
            val fila = listOf(
                m.id.toString(), m.uuid, q(m.proyecto), m.proyectoId.toString(), m.modo, m.recorridoId,
                m.secuencia.toString(), m.fotosLista().size.toString(),
                when (m.fotoSellada) { true -> "SI"; false -> "NO"; null -> "" },
                if (m.enviado) "SI" else "NO",
                q(fechaHora.format(d)), dia.format(d), hora.format(d),
                if (Norma.esDiurno(m.inicioMs)) "DIURNO" else "NOCTURNO",
                m.ambito, q(m.punto), q(m.estacionBase),
                q(m.labor), q(m.fuenteRuido),
                n(m.este, 3), n(m.norte, 3), n(m.cota, 2), q(m.tipoCota), m.zonaUtm, q(m.origenPosicion),
                n(m.precisionM, 1), n(m.latitud, 7), n(m.longitud, 7),
                n(m.duracionS, 1), n(m.leq, 1), n(m.lmax, 1), n(m.lmin, 1), n(m.l10, 1), n(m.l50, 1), n(m.l90, 1),
                zona.name, n(limEca, 0), if (m.leq <= limEca) "SI" else "NO",
                n(Norma.LIMITE_OCUPACIONAL, 0), if (m.leq < Norma.LIMITE_OCUPACIONAL) "SI" else "NO",
                n(t, 3), n(m.horasExposicion, 2), n(Norma.dosisPct(m.leq, m.horasExposicion), 1),
                n(m.offsetCal, 2), if (m.calibrado) "SI" else "NO", n(m.saturacionPct, 1), m.fuenteAudio,
                q(m.evaluador), q(m.observacion), q(m.serie), q(m.espectro), m.huella
            )
            sb.append(fila.joinToString(",")).append('\n')
        }
        return sb.toString()
    }

    fun csvPuntos(ps: List<PuntoControl>): String {
        val sb = StringBuilder("nombre,labor,ambito,este,norte,cota,zona_eca,descripcion\n")
        for (p in ps) sb.append(listOf(q(p.nombre), q(p.labor), p.ambito, n(p.este, 3), n(p.norte, 3),
            n(p.cota, 2), p.zonaEca, q(p.descripcion)).joinToString(",")).append('\n')
        return sb.toString()
    }

    /** Importa puntos: nombre,labor,ambito,este,norte,cota[,zona_eca,descripcion]. Acepta ',' o ';'. */
    fun leerPuntos(texto: String, zonaDefecto: String): Pair<List<PuntoControl>, Int> {
        val lista = mutableListOf<PuntoControl>()
        var errores = 0
        val lineas = texto.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (linea in lineas) {
            val sep = if (linea.count { it == ';' } > linea.count { it == ',' }) ';' else ','
            val c = dividir(linea, sep)
            if (c.size < 6) { errores++; continue }
            val este = c[3].aDouble(); val norte = c[4].aDouble(); val cota = c[5].aDouble()
            if (este == null || norte == null || cota == null) {
                // probablemente la cabecera
                if (lista.isNotEmpty() || !c[0].lowercase().contains("nombre")) errores++
                continue
            }
            val ambito = if (c[2].uppercase().startsWith("I")) "INTERIOR" else "SUPERFICIE"
            lista += PuntoControl(
                nombre = c[0], labor = c[1], ambito = ambito, este = este, norte = norte, cota = cota,
                zonaEca = c.getOrNull(6)?.takeIf { z -> ZonaEca.values().any { it.name == z.uppercase() } }?.uppercase() ?: zonaDefecto,
                descripcion = c.getOrNull(7) ?: ""
            )
        }
        return lista to errores
    }

    private fun dividir(linea: String, sep: Char): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var comillas = false
        var i = 0
        while (i < linea.length) {
            val ch = linea[i]
            when {
                ch == '"' && comillas && i + 1 < linea.length && linea[i + 1] == '"' -> { sb.append('"'); i++ }
                ch == '"' -> comillas = !comillas
                ch == sep && !comillas -> { out += sb.toString().trim(); sb.clear() }
                else -> sb.append(ch)
            }
            i++
        }
        out += sb.toString().trim()
        return out
    }

    // ------------------------------------------------------------ PDF

    fun pdf(ms: List<Medicion>, a: Ajustes, proyecto: Proyecto? = null): ByteArray {
        val doc = PdfDocument()
        val ancho = 595; val alto = 842; val mx = 36f
        val titulo = Paint().apply { color = Color.rgb(12, 45, 92); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val seccion = Paint().apply { color = Color.rgb(12, 45, 92); textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val sub = Paint().apply { color = Color.rgb(30, 158, 87); textSize = 10f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val texto = Paint().apply { color = Color.rgb(27, 36, 48); textSize = 8.6f; isAntiAlias = true }
        val negrita = Paint(texto).apply { typeface = Typeface.DEFAULT_BOLD }
        val gris = Paint(texto).apply { color = Color.rgb(107, 119, 133); textSize = 7.6f }
        val linea = Paint().apply { color = Color.rgb(12, 45, 92); strokeWidth = 0.8f }
        val lineaFina = Paint().apply { color = Color.rgb(200, 208, 204); strokeWidth = 0.4f }
        val rojo = Paint(negrita).apply { color = Color.rgb(200, 40, 30) }
        val verde = Paint(negrita).apply { color = Color.rgb(30, 130, 70) }

        var numPagina = 0
        var pagina: PdfDocument.Page? = null
        var y = 0f

        fun cerrar() {
            pagina?.let {
                it.canvas.drawLine(mx, alto - 34f, ancho - mx, alto - 34f, lineaFina)
                val pie = "SONOMIN · Monitoreo de ruido en minería · Desarrollo: Felix Fernando Bautista Layme · Asesor: Ing. Lesmes Gabriel Calsina Paricahua"
                val anchoPie = ancho - 2 * mx - 40f      // espacio libre a la izquierda del numero de pagina
                val largoPie = gris.measureText(pie)
                val pintura = if (largoPie > anchoPie) Paint(gris).apply { textSize = gris.textSize * anchoPie / largoPie } else gris
                it.canvas.drawText(pie, mx, alto - 22f, pintura)
                it.canvas.drawText("Pág. $numPagina", ancho - mx - 30f, alto - 22f, gris)
                doc.finishPage(it)
            }
        }

        fun nueva() {
            cerrar()
            numPagina++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(ancho, alto, numPagina).create())
            pagina = p
            val c = p.canvas
            c.drawText("INFORME DE MONITOREO DE RUIDO", mx, 50f, titulo)
            c.drawText("SONOMIN – Sistema de monitoreo de ruido para operaciones mineras", mx, 64f, sub)
            c.drawText("Emitido: ${fechaHora.format(Date())}", ancho - mx - 130f, 50f, gris)
            c.drawLine(mx, 72f, ancho - mx, 72f, linea)
            y = 88f
        }

        fun salto(h: Float) { if (y + h > alto - 50f) nueva() }

        nueva()
        val c0 = pagina!!.canvas
        val datos = listOf(
            "Proyecto" to (proyecto?.nombre ?: ms.firstOrNull()?.proyecto ?: "—"),
            "Empresa / unidad minera" to (proyecto?.unidadMinera?.ifBlank { a.empresa } ?: a.empresa).ifBlank { "—" },
            "Concesión / labor" to (proyecto?.concesion?.ifBlank { a.concesion } ?: a.concesion).ifBlank { "—" },
            "Evaluador" to (a.evaluador.ifBlank { "—" } + if (a.cargo.isNotBlank()) " (${a.cargo})" else ""),
            "Calibración" to if (a.calibrado) "Ajuste ${a.offsetCal.f2()} dB contra ${a.patron.ifBlank { "sonómetro patrón" }} el ${SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(a.fechaCalMs))}"
                             else "SIN CALIBRAR – valores referenciales",
            "Número de mediciones" to ms.size.toString(),
            "Fotos de evidencia" to ms.sumOf { it.fotosLista().size }.toString(),
            "Periodo" to if (ms.isEmpty()) "—" else
                "${SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(ms.minOf { it.inicioMs }))} a " +
                SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(ms.maxOf { it.inicioMs }))
        )
        for ((k, v) in datos) {
            c0.drawText(k, mx, y, negrita); c0.drawText(v, mx + 130f, y, texto); y += 13f
        }
        y += 6f
        val r = Analisis.resumen(ms)
        pagina!!.canvas.drawText("I. RESUMEN", mx, y, seccion); y += 15f
        val resumen = listOf(
            "Leq global (media energética): ${r.leqGlobal.f1()} dB(A)    Nivel máximo registrado: ${r.maximo.f1()} dB(A)",
            "Mediciones ≥ 85 dB(A): ${r.nExcede}    Entre 80 y 85 dB(A): ${r.nPrecaucion}    < 80 dB(A): ${r.nConforme}",
            "Criterio ocupacional: ${Norma.REF_OCUPACIONAL}.",
            "Criterio ambiental: ${Norma.REF_AMBIENTAL}. Diurno 07:01–22:00, nocturno 22:01–07:00."
        )
        for (s in resumen) { pagina!!.canvas.drawText(s, mx, y, texto); y += 12f }
        y += 8f

        // Tabla por punto
        salto(40f)
        pagina!!.canvas.drawText("II. NIVELES POR PUNTO DE MONITOREO", mx, y, seccion); y += 14f
        val colP = floatArrayOf(mx, mx + 150f, mx + 215f, mx + 270f, mx + 330f, mx + 390f, mx + 450f)
        val cabP = listOf("Punto", "Ámbito", "N", "Leq dB(A)", "Lmax", "T. permitido", "Dosis jornada")
        cabP.forEachIndexed { i, s -> pagina!!.canvas.drawText(s, colP[i], y, negrita) }
        y += 4f; pagina!!.canvas.drawLine(mx, y, ancho - mx, y, linea); y += 11f
        for (p in Analisis.porPunto(ms)) {
            salto(14f)
            val c = pagina!!.canvas
            c.drawText(p.punto.take(30), colP[0], y, texto)
            c.drawText(p.ambito, colP[1], y, texto)
            c.drawText(p.n.toString(), colP[2], y, texto)
            c.drawText(p.leq.f1(), colP[3], y, if (p.leq >= Norma.LIMITE_OCUPACIONAL) rojo else verde)
            c.drawText(p.lmax.f1(), colP[4], y, texto)
            c.drawText(Norma.formatoTiempo(p.tiempoPermitidoH), colP[5], y, texto)
            c.drawText("${p.dosisPct.f0()} % (${p.horasExposicion.f1()} h)", colP[6], y, texto)
            y += 4f; c.drawLine(mx, y, ancho - mx, y, lineaFina); y += 10f
        }
        y += 10f

        // Detalle
        salto(40f)
        pagina!!.canvas.drawText("III. REGISTRO DE MEDICIONES", mx, y, seccion); y += 14f
        val col = floatArrayOf(mx, mx + 70f, mx + 175f, mx + 262f, mx + 322f, mx + 382f, mx + 420f, mx + 458f, mx + 490f)
        val cab = listOf("Fecha y hora", "Punto / fuente", "Este – Norte", "Cota", "Leq", "Lmax", "L90", "ECA", "Ocup.")
        fun cabecera() {
            cab.forEachIndexed { i, s -> pagina!!.canvas.drawText(s, col[i], y, negrita) }
            y += 4f; pagina!!.canvas.drawLine(mx, y, ancho - mx, y, linea); y += 11f
        }
        cabecera()
        val corta = SimpleDateFormat("dd/MM/yy HH:mm", Locale.US)
        for (m in ms.sortedBy { it.inicioMs }) {
            if (y + 26f > alto - 50f) { nueva(); cabecera() }
            val c = pagina!!.canvas
            val lim = Norma.limiteEca(ZonaEca.de(m.zonaEca), m.inicioMs)
            c.drawText(corta.format(Date(m.inicioMs)), col[0], y, texto)
            c.drawText(m.punto.take(20), col[1], y, texto)
            c.drawText(if (m.este != null && m.norte != null) "${m.este.f0()} – ${m.norte.f0()}" else "—", col[2], y, texto)
            c.drawText(m.cota?.f0() ?: "—", col[3], y, texto)
            c.drawText(m.leq.f1(), col[4], y, if (m.leq >= Norma.LIMITE_OCUPACIONAL) rojo else negrita)
            c.drawText(m.lmax.f1(), col[5], y, texto)
            c.drawText(m.l90.f1(), col[6], y, texto)
            c.drawText(if (m.leq <= lim) "Cumple" else "No", col[7], y, if (m.leq <= lim) verde else rojo)
            c.drawText(if (m.leq < Norma.LIMITE_OCUPACIONAL) "Cumple" else "No", col[8], y, if (m.leq < Norma.LIMITE_OCUPACIONAL) verde else rojo)
            y += 10f
            val extra = "${m.ambito} · ${m.fuenteRuido.ifBlank { "fuente s/e" }} · ${m.duracionS.f0()} s · ${m.origenPosicion}" +
                (if (!m.calibrado) " · sin calibrar" else "") + (if (m.saturacionPct > 1) " · saturación ${m.saturacionPct.f0()} %" else "") +
                (if (m.observacion.isNotBlank()) " · ${m.observacion}" else "")
            c.drawText(extra.take(120), col[1], y, gris)
            y += 4f; c.drawLine(mx, y, ancho - mx, y, lineaFina); y += 10f
        }

        y += 14f
        salto(60f)
        pagina!!.canvas.drawText("Notas técnicas", mx, y, negrita); y += 12f
        val notas = listOf(
            "1. Nivel ponderado A calculado con filtro digital IEC 61672 y constante de integración de 125 ms (Fast).",
            "2. Tiempo permitido T según el Anexo 12 del D.S. 024-2016-EM (82→16 h, 85→8 h, 88→4 h, 91→1.5 h, 94→1 h, 97→30 min, 100→15 min),",
            "   con interpolación entre filas. Dosis según la Guía N° 1: D = Σ (C / T) × 100 %. Nivel equivalente de 8 h = 85 + 10·log10(D/100).",
            "3. El micrófono del celular no reemplaza a un sonómetro Clase 1 o 2; los resultados dependen de la calibración declarada.",
            "4. Las coordenadas son UTM WGS84; en interior mina provienen de puntos de control topográficos."
        )
        for (s in notas) { salto(12f); pagina!!.canvas.drawText(s, mx, y, gris); y += 11f }

        // ---- anexo fotográfico
        val conFoto = ms.filter { it.fotosLista().isNotEmpty() }
        if (conFoto.isNotEmpty()) {
            nueva()
            pagina!!.canvas.drawText("IV. ANEXO FOTOGRÁFICO", mx, y, seccion); y += 16f
            var col = 0
            val anchoFoto = (ancho - 2 * mx - 14f) / 2f
            var filaY = y
            for (m in conFoto) {
                val ruta = m.fotosLista().first()
                // decodificacion reducida: una foto que quedo sin sellar puede ser de 48-108 MP
                val bmp = Camara.decodificarReducida(ruta, 1000) ?: continue
                val altoFoto = anchoFoto * bmp.height / bmp.width
                if (filaY + altoFoto + 26f > alto - 50f) { nueva(); filaY = y; col = 0 }
                val x = mx + col * (anchoFoto + 14f)
                val destino = android.graphics.RectF(x, filaY, x + anchoFoto, filaY + altoFoto)
                pagina!!.canvas.drawBitmap(bmp, null, destino, null)
                pagina!!.canvas.drawText(
                    "${m.punto} · ${m.leq.f1()} dB(A) · ${corta.format(Date(m.inicioMs))}",
                    x, filaY + altoFoto + 10f, gris
                )
                bmp.recycle()
                if (col == 1) { filaY += altoFoto + 26f; col = 0 } else col = 1
            }
        }

        cerrar()
        val salida = ByteArrayOutputStream()
        doc.writeTo(salida)
        doc.close()
        return salida.toByteArray()
    }

    // ------------------------------------------------------------ Guardado y compartir

    fun nombreArchivo(prefijo: String, ext: String) = "${prefijo}_${sello.format(Date())}.$ext"

    /** Guarda en Descargas/SONOMIN y devuelve además una copia compartible. */
    fun guardar(context: Context, nombre: String, mime: String, bytes: ByteArray): ArchivoExportado {
        var ubicacion: String
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val valores = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, nombre)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SONOMIN")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, valores)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ubicacion = "Descargas/SONOMIN/$nombre"
            } else {
                ubicacion = "No se pudo escribir en Descargas"
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "SONOMIN")
            dir.mkdirs()
            val f = File(dir, nombre)
            f.writeBytes(bytes)
            ubicacion = f.absolutePath
        }
        val carpeta = File(context.cacheDir, "exportes").apply { mkdirs() }
        val copia = File(carpeta, nombre).apply { writeBytes(bytes) }
        val uriCompartir = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", copia)
        return ArchivoExportado(nombre, ubicacion, uriCompartir, mime)
    }

    fun compartir(context: Context, archivo: ArchivoExportado) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = archivo.mime
            putExtra(Intent.EXTRA_STREAM, archivo.uriCompartir)
            putExtra(Intent.EXTRA_SUBJECT, archivo.nombre)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Enviar ${archivo.nombre}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
