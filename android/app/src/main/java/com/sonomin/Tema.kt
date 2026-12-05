package com.sonomin

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Paleta tomada de AERO FILEX (Soft UI): fondo claro, verde esmeralda, azul institucional.
val Verde = Color(0xFF2ECC71)
val VerdeOscuro = Color(0xFF1E9E57)
val VerdeSuave = Color(0xFFE8F8EF)
val Azul = Color(0xFF0C2D5C)
val AzulSuave = Color(0xFFE7EEF8)
val Fondo = Color(0xFFF5F7F6)
val Blanco = Color(0xFFFFFFFF)
val TextoPrincipal = Color(0xFF1B2430)
val TextoSecundario = Color(0xFF6B7785)
val Borde = Color(0xFFE2E8E4)
val Rojo = Color(0xFFE74C3C)
val RojoSuave = Color(0xFFFDECEA)
val Ambar = Color(0xFFE69A0B)
val AmbarSuave = Color(0xFFFEF5E4)

private val Esquema = lightColorScheme(
    primary = Verde,
    onPrimary = Blanco,
    primaryContainer = VerdeSuave,
    onPrimaryContainer = VerdeOscuro,
    secondary = Azul,
    onSecondary = Blanco,
    background = Fondo,
    onBackground = TextoPrincipal,
    surface = Blanco,
    onSurface = TextoPrincipal,
    surfaceVariant = Fondo,
    onSurfaceVariant = TextoSecundario,
    outline = Borde,
    error = Rojo,
    onError = Blanco
)

private val Tipografia = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = TextoPrincipal),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp)
)

val Mono = FontFamily.Monospace

@Composable
fun TemaSonomin(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Esquema, typography = Tipografia, content = content)
}
