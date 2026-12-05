@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonomin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private data class FilaJornada(val punto: String, val horas: String)

@Composable
fun PantallaAnalisis(vm: MainViewModel) {
    val guardadas by vm.mediciones.collectAsStateWithLifecycle()
    val ajustes by vm.ajustes.collectAsStateWithLifecycle()
    val proyectos by vm.proyectos.collectAsStateWithLifecycle()
    val gps by vm.gps.estado.collectAsStateWithLifecycle()
    var ambito by remember { mutableStateOf("TODOS") }
    var soloProyecto by remember { mutableStateOf(true) }
    val proyecto = proyectos.firstOrNull { it.id == ajustes.proyectoActivo }
    val todas = if (soloProyecto && proyecto != null) guardadas.filter { it.proyectoId == proyecto.id } else guardadas
    val ms = remember(todas, ambito) { todas.filter { ambito == "TODOS" || it.ambito == ambito } }
    val r = remember(ms) { Analisis.resumen(ms) }
    val porPunto = remember(ms) { Analisis.porPunto(ms) }
    val mapa = remember(ms, ambito) { Analisis.puntosMapa(ms, if (ambito == "TODOS") null else ambito) }
    val rejilla = remember(mapa) { Analisis.rejilla(mapa) }
    val validacion = remember(mapa) { Analisis.validacionCruzada(mapa) }
    val perfil = remember(ms) { Analisis.perfilHorario(ms) }
    val fuentes = remember(ms) { Analisis.porFuente(ms) }
    val tendencia = remember(ms) { Analisis.tendencia(ms) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        EncabezadoPantalla("ANÁLISIS Y PREDICCIÓN", "Procesamiento en el celular · sin internet")
        if (proyecto != null) Chips(listOf(true, false), soloProyecto,
            { if (it) "Solo ${proyecto.nombre.take(16)}" else "Todos los proyectos" }) { soloProyecto = it }
        Chips(listOf("TODOS", "SUPERFICIE", "INTERIOR"), ambito,
            { when (it) { "TODOS" -> "Todo"; "SUPERFICIE" -> "Superficie"; else -> "Interior mina" } }) { ambito = it }

        if (ms.isEmpty()) {
            Tarjeta { Text("Aún no hay mediciones para analizar. Registre al menos una en la pestaña Medir.", color = TextoSecundario) }
            return@Column
        }

        // ---------------- I. Resumen
        TituloSeccion("I. Resumen")
        Tarjeta {
            Row {
                Dato("Mediciones", r.n.toString(), Modifier.weight(1f))
                Dato("Leq global", "${r.leqGlobal.f1()} dB(A)", Modifier.weight(1f), colorNivel(r.leqGlobal))
            }
            Spacer(Modifier.height(10.dp))
            Row {
                Dato("Máximo registrado", "${r.maximo.f1()} dB(A)", Modifier.weight(1f))
                Dato("≥ 85 dB(A)", "${r.nExcede} de ${r.n}", Modifier.weight(1f), if (r.nExcede > 0) Rojo else VerdeOscuro)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Punto(VerdeOscuro); Text("  < 80: ${r.nConforme}   ", fontSize = 12.sp)
                Punto(Ambar); Text("  80–85: ${r.nPrecaucion}   ", fontSize = 12.sp)
                Punto(Rojo); Text("  ≥ 85: ${r.nExcede}", fontSize = 12.sp)
            }
            if (r.nSinCalibrar > 0 || r.nSaturadas > 0) {
                Spacer(Modifier.height(8.dp))
                Text("${r.nSinCalibrar} sin calibrar · ${r.nSaturadas} con saturación del micrófono", fontSize = 12.sp, color = Ambar)
            }
        }

        // ---------------- II. Por punto
        TituloSeccion("II. Nivel por punto de monitoreo")
        Tarjeta {
            porPunto.forEach { p ->
                BarraNivel(p.punto, p.leq, "n=${p.n} · T=${Norma.formatoTiempo(p.tiempoPermitidoH)}")
            }
            Spacer(Modifier.height(6.dp))
            Text("T = tiempo máximo de exposición diaria sin protección auditiva (85 dB(A) / 8 h, tasa 3 dB).", fontSize = 11.sp, color = TextoSecundario)
        }

        // ---------------- III. Mapa de ruido
        TituloSeccion("III. Mapa de ruido (interpolación IDW)")
        Tarjeta {
            if (rejilla == null) {
                Text("Se necesitan al menos 3 puntos con coordenadas distintas para generar el mapa. Hay ${mapa.size}.", color = TextoSecundario, fontSize = 13.sp)
            } else {
                MapaRuido(rejilla, mapa, if (gps.conSenal) gps.utm?.let { it.este to it.norte } else null) {
                    Spacer(Modifier.height(4.dp))
                    EscalaColores()
                    Spacer(Modifier.height(8.dp))
                    Text("E ${rejilla.eMin.f0()} – ${rejilla.eMax.f0()} · N ${rejilla.nMin.f0()} – ${rejilla.nMax.f0()} (UTM WGS84)",
                        fontSize = 11.sp, fontFamily = Mono, color = TextoSecundario)
                }
            }
            validacion?.let { v ->
                Spacer(Modifier.height(8.dp))
                Text("Validación cruzada (dejando un punto fuera): error cuadrático medio ${v.rmse.f1()} dB · error medio ${v.errorMedioAbs.f1()} dB en ${v.n} puntos.",
                    fontSize = 12.sp, color = if (v.rmse <= 3) VerdeOscuro else Ambar)
            }
        }

        // ---------------- IV. Predicción en una coordenada
        TituloSeccion("IV. Predicción en un punto no medido")
        PrediccionCoordenada(mapa, gps)

        // ---------------- V. Perfil horario
        TituloSeccion("V. Perfil horario")
        Tarjeta {
            PerfilHorario(perfil)
            Spacer(Modifier.height(6.dp))
            val pico = perfil.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }
            pico?.let { Text("Hora más ruidosa: ${it.index}:00 h con ${it.value!!.f1()} dB(A).", fontSize = 12.sp, color = TextoSecundario) }
        }

        // ---------------- VI. Por fuente
        TituloSeccion("VI. Nivel por fuente de ruido")
        Tarjeta { fuentes.forEach { (f, l) -> BarraNivel(f, l) } }

        // ---------------- VII. Tendencia
        TituloSeccion("VII. Tendencia en el tiempo")
        Tarjeta {
            if (tendencia == null) Text("Se requieren mediciones en al menos dos fechas distintas.", color = TextoSecundario, fontSize = 13.sp)
            else {
                val sube = tendencia.b > 0
                FilaDato("Pendiente", "${if (sube) "+" else ""}${tendencia.b.f2()} dB(A)/día", if (sube) Rojo else VerdeOscuro, mono = true)
                FilaDato("Coeficiente R²", tendencia.r2.f2(), mono = true)
                FilaDato("Mediciones usadas", tendencia.n.toString(), mono = true)
                Text(
                    if (tendencia.r2 < 0.3) "Relación débil: el nivel depende más del punto y la fuente que de la fecha."
                    else if (sube) "El ruido aumenta con el tiempo: revisar mantenimiento de equipos y controles."
                    else "El ruido disminuye con el tiempo.",
                    fontSize = 12.sp, color = TextoSecundario
                )
            }
        }

        // ---------------- VIII. Simulador de jornada
        TituloSeccion("VIII. Simulador de dosis de la jornada")
        SimuladorJornada(porPunto)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Dato(etiqueta: String, valor: String, modifier: Modifier = Modifier, color: Color = TextoPrincipal) {
    Column(modifier) {
        Text(etiqueta, fontSize = 12.sp, color = TextoSecundario)
        Text(valor, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = color, fontFamily = Mono)
    }
}

/** Estacion en la lista del mapa: agrupa los tramos -T### / -M### / -H## de un mismo punto base. */
private class GrupoMapa(val estacion: String, val miembros: List<PuntoMapa>) {
    val nivel: Double = if (miembros.size == 1) miembros[0].nivel else Niveles.leq(miembros.map { it.nivel })
    val maximo: Double = miembros.maxOf { it.nivel }
}

/** Puntos resaltados con anillo en el mapa y texto que se muestra debajo. */
private data class FocoMapa(val nombres: Set<String>, val texto: String)

private const val ZOOM_MIN = 1f
private const val ZOOM_MAX = 8f
private const val GRUPOS_VISIBLES = 10

@Composable
fun MapaRuido(
    rejilla: Rejilla, puntos: List<PuntoMapa>, posicion: Pair<Double, Double>?,
    leyenda: @Composable () -> Unit = {}
) {
    val texto = remember {
        android.graphics.Paint().apply { color = TextoPrincipal.toArgb(); isAntiAlias = true; isFakeBoldText = true }
    }
    val halo = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE; isAntiAlias = true; isFakeBoldText = true
            style = android.graphics.Paint.Style.STROKE; strokeJoin = android.graphics.Paint.Join.ROUND
        }
    }
    var escala by remember(rejilla) { mutableStateOf(1f) }
    var desplazamiento by remember(rejilla) { mutableStateOf(Offset.Zero) }
    var tamano by remember { mutableStateOf(IntSize.Zero) }
    var foco by remember(puntos) { mutableStateOf<FocoMapa?>(null) }
    var verTodos by remember(puntos) { mutableStateOf(false) }
    var abierto by remember(puntos) { mutableStateOf<String?>(null) }
    val grupos = remember(puntos) {
        puntos.groupBy { estacionDe(it.nombre) }
            .map { (e, l) -> GrupoMapa(e, l.sortedByDescending { it.nivel }) }
            .sortedByDescending { it.nivel }
    }

    // UTM -> pixeles del lienzo sin zoom (0..ancho, 0..alto); en pantalla: base * escala + desplazamiento
    fun baseX(e: Double, w: Float) = ((e - rejilla.eMin) / (rejilla.eMax - rejilla.eMin) * w).toFloat()
    fun baseY(n: Double, h: Float) = ((rejilla.nMax - n) / (rejilla.nMax - rejilla.nMin) * h).toFloat()
    // el mapa siempre cubre todo el lienzo: no se puede arrastrar fuera de la rejilla
    fun limitar(o: Offset, z: Float, w: Float, h: Float) = Offset(o.x.coerceIn(w - w * z, 0f), o.y.coerceIn(h - h * z, 0f))

    fun reajustar() { escala = 1f; desplazamiento = Offset.Zero; foco = null }

    /** Centra y acerca el mapa sobre uno o varios puntos (centroide) y los resalta. */
    fun enfocar(miembros: List<PuntoMapa>, etiqueta: String) {
        foco = FocoMapa(miembros.map { it.nombre }.toSet(), etiqueta)
        val w = tamano.width.toFloat(); val h = tamano.height.toFloat()
        if (w <= 0f || h <= 0f || miembros.isEmpty()) return
        val xs = miembros.map { baseX(it.este, w) }
        val ys = miembros.map { baseY(it.norte, h) }
        val cx = xs.average().toFloat(); val cy = ys.average().toFloat()
        val extension = maxOf(xs.max() - xs.min(), ys.max() - ys.min())
        val z = (if (extension < 1f) 4f else 0.6f * minOf(w, h) / extension).coerceIn(1.5f, ZOOM_MAX)
        escala = z
        desplazamiento = limitar(Offset(w / 2f - cx * z, h / 2f - cy * z), z, w, h)
    }

    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .onSizeChanged { tamano = it }
            // pellizco = zoom; arrastre = mover. Con zoom 1x y un solo dedo no se consume el gesto,
            // asi la pantalla sigue desplazandose hacia abajo aunque el dedo empiece sobre el mapa.
            .pointerInput(rejilla) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val evento = awaitPointerEvent()
                        val dedos = evento.changes.count { it.pressed }
                        if (dedos >= 2 || escala > 1.001f) {
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            val zoom = evento.calculateZoom()
                            val pan = evento.calculatePan()
                            val centroide = evento.calculateCentroid(useCurrent = false)
                            val c = if (centroide.isSpecified) centroide else Offset(w / 2f, h / 2f)
                            val nueva = (escala * zoom).coerceIn(ZOOM_MIN, ZOOM_MAX)
                            val f = nueva / escala
                            desplazamiento = limitar((desplazamiento - c) * f + c + pan, nueva, w, h)
                            escala = nueva
                            evento.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (evento.changes.any { it.pressed })
                }
            }
            // toque sobre un punto: lo resalta y muestra su nombre y nivel
            .pointerInput(rejilla, puntos) {
                detectTapGestures { toque ->
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val radio = 28.dp.toPx()
                    val cercano = puntos.map { p ->
                        val o = Offset(baseX(p.este, w) * escala + desplazamiento.x, baseY(p.norte, h) * escala + desplazamiento.y)
                        p to (o - toque).getDistance()
                    }.filter { it.second <= radio }.minByOrNull { it.second }?.first
                    foco = cercano?.let { FocoMapa(setOf(it.nombre), "${it.nombre} · ${it.nivel.f1()} dB(A)") }
                }
            }
    ) {
        val w = size.width; val h = size.height
        val z = escala; val d = desplazamiento
        fun sx(e: Double) = baseX(e, w) * z + d.x
        fun sy(n: Double) = baseY(n, h) * z + d.y
        fun visible(o: Offset, margen: Float) = o.x >= -margen && o.x <= w + margen && o.y >= -margen && o.y <= h + margen

        val cw = w / rejilla.columnas * z
        val ch = h / rejilla.filas * z
        for (f in 0 until rejilla.filas) for (c in 0 until rejilla.columnas) {
            val x0 = c * cw + d.x; val y0 = f * ch + d.y
            if (x0 > w || y0 > h || x0 + cw < 0f || y0 + ch < 0f) continue
            drawRect(colorEscala(rejilla.valores[f][c]).copy(alpha = 0.85f), Offset(x0, y0), Size(cw + 1f, ch + 1f))
        }
        // curva de 85 dB aproximada: celdas frontera
        for (f in 0 until rejilla.filas - 1) for (c in 0 until rejilla.columnas - 1) {
            val a = rejilla.valores[f][c] >= 85; val b = rejilla.valores[f][c + 1] >= 85; val dd = rejilla.valores[f + 1][c] >= 85
            if (a != b || a != dd) drawRect(Rojo.copy(alpha = 0.55f), Offset((c + 0.5f) * cw + d.x, (f + 0.5f) * ch + d.y), Size(cw * 0.6f, ch * 0.6f))
        }

        // puntos: siempre se dibujan todos
        val enPantalla = puntos.map { p -> p to Offset(sx(p.este), sy(p.norte)) }.filter { visible(it.second, 20f) }
        val rBorde = 9.dp.toPx(); val rPunto = 6.dp.toPx()
        enPantalla.forEach { (p, o) ->
            drawCircle(Color.White, rBorde, o)
            drawCircle(colorNivel(p.nivel), rPunto, o)
        }
        val resaltados = foco?.nombres ?: emptySet()
        enPantalla.forEach { (p, o) ->
            if (p.nombre in resaltados) drawCircle(Azul, 14.dp.toPx(), o, style = Stroke(3.dp.toPx()))
        }

        // etiquetas: colocacion voraz; se omite la que choca con otra ya dibujada
        texto.textSize = 12.sp.toPx()
        halo.textSize = texto.textSize
        halo.strokeWidth = 3.dp.toPx()
        val altoTexto = texto.descent() - texto.ascent()
        val sep = 9.dp.toPx()
        val holgura = 2.dp.toPx()
        val nativo = drawContext.canvas.nativeCanvas
        val ocupados = ArrayList<android.graphics.RectF>()
        val textoNorte = "N ↑"
        val xNorte = w - texto.measureText(textoNorte) - 12.dp.toPx()
        val yNorte = 8.dp.toPx() - texto.ascent()
        ocupados += android.graphics.RectF(xNorte, yNorte + texto.ascent(), w, yNorte + texto.descent())
        val orden = enPantalla.sortedWith(
            compareByDescending<Pair<PuntoMapa, Offset>> { it.first.nombre in resaltados }.thenByDescending { it.first.nivel }
        )
        for ((p, o) in orden) {
            val etiqueta = "${p.nombre.take(16)} ${p.nivel.f0()}"
            val ancho = texto.measureText(etiqueta)
            val candidatos = listOf(
                android.graphics.RectF(o.x + sep, o.y - sep - altoTexto, o.x + sep + ancho, o.y - sep),   // arriba a la derecha
                android.graphics.RectF(o.x + sep, o.y + sep, o.x + sep + ancho, o.y + sep + altoTexto),   // abajo a la derecha
                android.graphics.RectF(o.x - sep - ancho, o.y - sep - altoTexto, o.x - sep, o.y - sep),   // arriba a la izquierda
                android.graphics.RectF(o.x - sep - ancho, o.y + sep, o.x - sep, o.y + sep + altoTexto)    // abajo a la izquierda
            )
            val libre = candidatos.firstOrNull { r ->
                r.left >= 0f && r.right <= w && r.top >= 0f && r.bottom <= h &&
                    ocupados.none { u -> u.intersects(r.left - holgura, r.top - holgura, r.right + holgura, r.bottom + holgura) }
            } ?: continue
            ocupados += libre
            val base = libre.bottom - texto.descent()
            nativo.drawText(etiqueta, libre.left, base, halo)
            nativo.drawText(etiqueta, libre.left, base, texto)
        }

        posicion?.let { (e, n) ->
            if (e in rejilla.eMin..rejilla.eMax && n in rejilla.nMin..rejilla.nMax) {
                val o = Offset(sx(e), sy(n))
                if (visible(o, 0f)) {
                    drawCircle(Azul, 10.dp.toPx(), o, style = Stroke(3.dp.toPx()))
                    drawCircle(Azul, 3.dp.toPx(), o)
                }
            }
        }
        // norte
        nativo.drawText(textoNorte, xNorte, yNorte, halo)
        nativo.drawText(textoNorte, xNorte, yNorte, texto)
        drawLine(Color.White, Offset(0f, size.height - 2f), Offset(size.width, size.height - 2f), 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
    }

    // ---- controles del mapa
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (escala > 1.01f) "Zoom ×${escala.toDouble().f1()} · arrastre para mover"
            else "Pellizque para acercar · toque un punto",
            fontSize = 11.sp, color = TextoSecundario, modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { reajustar() }, enabled = escala > 1.01f || foco != null) {
            Icon(Icons.Filled.ZoomOutMap, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Reajustar", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    foco?.let { Text(it.texto, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Azul) }
    leyenda()

    // ---- lista de puntos, de mayor a menor Leq; toque = centrar y acercar
    Spacer(Modifier.height(6.dp))
    Text(
        "Puntos del mapa · ${grupos.size} estaciones · ${puntos.size} puntos (toque para ubicar)",
        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextoPrincipal
    )
    Spacer(Modifier.height(2.dp))
    val listaVisible = if (verTodos) grupos else grupos.take(GRUPOS_VISIBLES)
    listaVisible.forEach { g ->
        val actual = foco
        val seleccionado = actual != null && g.miembros.all { it.nombre in actual.nombres }
        val compuesto = g.miembros.size > 1 || g.miembros[0].nombre != g.estacion
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(if (seleccionado) AzulSuave else Color.Transparent)
                .clickable {
                    enfocar(g.miembros,
                        if (g.miembros.size > 1) "${g.estacion} · ${g.miembros.size} puntos · Leq ${g.nivel.f1()} dB(A)"
                        else "${g.miembros[0].nombre} · ${g.nivel.f1()} dB(A)")
                }
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Punto(colorNivel(g.nivel))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(g.estacion, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (compuesto) Text(
                    if (g.miembros.size > 1) "${g.miembros.size} puntos · máx ${g.maximo.f1()} dB(A)" else g.miembros[0].nombre,
                    fontSize = 11.sp, color = TextoSecundario, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text("${g.nivel.f1()} dB(A)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colorNivel(g.nivel), fontFamily = Mono)
            if (g.miembros.size > 1) {
                IconButton(onClick = { abierto = if (abierto == g.estacion) null else g.estacion }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (abierto == g.estacion) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Ver puntos de ${g.estacion}", tint = TextoSecundario
                    )
                }
            }
        }
        if (abierto == g.estacion) {
            g.miembros.forEach { p ->
                val marcado = actual != null && actual.nombres.size == 1 && p.nombre in actual.nombres
                Row(
                    Modifier.fillMaxWidth().padding(start = 18.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (marcado) AzulSuave else Color.Transparent)
                        .clickable { enfocar(listOf(p), "${p.nombre} · ${p.nivel.f1()} dB(A)") }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Punto(colorNivel(p.nivel), 8.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(p.nombre, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.nivel.f1()} dB(A)", fontSize = 12.sp, color = colorNivel(p.nivel), fontFamily = Mono)
                }
            }
        }
    }
    if (grupos.size > GRUPOS_VISIBLES) {
        TextButton(onClick = { verTodos = !verTodos }) {
            Text(if (verTodos) "Ver menos" else "Ver todas las estaciones (${grupos.size})", fontSize = 13.sp, color = VerdeOscuro)
        }
    }
}

@Composable
private fun EscalaColores() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("60", fontSize = 11.sp, color = TextoSecundario)
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp))) {
            for (i in 0 until 40) Box(Modifier.weight(1f).height(10.dp).background(colorEscala(60.0 + i)))
        }
        Spacer(Modifier.width(6.dp))
        Text("100 dB(A)", fontSize = 11.sp, color = TextoSecundario)
    }
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(Rojo.copy(alpha = 0.55f)))
        Text("  frontera de 85 dB(A)", fontSize = 11.sp, color = TextoSecundario)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(Azul))
        Text("  su posición", fontSize = 11.sp, color = TextoSecundario)
    }
}

