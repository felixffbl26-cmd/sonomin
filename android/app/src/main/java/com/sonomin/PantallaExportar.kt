package com.sonomin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PantallaExportar(vm: MainViewModel) {
    val todas by vm.mediciones.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val proyectos by vm.proyectos.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var ultimo by remember { mutableStateOf<ArchivoExportado?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    var confirmarBorrado by remember { mutableStateOf(false) }
    var soloProyecto by remember { mutableStateOf(true) }

    val proyecto = proyectos.firstOrNull { it.id == a.proyectoActivo }
    val ms = if (soloProyecto && proyecto != null) todas.filter { it.proyectoId == proyecto.id } else todas

    fun exportar(nombre: String, mime: String, generar: () -> ByteArray) {
        if (ms.isEmpty()) { vm.avisar("No hay mediciones para exportar."); return }
        trabajando = true
        alcance.launch {
            try {
                val arch = withContext(Dispatchers.IO) { Exportador.guardar(ctx, nombre, mime, generar()) }
                ultimo = arch
                vm.avisar("Guardado en ${arch.ubicacion}")
            } catch (e: Exception) {
                vm.avisar("No se pudo exportar: ${e.message}")
            } finally {
                trabajando = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (proyecto != null) {
            Chips(listOf(true, false), soloProyecto,
                { if (it) "Solo ${proyecto.nombre.take(18)}" else "Todos los proyectos" }) { soloProyecto = it }
        }
        Text("${ms.size} mediciones · ${ms.sumOf { it.fotosLista().size }} fotos", fontSize = 13.sp, color = TextoSecundario)

        Tarjeta {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconoCirculo(Icons.Filled.TableChart); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Datos CSV (Python / Excel)", fontWeight = FontWeight.Bold)
                    Text("Proyecto, modo, coordenadas, niveles, normas, fotos y serie de 1 s.", fontSize = 12.sp, color = TextoSecundario)
                }
            }
            Spacer(Modifier.height(10.dp))
            BotonPrincipal("EXPORTAR CSV", Icons.Filled.TableChart, Modifier.fillMaxWidth(), habilitado = !trabajando) {
                exportar(Exportador.nombreArchivo("SONOMIN_mediciones", "csv"), "text/csv") {
                    ("﻿" + Exportador.csv(ms)).toByteArray(Charsets.UTF_8)
                }
            }
        }
        Tarjeta {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconoCirculo(Icons.Filled.PictureAsPdf, Azul, AzulSuave); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Informe PDF", fontWeight = FontWeight.Bold)
                    Text("Membrete, resumen, niveles por punto, registro completo y notas técnicas.", fontSize = 12.sp, color = TextoSecundario)
                }
            }
            Spacer(Modifier.height(10.dp))
            BotonPrincipal("GENERAR INFORME PDF", Icons.Filled.PictureAsPdf, Modifier.fillMaxWidth(), color = Azul, habilitado = !trabajando) {
                exportar(Exportador.nombreArchivo("SONOMIN_informe", "pdf"), "application/pdf") { Exportador.pdf(ms, a, proyecto) }
            }
        }
        if (trabajando) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Verde)
        ultimo?.let { arch ->
            Tarjeta(fondo = VerdeSuave, borde = VerdeSuave) {
                Text("Último archivo", fontSize = 12.sp, color = TextoSecundario)
                Text(arch.nombre, fontWeight = FontWeight.Bold)
                Text(arch.ubicacion, fontSize = 12.sp, fontFamily = Mono, color = VerdeOscuro)
                Spacer(Modifier.height(8.dp))
                BotonSecundario("Compartir (WhatsApp, correo, Drive…)", Icons.Filled.Share, Modifier.fillMaxWidth()) {
                    Exportador.compartir(ctx, arch)
                }
            }
        }
        Text("Las fotos quedan en la memoria del celular, dentro de Android/data/pe.edu.unap.sonomin/files/fotos. " +
            "Si usa el servidor, las fotos llegan solas a la computadora.", fontSize = 12.sp, color = TextoSecundario)

        Tarjeta {
            Text("Exporte el CSV antes de borrar. El borrado no se puede deshacer.", fontSize = 12.sp, color = TextoSecundario)
            Spacer(Modifier.height(8.dp))
            BotonSecundario("Borrar todas las mediciones", Icons.Filled.DeleteForever, Modifier.fillMaxWidth(), color = Rojo,
                habilitado = todas.isNotEmpty()) { confirmarBorrado = true }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmarBorrado) {
        AlertDialog(
            onDismissRequest = { confirmarBorrado = false },
            title = { Text("Borrar ${todas.size} mediciones") },
            text = { Text("¿Ya exportó el CSV? Se eliminarán todas las mediciones de todos los proyectos.") },
            confirmButton = { TextButton(onClick = { vm.eliminarTodas(); confirmarBorrado = false }) { Text("Borrar", color = Rojo) } },
            dismissButton = { TextButton(onClick = { confirmarBorrado = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
fun PantallaCalibracion(vm: MainViewModel, permisoMic: Boolean) {
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val nivel by vm.nivelVivo.collectAsStateWithLifecycle()
    val cal by vm.calibracion.collectAsStateWithLifecycle()
    var lectura by remember { mutableStateOf("") }
    var patron by remember(a.patron) { mutableStateOf(a.patron) }
    var ajusteManual by remember(a.offsetCal) { mutableStateOf(a.offsetCal.f2()) }

    DisposableEffect(permisoMic) {
        if (permisoMic) vm.usarMicrofono("calibrar", true)
        onDispose { vm.usarMicrofono("calibrar", false) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Tarjeta(fondo = if (a.calibrado) VerdeSuave else AmbarSuave, borde = if (a.calibrado) VerdeSuave else AmbarSuave) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconoCirculo(Icons.Filled.Tune, if (a.calibrado) VerdeOscuro else Ambar, Blanco)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (a.calibrado) "Calibrado" else "Sin calibrar", fontWeight = FontWeight.Bold,
                        color = if (a.calibrado) VerdeOscuro else Ambar)
                    Text(
                        if (a.calibrado) "Ajuste ${a.offsetCal.f2()} dB · ${a.patron.ifBlank { "patrón s/e" }} · " +
                            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(a.fechaCalMs))
                        else "Ajuste por defecto ${a.offsetCal.f1()} dB: los niveles son referenciales.",
                        fontSize = 12.sp, color = TextoSecundario
                    )
                }
            }
        }
        Tarjeta(fondo = Fondo, relleno = 12.dp) {
            Text("Procedimiento", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
                "1. Coloque el celular junto al sonómetro patrón, los micrófonos a la misma altura y hacia la fuente.\n" +
                "2. Use una fuente estable: calibrador acústico de 94 dB, compresora o ventilador.\n" +
                "3. Escriba la lectura del sonómetro y pulse CALIBRAR. El celular mide 10 s.\n" +
                "4. Repita con otro nivel; la diferencia entre ambos debe ser menor a 2 dB.",
                fontSize = 12.sp, color = TextoSecundario, lineHeight = 17.sp
            )
        }
        Tarjeta {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = VerdeOscuro)
                Spacer(Modifier.width(8.dp))
                Text("Celular ahora: ", fontSize = 13.sp, color = TextoSecundario)
                Text("${nivel?.f1() ?: "--"} dB(A)", fontWeight = FontWeight.Bold, fontFamily = Mono)
            }
            Spacer(Modifier.height(8.dp))
            Campo(patron, { patron = it }, "Sonómetro patrón (marca, modelo, serie)")
            Spacer(Modifier.height(6.dp))
            Campo(lectura, { lectura = it }, "Lectura del sonómetro en dB(A)", numerico = true)
            Spacer(Modifier.height(8.dp))
            if (cal.activa) {
                LinearProgressIndicator(progress = { cal.progreso }, modifier = Modifier.fillMaxWidth(), color = Verde)
                Text("Midiendo 10 s… no mueva el celular.", fontSize = 12.sp, color = VerdeOscuro)
            } else {
                BotonPrincipal("CALIBRAR (10 s)", Icons.Filled.Tune, Modifier.fillMaxWidth(), habilitado = permisoMic) {
                    val l = lectura.aDouble()
                    if (l == null || l < 30 || l > 140) vm.avisar("Ingrese la lectura del sonómetro (30–140 dB).")
                    else vm.calibrar(l, patron.trim())
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Ajuste manual, si ya conoce la corrección de este celular", fontSize = 12.sp, color = TextoSecundario)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Campo(ajusteManual, { ajusteManual = it }, "Ajuste (dB)", Modifier.weight(1f), numerico = true)
                Spacer(Modifier.width(8.dp))
                BotonSecundario("Aplicar", null) {
                    val o = ajusteManual.aDouble()
                    if (o == null || o < 50 || o > 160) vm.avisar("Ajuste fuera de rango (50–160 dB).")
                    else vm.ajusteManual(o, patron.trim())
                }
            }
            if (a.calibrado) {
                Spacer(Modifier.height(6.dp))
                Enlace("Quitar calibración") { vm.quitarCalibracion() }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
