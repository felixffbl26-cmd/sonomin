package com.sonomin

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

@Composable
fun PantallaPuntos(vm: MainViewModel) {
    val puntos by vm.puntos.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var filtro by remember { mutableStateOf("TODOS") }
    var editando by remember { mutableStateOf<PuntoControl?>(null) }
    var nuevo by remember { mutableStateOf(false) }
    var borrar by remember { mutableStateOf<PuntoControl?>(null) }

    val importar = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) alcance.launch {
            val texto = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }
            vm.importarPuntos(texto.removePrefix("﻿"))
        }
    }

    val lista = puntos.filter { filtro == "TODOS" || it.ambito == filtro }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                EncabezadoPantalla("PUNTOS DE CONTROL", "Coordenadas de topografía para medir en interior mina")
                Spacer(Modifier.height(6.dp))
                Tarjeta(fondo = AzulSuave, borde = AzulSuave) {
                    Text("En socavón no hay GPS: registre aquí las estaciones topográficas (Este, Norte, Cota) y elíjalas al medir.",
                        fontSize = 13.sp, color = Azul)
                    Spacer(Modifier.height(4.dp))
                    Text("CSV: nombre,labor,ambito,este,norte,cota,zona_eca,descripcion", fontSize = 11.sp, fontFamily = Mono, color = TextoSecundario)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonSecundario("Importar CSV", Icons.Filled.FileUpload, Modifier.weight(1f)) {
                        importar.launch(arrayOf("text/*", "text/csv", "text/comma-separated-values", "application/octet-stream"))
                    }
                    BotonSecundario("Exportar", Icons.Filled.Share, Modifier.weight(1f), habilitado = puntos.isNotEmpty()) {
                        alcance.launch {
                            val arch = withContext(Dispatchers.IO) {
                                Exportador.guardar(ctx, Exportador.nombreArchivo("SONOMIN_puntos", "csv"), "text/csv",
                                    ("﻿" + Exportador.csvPuntos(puntos)).toByteArray(Charsets.UTF_8))
                            }
                            vm.avisar("Guardado en ${arch.ubicacion}")
                            Exportador.compartir(ctx, arch)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Chips(listOf("TODOS", "INTERIOR", "SUPERFICIE"), filtro,
                    { when (it) { "TODOS" -> "Todos (${puntos.size})"; "INTERIOR" -> "Interior"; else -> "Superficie" } }) { filtro = it }
            }
            if (lista.isEmpty()) item {
                Tarjeta { Text("Sin puntos registrados.", color = TextoSecundario) }
            }
            items(lista, key = { it.id }) { p ->
                Tarjeta(relleno = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconoCirculo(if (p.ambito == "INTERIOR") Icons.Filled.Terrain else Icons.Filled.Landscape,
                            if (p.ambito == "INTERIOR") Azul else VerdeOscuro, if (p.ambito == "INTERIOR") AzulSuave else VerdeSuave)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.nombre, fontWeight = FontWeight.Bold)
                            Text("${p.labor.ifBlank { "—" }} · ${ZonaEca.de(p.zonaEca).etiqueta}", fontSize = 12.sp, color = TextoSecundario)
                            Text("E ${p.este.f2()}  N ${p.norte.f2()}  Z ${p.cota.f1()}", fontSize = 12.sp, fontFamily = Mono)
                        }
                        TextButton(onClick = { editando = p }) { Text("Editar", color = VerdeOscuro) }
                        IconButton(onClick = { borrar = p }) { Icon(Icons.Filled.Delete, "Eliminar", tint = Rojo) }
                    }
                }
            }
        }
        FloatingActionButton(
            onClick = { nuevo = true }, containerColor = Verde, contentColor = Blanco,
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
        ) { Icon(Icons.Filled.Add, "Nuevo punto") }
    }

    if (nuevo || editando != null) {
        DialogoPunto(editando, a.zonaEcaDefecto, onGuardar = { vm.guardarPunto(it); nuevo = false; editando = null },
            onCerrar = { nuevo = false; editando = null }, onError = { vm.avisar(it) })
    }
    borrar?.let { p ->
        AlertDialog(
            onDismissRequest = { borrar = null },
            title = { Text("Eliminar punto") },
            text = { Text("¿Eliminar \"${p.nombre}\"? Las mediciones ya registradas conservan sus coordenadas.") },
            confirmButton = { TextButton(onClick = { vm.eliminarPunto(p); borrar = null }) { Text("Eliminar", color = Rojo) } },
            dismissButton = { TextButton(onClick = { borrar = null }) { Text("Cancelar") } }
        )
    }
}

@Composable
fun DialogoPunto(p: PuntoControl?, zonaDefecto: String, onGuardar: (PuntoControl) -> Unit, onCerrar: () -> Unit, onError: (String) -> Unit) {
    var nombre by remember { mutableStateOf(p?.nombre ?: "") }
    var labor by remember { mutableStateOf(p?.labor ?: "") }
    var ambito by remember { mutableStateOf(p?.ambito ?: "INTERIOR") }
    var este by remember { mutableStateOf(p?.este?.f3() ?: "") }
    var norte by remember { mutableStateOf(p?.norte?.f3() ?: "") }
    var cota by remember { mutableStateOf(p?.cota?.f2() ?: "") }
    var zona by remember { mutableStateOf(p?.zonaEca ?: zonaDefecto) }
    var desc by remember { mutableStateOf(p?.descripcion ?: "") }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(if (p == null) "Nuevo punto de control" else "Editar punto") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Campo(nombre, { nombre = it }, "Nombre (ej. EST-12 Nv. 4480)")
                Campo(labor, { labor = it }, "Labor / nivel")
                Chips(listOf("INTERIOR", "SUPERFICIE"), ambito, { if (it == "INTERIOR") "Interior" else "Superficie" }) { ambito = it }
                Campo(este, { este = it }, "Este (m)", numerico = true)
                Campo(norte, { norte = it }, "Norte (m)", numerico = true)
                Campo(cota, { cota = it }, "Cota (msnm)", numerico = true)
                Text("Zona ECA", fontSize = 12.sp, color = TextoSecundario)
                Chips(ZonaEca.values().toList(), ZonaEca.de(zona), { it.etiqueta }) { zona = it.name }
                Campo(desc, { desc = it }, "Descripción")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val e = este.aDouble(); val n = norte.aDouble(); val c = cota.aDouble()
                when {
                    nombre.isBlank() -> onError("Indique el nombre.")
                    e == null || n == null || c == null -> onError("Este, Norte y Cota deben ser números.")
                    e < 100000 || e > 900000 || n < 0 || n > 10000000 -> onError("Coordenadas fuera del rango UTM.")
                    else -> onGuardar(PuntoControl(id = p?.id ?: 0, nombre = nombre.trim(), labor = labor.trim(), ambito = ambito,
                        este = e, norte = n, cota = c, zonaEca = zona, descripcion = desc.trim()))
                }
            }) { Text("Guardar", fontWeight = FontWeight.Bold, color = VerdeOscuro) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}
