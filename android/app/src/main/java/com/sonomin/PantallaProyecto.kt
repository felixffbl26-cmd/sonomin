package com.sonomin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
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
fun PantallaProyecto(vm: MainViewModel, irAMedir: () -> Unit) {
    val proyectos by vm.proyectos.collectAsStateWithLifecycle()
    val ms by vm.mediciones.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    var nuevo by remember { mutableStateOf(false) }
    var editar by remember { mutableStateOf<Proyecto?>(null) }
    var borrar by remember { mutableStateOf<Proyecto?>(null) }
    val fecha = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }
    val activo = proyectos.firstOrNull { it.id == a.proyectoActivo }

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            EncabezadoPantalla("PROYECTOS", "Cada campaña de monitoreo guarda sus datos por separado")
        }
        item {
            if (activo == null) {
                Tarjeta(fondo = AmbarSuave, borde = AmbarSuave) {
                    Text("Empiece creando un proyecto", fontWeight = FontWeight.Bold)
                    Text("Por ejemplo: \"Monitoreo de ruido EMICOH – setiembre 2026\". Todas las mediciones quedarán dentro de él.",
                        fontSize = 13.sp, color = TextoSecundario)
                    Spacer(Modifier.height(10.dp))
                    BotonPrincipal("CREAR PROYECTO", Icons.Filled.Add, Modifier.fillMaxWidth()) { nuevo = true }
                }
            } else {
                val propias = ms.filter { it.proyectoId == activo.id }
                Tarjeta(fondo = VerdeSuave, borde = VerdeSuave) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconoCirculo(Icons.Filled.CheckCircle, VerdeOscuro, Blanco)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("PROYECTO ACTIVO", fontSize = 11.sp, color = VerdeOscuro, fontWeight = FontWeight.Bold)
                            Text(activo.nombre, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                            Text("${activo.unidadMinera.ifBlank { "unidad s/e" }} · ${activo.concesion.ifBlank { "concesión s/e" }}",
                                fontSize = 12.sp, color = TextoSecundario)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text("Mediciones", fontSize = 12.sp, color = TextoSecundario)
                            Text("${propias.size}", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Mono)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Leq del proyecto", fontSize = 12.sp, color = TextoSecundario)
                            Text(if (propias.isEmpty()) "--" else "${Niveles.leq(propias.map { it.leq }).f1()} dB(A)",
                                fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Mono,
                                color = if (propias.isEmpty()) TextoPrincipal else colorNivel(Niveles.leq(propias.map { it.leq })))
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Fotos", fontSize = 12.sp, color = TextoSecundario)
                            Text("${propias.sumOf { it.fotosLista().size }}", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Mono)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    BotonPrincipal("IR A MEDIR", Icons.Filled.Mic, Modifier.fillMaxWidth(), onClick = irAMedir)
                    Spacer(Modifier.height(6.dp))
                    BotonSecundario("Editar datos del proyecto", null, Modifier.fillMaxWidth()) { editar = activo }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TituloSeccion("Todos los proyectos (${proyectos.size})", Modifier.weight(1f))
                BotonSecundario("Nuevo", Icons.Filled.Add) { nuevo = true }
            }
        }
        items(proyectos, key = { it.id }) { p ->
            val n = ms.count { it.proyectoId == p.id }
            Tarjeta(
                relleno = 12.dp,
                fondo = if (p.id == a.proyectoActivo) VerdeSuave else Blanco,
                modifier = Modifier.clickable { vm.activarProyecto(p) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconoCirculo(Icons.Filled.Folder,
                        if (p.id == a.proyectoActivo) VerdeOscuro else Azul,
                        if (p.id == a.proyectoActivo) Blanco else AzulSuave)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.nombre, fontWeight = FontWeight.Bold)
                        Text("${fecha.format(Date(p.creadoMs))} · $n mediciones · ${ZonaEca.de(p.zonaEca).etiqueta}",
                            fontSize = 12.sp, color = TextoSecundario)
                        if (p.responsable.isNotBlank()) Text(p.responsable, fontSize = 12.sp, color = TextoSecundario)
                    }
                    if (p.id == a.proyectoActivo) Insignia("ACTIVO", VerdeOscuro, Blanco)
                    IconButton(onClick = { borrar = p }) { Icon(Icons.Filled.Delete, "Eliminar", tint = TextoSecundario) }
                }
            }
        }
        if (proyectos.isEmpty()) item { Tarjeta { Text("Todavía no hay proyectos.", color = TextoSecundario) } }
    }

    if (nuevo || editar != null) {
        DialogoProyecto(editar, a,
            onGuardar = { p ->
                if (editar == null) vm.crearProyecto(p) else vm.actualizarProyecto(p)
                nuevo = false; editar = null
            },
            onCerrar = { nuevo = false; editar = null },
            onError = { vm.avisar(it) })
    }
    borrar?.let { p ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text("Eliminar proyecto") },
            text = { Text("Se eliminará \"${p.nombre}\". Solo se puede eliminar si no tiene mediciones.") },
            confirmButton = { TextButton(onClick = { vm.eliminarProyecto(p); borrar = null }) { Text("Eliminar", color = Rojo) } },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun DialogoProyecto(p: Proyecto?, a: Ajustes, onGuardar: (Proyecto) -> Unit, onCerrar: () -> Unit, onError: (String) -> Unit) {
    var nombre by remember { mutableStateOf(p?.nombre ?: "") }
    var unidad by remember { mutableStateOf(p?.unidadMinera ?: a.empresa) }
    var concesion by remember { mutableStateOf(p?.concesion ?: a.concesion) }
    var responsable by remember { mutableStateOf(p?.responsable ?: a.evaluador) }
    var zona by remember { mutableStateOf(p?.zonaEca ?: a.zonaEcaDefecto) }
    var notas by remember { mutableStateOf(p?.notas ?: "") }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (p == null) "Nuevo proyecto" else "Editar proyecto") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Campo(nombre, { nombre = it }, "Nombre del proyecto")
                Campo(unidad, { unidad = it }, "Empresa / unidad minera")
                Campo(concesion, { concesion = it }, "Concesión o área")
                Campo(responsable, { responsable = it }, "Responsable")
                Text("Zona para el ECA de ruido", fontSize = 12.sp, color = TextoSecundario)
                Chips(ZonaEca.values().toList(), ZonaEca.de(zona), { it.etiqueta }) { zona = it.name }
                Campo(notas, { notas = it }, "Notas", lineas = 2)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (nombre.isBlank()) onError("Escriba el nombre del proyecto.")
                else onGuardar(
                    Proyecto(
                        id = p?.id ?: 0, nombre = nombre.trim(), unidadMinera = unidad.trim(), concesion = concesion.trim(),
                        responsable = responsable.trim(), zonaEca = zona, notas = notas.trim(),
                        creadoMs = p?.creadoMs ?: System.currentTimeMillis()
                    )
                )
            }) { Text("Guardar", fontWeight = FontWeight.Bold, color = VerdeOscuro) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}
