package com.sonomin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PantallaRegistros(vm: MainViewModel) {
    val todas by vm.mediciones.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val proyectos by vm.proyectos.collectAsStateWithLifecycle()
    var soloProyecto by remember { mutableStateOf(true) }
    val proyecto = proyectos.firstOrNull { it.id == a.proyectoActivo }
    val ms = if (soloProyecto && proyecto != null) todas.filter { it.proyectoId == proyecto.id } else todas
    var filtro by remember { mutableStateOf("TODOS") }
    var detalle by remember { mutableStateOf<Medicion?>(null) }
    var borrar by remember { mutableStateOf<Medicion?>(null) }
    val formato = remember { SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.US) }

    val lista = ms.filter {
        when (filtro) {
            "TODOS" -> true
            "EXCEDE" -> it.leq >= Norma.LIMITE_OCUPACIONAL
            else -> it.ambito == filtro
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            EncabezadoPantalla("REGISTRO DE MEDICIONES", "${ms.size} mediciones · ${ms.count { it.enviado }} enviadas · ${ms.sumOf { it.fotosLista().size }} fotos")
            Spacer(Modifier.height(8.dp))
            if (proyecto != null) {
                Chips(listOf(true, false), soloProyecto,
                    { if (it) "Solo ${proyecto.nombre.take(16)}" else "Todos los proyectos" }) { soloProyecto = it }
                Spacer(Modifier.height(8.dp))
            }
            Chips(listOf("TODOS", "SUPERFICIE", "INTERIOR", "EXCEDE"), filtro, {
                when (it) { "TODOS" -> "Todas"; "SUPERFICIE" -> "Superficie"; "INTERIOR" -> "Interior"; else -> "≥ 85 dB(A)" }
            }) { filtro = it }
        }
        if (lista.isEmpty()) item { Tarjeta { Text("No hay mediciones con este filtro.", color = TextoSecundario) } }
        items(lista, key = { it.id }) { m ->
            Tarjeta(relleno = 12.dp, modifier = Modifier.clickable { detalle = m }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.punto, fontWeight = FontWeight.Bold)
                        Text("${formato.format(Date(m.inicioMs))} · ${if (m.ambito == "INTERIOR") "Interior" else "Superficie"} · ${ModoMedicion.de(m.modo).etiqueta}",
                            fontSize = 12.sp, color = TextoSecundario)
                        Text(m.fuenteRuido.ifBlank { "Fuente sin especificar" }, fontSize = 12.sp, color = TextoSecundario)
                        if (m.este != null && m.norte != null)
                            Text("E ${m.este.f0()}  N ${m.norte.f0()}  Z ${m.cota?.f0() ?: "-"}", fontSize = 11.sp, fontFamily = Mono)
                        Row {
                            if (!m.calibrado) { Insignia("sin calibrar", Ambar, AmbarSuave); Spacer(Modifier.width(6.dp)) }
                            if (m.saturacionPct > 1) { Insignia("saturación", Rojo, RojoSuave); Spacer(Modifier.width(6.dp)) }
                            if (m.fotosLista().isNotEmpty()) { Insignia("${m.fotosLista().size} foto", Azul, AzulSuave); Spacer(Modifier.width(6.dp)) }
                            if (!m.enviado) Insignia("por enviar", Ambar, AmbarSuave)
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(m.leq.f1(), fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = colorNivel(m.leq), fontFamily = Mono)
                        Text("dB(A) · ${m.duracionS.f0()} s", fontSize = 11.sp, color = TextoSecundario)
                        IconButton(onClick = { borrar = m }) { Icon(Icons.Filled.Delete, "Eliminar", tint = TextoSecundario) }
                    }
                }
            }
        }
    }

    detalle?.let { m ->
        AlertDialog(
            onDismissRequest = { detalle = null },
            title = { Text("Detalle de medición") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { DetalleMedicion(m) } },
            confirmButton = { TextButton(onClick = { detalle = null }) { Text("Cerrar", color = VerdeOscuro) } }
        )
    }
    borrar?.let { m ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text("Eliminar medición") },
            text = { Text("Se eliminará la medición de \"${m.punto}\" (${m.leq.f1()} dB(A)). Esta acción no se puede deshacer.") },
            confirmButton = { TextButton(onClick = { vm.eliminar(m); borrar = null }) { Text("Eliminar", color = Rojo) } },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text("Cancelar") } }
        )
    }
}
