@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonomin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------------------------------------------------------------- colores por nivel

fun colorNivel(nivel: Double): Color = when (Norma.semaforo(nivel)) {
    Semaforo.EXCEDE -> Rojo
    Semaforo.PRECAUCION -> Ambar
    Semaforo.CONFORME -> VerdeOscuro
}

fun fondoNivel(nivel: Double): Color = when (Norma.semaforo(nivel)) {
    Semaforo.EXCEDE -> RojoSuave
    Semaforo.PRECAUCION -> AmbarSuave
    Semaforo.CONFORME -> VerdeSuave
}

fun textoSemaforo(nivel: Double): String = when (Norma.semaforo(nivel)) {
    Semaforo.EXCEDE -> "EXCEDE 85 dB(A)"
    Semaforo.PRECAUCION -> "NIVEL DE ACCIÓN"
    Semaforo.CONFORME -> "CONFORME"
}

/** Escala continua verde → ámbar → rojo para mapas (60–100 dB). */
fun colorEscala(nivel: Double): Color {
    val t = ((nivel - 60.0) / 40.0).coerceIn(0.0, 1.0).toFloat()
    val a = Color(0xFF2ECC71); val b = Color(0xFFF4C542); val c = Color(0xFFE74C3C)
    return if (t < 0.5f) mezclar(a, b, t * 2f) else mezclar(b, c, (t - 0.5f) * 2f)
}

private fun mezclar(x: Color, y: Color, t: Float) = Color(
    red = x.red + (y.red - x.red) * t, green = x.green + (y.green - x.green) * t,
    blue = x.blue + (y.blue - x.blue) * t, alpha = 1f
)

// ---------------------------------------------------------------- contenedores

@Composable
fun Tarjeta(
    modifier: Modifier = Modifier,
    fondo: Color = Blanco,
    borde: Color = Borde,
    relleno: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(fondo)
            .border(1.dp, borde, RoundedCornerShape(18.dp))
            .padding(relleno),
        content = content
    )
}

@Composable
fun TituloSeccion(texto: String, modifier: Modifier = Modifier) {
    Text(
        texto.uppercase(), style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
        color = TextoSecundario, modifier = modifier.padding(top = 8.dp, bottom = 6.dp, start = 2.dp)
    )
}

@Composable
fun EncabezadoPantalla(titulo: String, subtitulo: String) {
    Column(Modifier.padding(bottom = 6.dp)) {
        Text(titulo, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = TextoPrincipal)
        Text(subtitulo, fontSize = 13.sp, color = TextoSecundario)
    }
}

@Composable
fun FilaDato(etiqueta: String, valor: String, colorValor: Color = TextoPrincipal, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(etiqueta, fontSize = 13.sp, color = TextoSecundario, modifier = Modifier.weight(1f))
        Text(valor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colorValor,
            fontFamily = if (mono) Mono else null, textAlign = TextAlign.End)
    }
}