@Composable
private fun PrediccionCoordenada(mapa: List<PuntoMapa>, gps: EstadoGps) {
    var este by remember { mutableStateOf("") }
    var norte by remember { mutableStateOf("") }
    Tarjeta {
        if (mapa.size < 2) {
            Text("Se necesitan al menos 2 puntos con coordenadas.", color = TextoSecundario, fontSize = 13.sp)
            return@Tarjeta
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Campo(este, { este = it }, "Este (m)", Modifier.weight(1f), numerico = true)
            Campo(norte, { norte = it }, "Norte (m)", Modifier.weight(1f), numerico = true)
        }
        Spacer(Modifier.height(6.dp))
        BotonSecundario("Usar mi posición GPS", Icons.Filled.MyLocation, Modifier.fillMaxWidth(), habilitado = gps.conSenal) {
            gps.utm?.let { este = it.este.f1(); norte = it.norte.f1() }
        }
        val e = este.aDouble(); val n = norte.aDouble()
        if (e != null && n != null) {
            val p = Analisis.idw(mapa, e, n)
            if (p != null) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(p.nivel.f1(), fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, color = colorNivel(p.nivel), fontFamily = Mono)
                    Text(" dB(A) estimado", color = TextoSecundario, modifier = Modifier.padding(bottom = 6.dp))
                }
                FilaDato("Tiempo permitido", Norma.formatoTiempo(Norma.tiempoPermitidoH(p.nivel)))
                Text("Puntos que más pesan en la estimación:", fontSize = 12.sp, color = TextoSecundario)
                p.vecinos.forEach { (pm, w) ->
                    FilaDato("  ${pm.nombre} (${pm.nivel.f1()} dB)", "${(w * 100).f0()} %", mono = true)
                }
                Text("Estimación por distancia inversa al cuadrado; es más confiable dentro del área rodeada por mediciones.",
                    fontSize = 11.sp, color = TextoSecundario)
            }
        }
    }
}

