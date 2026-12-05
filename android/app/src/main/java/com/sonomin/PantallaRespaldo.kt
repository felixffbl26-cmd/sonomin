package com.sonomin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Respaldo de los datos, audio opcional y actualización de la app. */
@Composable
fun PantallaRespaldo(vm: MainViewModel) {
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val ms by vm.mediciones.collectAsStateWithLifecycle()
    val act by vm.actualizacion.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Tarjeta {
            Text("Respaldo de las mediciones", fontWeight = FontWeight.Bold)
            Text("Cada día se guarda en este celular un archivo con todas las mediciones y la huella SHA-256 de cada una " +
                "(carpeta Documentos/SONOMIN). La copia oficial está en la nube, que además se copia cada noche en Google Drive.",
                fontSize = 13.sp, color = TextoSecundario)
            Spacer(Modifier.height(8.dp))
            FilaDato("Mediciones en el celular", ms.size.toString(), mono = true)
            FilaDato("Último respaldo del celular", a.respaldoUltimo.ifBlank { "todavía ninguno" })
            Spacer(Modifier.height(6.dp))
            Interruptor("Respaldo automático diario", a.respaldoDiario) { vm.fijarRespaldoDiario(it) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonPrincipal("Respaldar ahora", null, Modifier.weight(1f)) { vm.respaldarAhora() }
                BotonSecundario("Guardar en Drive", Icons.Filled.Share, Modifier.weight(1f)) { vm.respaldoACompartir() }
            }
            Text("«Guardar en Drive» abre el menú de compartir de Android: elija Drive y la carpeta.",
                fontSize = 11.sp, color = TextoSecundario)
        }
        Tarjeta {
            Text("Clip de audio al pasar el límite", fontWeight = FontWeight.Bold)
            Text("Si lo activa, cuando una medición supere 85 dB(A) la app guarda un clip corto (unos 10 segundos) del momento " +
                "más fuerte, para identificar la fuente del ruido. Se guarda en el celular y se sube al tablero junto con la " +
                "medición, donde lo escuchan el administrador y el responsable del proyecto. Nunca se graba de forma continua y " +
                "puede contener voces cercanas: avise a las personas presentes. Está apagado por defecto.",
                fontSize = 13.sp, color = TextoSecundario)
            Spacer(Modifier.height(8.dp))
            Interruptor("Guardar clips de audio (con consentimiento de los presentes)", a.clipsAudio) { vm.fijarClipsAudio(it) }
        }
        Tarjeta {
            Text("Actualización de la app", fontWeight = FontWeight.Bold)
            FilaDato("Versión instalada", vm.versionApp, mono = true)
            Spacer(Modifier.height(6.dp))
            Interruptor("Avisarme cuando haya una versión nueva", a.avisarActualizaciones) { vm.fijarAvisarActualizaciones(it) }
            Spacer(Modifier.height(8.dp))
            when (val e = act) {
                is EstadoActualizacion.Buscando -> Text("Buscando…", fontSize = 13.sp, color = TextoSecundario)
                is EstadoActualizacion.AlDia -> Text("Ya tiene la última versión.", fontSize = 13.sp, color = VerdeOscuro, fontWeight = FontWeight.SemiBold)
                is EstadoActualizacion.Error -> Text(e.mensaje, fontSize = 13.sp, color = Rojo)
                is EstadoActualizacion.Disponible -> Text("Hay una versión nueva: ${e.v.nombre}", fontSize = 13.sp, color = VerdeOscuro, fontWeight = FontWeight.SemiBold)
                is EstadoActualizacion.Descargando -> Text("Descargando… ${(e.progreso * 100).toInt()} %", fontSize = 13.sp)
                is EstadoActualizacion.Lista -> Text("Lista para instalar: ${e.v.nombre}", fontSize = 13.sp, color = VerdeOscuro, fontWeight = FontWeight.SemiBold)
                else -> {}
            }
            Spacer(Modifier.height(6.dp))
            BotonSecundario("Buscar actualizaciones", Icons.Filled.CloudSync, Modifier.fillMaxWidth(),
                habilitado = act !is EstadoActualizacion.Buscando && act !is EstadoActualizacion.Descargando) { vm.buscarActualizacion(true) }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Ventana de "hay una versión nueva": descargar, comprobar la huella e instalar. Android siempre pide confirmar la instalación. */
@Composable
fun HostActualizacion(vm: MainViewModel) {
    val act by vm.actualizacion.collectAsStateWithLifecycle()
    when (val e = act) {
        is EstadoActualizacion.Disponible -> AlertDialog(
            onDismissRequest = { vm.omitirActualizacion() },
            containerColor = Blanco,
            title = { Text("Nueva versión de SONOMIN", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(e.v.nombre, fontWeight = FontWeight.Bold, color = VerdeOscuro)
                    if (e.v.notas.isNotBlank()) { Spacer(Modifier.height(6.dp)); Text(e.v.notas.take(600), fontSize = 13.sp) }
                    Spacer(Modifier.height(8.dp))
                    Text("Sus mediciones y su sesión se conservan. Se descarga (${(e.v.tamanoBytes / 1_000_000.0).f1()} MB), " +
                        "se comprueba la huella SHA-256 y Android le pedirá confirmar la instalación.",
                        fontSize = 12.sp, color = TextoSecundario)
                }
            },
            confirmButton = { TextButton(onClick = { vm.descargarActualizacion() }) { Text("Descargar", fontWeight = FontWeight.Bold, color = VerdeOscuro) } },
            dismissButton = { TextButton(onClick = { vm.omitirActualizacion() }) { Text("Más tarde") } }
        )
        is EstadoActualizacion.Descargando -> AlertDialog(
            onDismissRequest = { },
            containerColor = Blanco,
            title = { Text("Descargando ${e.v.nombre}", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    LinearProgressIndicator(progress = { e.progreso }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text("${(e.progreso * 100).toInt()} %", fontSize = 13.sp)
                }
            },
            confirmButton = { },
            dismissButton = { TextButton(onClick = { vm.omitirActualizacion() }) { Text("Cancelar") } }
        )
        is EstadoActualizacion.Lista -> AlertDialog(
            onDismissRequest = { },
            containerColor = Blanco,
            title = { Text("Lista para instalar", fontWeight = FontWeight.ExtraBold) },
            text = { Text("La versión ${e.v.nombre} se descargó y su huella SHA-256 es correcta. Toque Instalar y confirme en la ventana de Android.") },
            confirmButton = { TextButton(onClick = { vm.instalarActualizacion() }) { Text("Instalar", fontWeight = FontWeight.Bold, color = VerdeOscuro) } },
            dismissButton = { TextButton(onClick = { vm.omitirActualizacion() }) { Text("Más tarde") } }
        )
        else -> {}
    }
}