@Composable
fun IconoCirculo(icono: ImageVector, color: Color = VerdeOscuro, fondo: Color = VerdeSuave) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(fondo), contentAlignment = Alignment.Center) {
        Icon(icono, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun Insignia(texto: String, color: Color, fondo: Color) {
    Text(
        texto, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(fondo).padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

// ---------------------------------------------------------------- botones

@Composable
fun BotonPrincipal(texto: String, icono: ImageVector?, modifier: Modifier = Modifier, color: Color = Verde,
                   habilitado: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = habilitado, modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Blanco),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        if (icono != null) { Icon(icono, null); Spacer(Modifier.width(8.dp)) }
        Text(texto, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
fun BotonSecundario(texto: String, icono: ImageVector?, modifier: Modifier = Modifier, color: Color = VerdeOscuro,
                    habilitado: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = habilitado, modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.2.dp, color.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color)
    ) {
        if (icono != null) { Icon(icono, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
        Text(texto, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------- entradas

@Composable
fun Campo(
    valor: String, onCambio: (String) -> Unit, etiqueta: String, modifier: Modifier = Modifier,
    numerico: Boolean = false, icono: ImageVector? = null, habilitado: Boolean = true, lineas: Int = 1,
    oculto: Boolean = false
) {
    OutlinedTextField(
        value = valor, onValueChange = onCambio, label = { Text(etiqueta) },
        modifier = modifier.fillMaxWidth(), enabled = habilitado,
        singleLine = lineas == 1, minLines = lineas,
        leadingIcon = if (icono != null) { { Icon(icono, null, tint = VerdeOscuro) } } else null,
        keyboardOptions = if (oculto) KeyboardOptions(keyboardType = KeyboardType.Password)
            else if (numerico) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        visualTransformation = if (oculto) PasswordVisualTransformation() else VisualTransformation.None,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Verde, unfocusedBorderColor = Borde, focusedLabelColor = VerdeOscuro,
            unfocusedContainerColor = Blanco, focusedContainerColor = Blanco
        )
    )
}

/** Campo con lista desplegable de sugerencias; admite texto libre. */
@Composable
fun CampoSugerencias(valor: String, onCambio: (String) -> Unit, etiqueta: String, opciones: List<String>, icono: ImageVector? = null) {
    var abierto by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = abierto, onExpandedChange = { abierto = it }) {
        OutlinedTextField(
            value = valor, onValueChange = { onCambio(it) }, label = { Text(etiqueta) },
            modifier = Modifier.menuAnchor().fillMaxWidth(), singleLine = true,
            leadingIcon = if (icono != null) { { Icon(icono, null, tint = VerdeOscuro) } } else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = abierto) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Verde, unfocusedBorderColor = Borde, focusedLabelColor = VerdeOscuro,
                unfocusedContainerColor = Blanco, focusedContainerColor = Blanco
            )
        )
        val filtradas = opciones.filter { valor.isBlank() || it.contains(valor, ignoreCase = true) }.ifEmpty { opciones }
        ExposedDropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
            filtradas.forEach { op ->
                DropdownMenuItem(text = { Text(op) }, onClick = { onCambio(op); abierto = false })
            }
        }
    }
}

@Composable
fun <T> Chips(opciones: List<T>, seleccionado: T, etiqueta: (T) -> String, onSeleccion: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        opciones.forEach { op ->
            FilterChip(
                selected = op == seleccionado, onClick = { onSeleccion(op) },
                label = { Text(etiqueta(op), fontWeight = if (op == seleccionado) FontWeight.Bold else FontWeight.Normal) },
                shape = RoundedCornerShape(12.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = VerdeSuave, selectedLabelColor = VerdeOscuro,
                    containerColor = Blanco, labelColor = TextoSecundario
                )
            )
        }
    }
}

// ---------------------------------------------------------------- medidor

@Composable
fun Medidor(nivel: Double?, maximo: Double?, modifier: Modifier = Modifier) {
    val minimo = 30.0; val tope = 130.0
    val color = nivel?.let { colorNivel(it) } ?: TextoSecundario
    Box(modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(230.dp)) {
            val grosor = 22.dp.toPx()
            val lado = size.minDimension - grosor
            val esquina = Offset((size.width - lado) / 2, (size.height - lado) / 2)
            val tam = Size(lado, lado)
            drawArc(Borde, 150f, 240f, false, esquina, tam, style = Stroke(grosor, cap = StrokeCap.Round))
            // marcas de 80 y 85 dB
            fun angulo(v: Double) = 150f + (((v - minimo) / (tope - minimo)).coerceIn(0.0, 1.0) * 240.0).toFloat()
            drawArc(AmbarSuave, angulo(80.0), angulo(85.0) - angulo(80.0), false, esquina, tam, style = Stroke(grosor))
            drawArc(RojoSuave, angulo(85.0), 390f - angulo(85.0), false, esquina, tam, style = Stroke(grosor))
            if (nivel != null) {
                drawArc(color, 150f, angulo(nivel) - 150f, false, esquina, tam, style = Stroke(grosor, cap = StrokeCap.Round))
            }
            if (maximo != null) {
                val a = Math.toRadians(angulo(maximo).toDouble())
                val r = lado / 2
                val cx = size.width / 2; val cy = size.height / 2
                drawLine(TextoPrincipal,
                    Offset(cx + ((r - grosor * 0.7f) * Math.cos(a)).toFloat(), cy + ((r - grosor * 0.7f) * Math.sin(a)).toFloat()),
                    Offset(cx + ((r + grosor * 0.7f) * Math.cos(a)).toFloat(), cy + ((r + grosor * 0.7f) * Math.sin(a)).toFloat()),
                    strokeWidth = 3.dp.toPx())
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(nivel?.f1() ?: "--.-", fontSize = 54.sp, fontWeight = FontWeight.ExtraBold, color = color, fontFamily = Mono)
            Text("dB(A)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextoSecundario)
            if (nivel != null) {
                Spacer(Modifier.height(6.dp))
                Insignia(textoSemaforo(nivel), colorNivel(nivel), fondoNivel(nivel))
            }
        }
    }
}

// ---------------------------------------------------------------- gráficos

@Composable
fun GraficoSerie(serie: List<Double>, modifier: Modifier = Modifier, alto: Dp = 150.dp) {
    if (serie.size < 2) { Text("Serie insuficiente para graficar.", color = TextoSecundario, fontSize = 13.sp); return }
    val minV = minOf(serie.min(), 70.0) - 3
    val maxV = maxOf(serie.max(), 90.0) + 3
    Canvas(modifier.fillMaxWidth().height(alto)) {
        fun yDe(v: Double) = (size.height * (1 - (v - minV) / (maxV - minV))).toFloat()
        val guia = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        drawLine(Rojo, Offset(0f, yDe(85.0)), Offset(size.width, yDe(85.0)), strokeWidth = 2f, pathEffect = guia)
        drawLine(Ambar, Offset(0f, yDe(80.0)), Offset(size.width, yDe(80.0)), strokeWidth = 2f, pathEffect = guia)
        val camino = Path()
        serie.forEachIndexed { i, v ->
            val x = size.width * i / (serie.size - 1)
            if (i == 0) camino.moveTo(x, yDe(v)) else camino.lineTo(x, yDe(v))
        }
        drawPath(camino, Azul, style = Stroke(width = 2.5.dp.toPx()))
    }
    Row(Modifier.fillMaxWidth()) {
        Text("0 s", fontSize = 11.sp, color = TextoSecundario, modifier = Modifier.weight(1f))
        Text("— 85 dB(A)", fontSize = 11.sp, color = Rojo); Spacer(Modifier.width(10.dp))
        Text("— 80 dB(A)", fontSize = 11.sp, color = Ambar); Spacer(Modifier.width(10.dp))
        Text("${serie.size} s", fontSize = 11.sp, color = TextoSecundario)
    }
}

@Composable
fun BarraNivel(etiqueta: String, nivel: Double, detalle: String = "", minimo: Double = 40.0, maximo: Double = 120.0) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(etiqueta, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            if (detalle.isNotEmpty()) Text(detalle, fontSize = 11.sp, color = TextoSecundario)
            Spacer(Modifier.width(8.dp))
            Text("${nivel.f1()} dB(A)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colorNivel(nivel), fontFamily = Mono)
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)).background(Fondo)) {
            val f = ((nivel - minimo) / (maximo - minimo)).coerceIn(0.02, 1.0).toFloat()
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(colorNivel(nivel)))
        }
    }
}