@Composable
private fun PerfilHorario(perfil: Array<Double?>) {
    val minV = 40.0; val maxV = 110.0
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val ancho = size.width / 24f
        fun y(v: Double) = (size.height * (1 - (v - minV) / (maxV - minV))).toFloat()
        drawLine(Rojo, Offset(0f, y(85.0)), Offset(size.width, y(85.0)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        perfil.forEachIndexed { h, v ->
            if (v != null) {
                val top = y(v.coerceIn(minV, maxV))
                drawRect(colorNivel(v), Offset(h * ancho + ancho * 0.15f, top), Size(ancho * 0.7f, size.height - top))
            } else {
                drawRect(Borde, Offset(h * ancho + ancho * 0.15f, size.height - 3f), Size(ancho * 0.7f, 3f))
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        listOf("0 h", "6 h", "12 h", "18 h", "23 h").forEachIndexed { i, s ->
            Text(s, fontSize = 10.sp, color = TextoSecundario, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SimuladorJornada(porPunto: List<ResumenPunto>) {
    val filas = remember {
        mutableStateListOf<FilaJornada>().apply { porPunto.firstOrNull()?.let { add(FilaJornada(it.punto, "8")) } }
    }
    Tarjeta {
        Text("Distribuya las horas del trabajador entre los puntos medidos para estimar su dosis diaria.", fontSize = 13.sp, color = TextoSecundario)
        Spacer(Modifier.height(8.dp))
        filas.forEachIndexed { i, fila ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.6f)) {
                    SelectorTexto(porPunto.map { it.punto }, fila.punto) { filas[i] = fila.copy(punto = it) }
                }
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(0.8f)) { Campo(fila.horas, { filas[i] = fila.copy(horas = it) }, "Horas", numerico = true) }
                IconButton(onClick = { filas.removeAt(i) }) { Icon(Icons.Filled.Close, "Quitar", tint = TextoSecundario) }
            }
            Spacer(Modifier.height(6.dp))
        }
        BotonSecundario("Agregar tramo", Icons.Filled.Add, Modifier.fillMaxWidth()) {
            filas.add(FilaJornada(porPunto.getOrNull(filas.size % porPunto.size.coerceAtLeast(1))?.punto ?: "", "1"))
        }
        val tramos = filas.mapNotNull { f ->
            val p = porPunto.firstOrNull { it.punto == f.punto }; val h = f.horas.aDouble()
            if (p != null && h != null && h > 0) Analisis.Tramo(p.punto, p.leq, h) else null
        }
        if (tramos.isNotEmpty()) {
            val (dosis, twa) = Analisis.dosisJornada(tramos)
            val horas = tramos.sumOf { it.horas }
            Spacer(Modifier.height(10.dp))
            tramos.forEach { t -> FilaDato("${t.punto} · ${t.nivel.f1()} dB · ${t.horas.f1()} h", "${t.dosis.f0()} %", mono = true) }
            Spacer(Modifier.height(6.dp))
            Tarjeta(fondo = if (dosis >= 100) RojoSuave else VerdeSuave, borde = if (dosis >= 100) RojoSuave else VerdeSuave, relleno = 12.dp) {
                FilaDato("Horas totales", "${horas.f1()} h", mono = true)
                FilaDato("Dosis diaria", "${dosis.f0()} %", if (dosis >= 100) Rojo else VerdeOscuro, mono = true)
                FilaDato("Nivel equivalente 8 h (TWA)", "${twa.f1()} dB(A)", colorNivel(twa), mono = true)
                Text(
                    if (dosis >= 100) "Sobreexposición: reducir tiempo en los puntos más ruidosos, controles de ingeniería y protección auditiva obligatoria con atenuación verificada."
                    else if (dosis >= 50) "Dosis sobre el 50 %: incluir al trabajador en vigilancia médica auditiva."
                    else "Dosis dentro de lo permitido.",
                    fontSize = 12.sp, color = TextoPrincipal
                )
            }
        }
    }
}

@Composable
private fun SelectorTexto(opciones: List<String>, actual: String, onSeleccion: (String) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = abierto, onExpandedChange = { abierto = it }) {
        OutlinedTextField(
            value = actual, onValueChange = {}, readOnly = true, label = { Text("Punto") }, singleLine = true,
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = abierto) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Verde, unfocusedBorderColor = Borde)
        )
        ExposedDropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
            opciones.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onSeleccion(o); abierto = false }) }
        }
    }
}