// ---------------------------------------------------------------- logotipo

@Composable
fun LogoSonomin(tam: Dp = 120.dp) {
    Box(Modifier.size(tam).clip(RoundedCornerShape(tam / 5)).background(Azul), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(tam * 0.8f)) {
            val w = size.width; val h = size.height
            val cerro = Path().apply {
                moveTo(w * 0.05f, h * 0.78f); lineTo(w * 0.36f, h * 0.30f); lineTo(w * 0.52f, h * 0.52f)
                lineTo(w * 0.64f, h * 0.38f); lineTo(w * 0.95f, h * 0.78f); close()
            }
            drawPath(cerro, Color.White)
            drawArc(Azul, 180f, 180f, true, Offset(w * 0.40f, h * 0.60f), Size(w * 0.18f, h * 0.18f))
            drawRect(Azul, Offset(w * 0.40f, h * 0.69f), Size(w * 0.18f, h * 0.09f))
            for (i in 0..2) {
                val r = w * (0.12f + i * 0.10f)
                drawArc(Verde, -60f, 120f, false, Offset(w * 0.70f - r, h * 0.28f - r), Size(r * 2, r * 2),
                    style = Stroke(width = w * 0.045f, cap = StrokeCap.Round))
            }
            drawRect(Verde, Offset(w * 0.05f, h * 0.82f), Size(w * 0.90f, h * 0.04f))
        }
    }
}

@Composable
fun Punto(color: Color, tam: Dp = 10.dp) {
    Box(Modifier.size(tam).clip(CircleShape).background(color))
}

@Composable
fun Enlace(texto: String, onClick: () -> Unit) {
    Text(texto, color = VerdeOscuro, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.clickable(onClick = onClick).padding(4.dp))
}

// ---------------------------------------------------------------- fotos de evidencia

fun cargarMiniatura(ruta: String, muestreo: Int = 4): android.graphics.Bitmap? = try {
    android.graphics.BitmapFactory.decodeFile(ruta, android.graphics.BitmapFactory.Options().apply { inSampleSize = muestreo })
} catch (e: Exception) {
    null
}

@Composable
fun FotosMedicion(m: Medicion) {
    val rutas = m.fotosLista()
    var ampliada by remember { mutableStateOf<String?>(null) }
    Text("Evidencia fotográfica (${rutas.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
    if (rutas.isEmpty()) {
        Text("Esta medición no tiene foto.", fontSize = 12.sp, color = TextoSecundario)
        return
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rutas.forEach { ruta ->
            val bmp = remember(ruta) { cargarMiniatura(ruta) }
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(), contentDescription = "Evidencia",
                    modifier = Modifier.size(170.dp).clip(RoundedCornerShape(12.dp)).clickable { ampliada = ruta },
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop
                )
            } else {
                Text("Foto no encontrada", fontSize = 11.sp, color = Ambar)
            }
        }
    }
    ampliada?.let { ruta ->
        val grande = remember(ruta) { cargarMiniatura(ruta, 2) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { ampliada = null },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { ampliada = null }) { Text("Cerrar", color = VerdeOscuro) }
            },
            text = {
                if (grande != null) androidx.compose.foundation.Image(
                    bitmap = grande.asImageBitmap(), contentDescription = "Evidencia",
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                ) else Text("No se pudo abrir la foto.")
            }
        )
    }
}
