@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonomin

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val FUENTES_RUIDO = listOf(
    "Compresora", "Perforadora jackleg / stoper", "Jumbo de perforación", "Scooptram / LHD",
    "Ventilador principal", "Ventilador auxiliar", "Grupo electrógeno", "Winche de izaje / arrastre",
    "Locomotora", "Volquete / camión", "Chancadora", "Molino", "Planta de beneficio",
    "Taller de mantenimiento", "Tránsito vehicular", "Voladura (posterior)", "Ruido de fondo (sin fuente dominante)"
)

val DURACIONES = listOf(15, 30, 60, 300, 600, 900)
fun etiquetaDuracion(s: Int) = if (s < 60) "$s s" else "${s / 60} min"

@Composable
fun PantallaMedir(
    vm: MainViewModel, permisoMic: Boolean, permisoGps: Boolean, permisoCamara: Boolean,
    pedirPermisos: () -> Unit, irAProyecto: () -> Unit, irAPuntos: () -> Unit
) {
    val nivel by vm.nivelVivo.collectAsStateWithLifecycle()
    val maximo by vm.maxVivo.collectAsStateWithLifecycle()
    val saturado by vm.saturadoVivo.collectAsStateWithLifecycle()
    val sesion by vm.sesion.collectAsStateWithLifecycle()
    val ultima by vm.ultima.collectAsStateWithLifecycle()
    val f by vm.formulario.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val gps by vm.gps.estado.collectAsStateWithLifecycle()
    val puntos by vm.puntos.collectAsStateWithLifecycle()
    val servidor by vm.servidor.collectAsStateWithLifecycle()
    val cuenta by vm.cuenta.collectAsStateWithLifecycle()
    val errorMic by vm.sonometro.error.collectAsStateWithLifecycle()
    val duenio = LocalLifecycleOwner.current
    var avanzado by remember { mutableStateOf(false) }
    var dialogoPunto by remember { mutableStateOf(false) }
    var visorAmpliado by remember { mutableStateOf(false) }
    val proyecto = vm.proyectoActivo

    DisposableEffect(permisoMic) {
        if (permisoMic) vm.usarMicrofono("medir", true)
        onDispose { vm.usarMicrofono("medir", false) }
    }
    DisposableEffect(permisoCamara, a.tomarFotos) {
        if (permisoCamara && a.tomarFotos) vm.camara.iniciar(duenio)
        onDispose { vm.camara.detener() }
    }
    // Nombre de punto automatico: P-01, P-02, ... El usuario solo pulsa MEDIR.
    LaunchedEffect(a.proyectoActivo, sesion.activa) {
        if (!sesion.activa && f.punto.isBlank() && a.proyectoActivo != 0L) {
            vm.editar { it.copy(punto = vm.siguientePunto()) }
        }
    }

    val modo = ModoMedicion.de(a.modo)

    if (visorAmpliado) {
        Dialog(onDismissRequest = { visorAmpliado = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxWidth(0.94f).aspectRatio(3f / 4f).clip(RoundedCornerShape(18.dp))
                    .background(Color.Black).clickable { visorAmpliado = false }
            ) {
                VisorCamara(vm.camara, Modifier.fillMaxSize())
                Text("Toque para cerrar", color = Blanco, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp))
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ---------------------------------------------------- 1. proyecto y punto
        Tarjeta(relleno = 12.dp, fondo = if (proyecto == null) AmbarSuave else Blanco,
            borde = if (proyecto == null) AmbarSuave else Borde) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PROYECTO", fontSize = 10.sp, color = TextoSecundario, fontWeight = FontWeight.Bold)
                    Text(proyecto?.nombre ?: "Sin proyecto: toque para crear uno",
                        fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        color = if (proyecto == null) Ambar else TextoPrincipal)
                }
                TextButton(onClick = irAProyecto) { Text("Cambiar", color = VerdeOscuro, fontWeight = FontWeight.Bold) }
                if (permisoCamara && a.tomarFotos) {
                    // visor de la cámara (1,5 veces más grande); al tocarlo se amplía
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.size(63.dp, 84.dp).clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Borde, RoundedCornerShape(10.dp)).background(Color.Black)
                            .clickable { visorAmpliado = true }
                    ) { VisorCamara(vm.camara, Modifier.fillMaxSize()) }
                }
            }
            if (proyecto != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Place, null, tint = VerdeOscuro, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Punto: ", fontSize = 13.sp, color = TextoSecundario)
                    Text(f.punto.ifBlank { "—" }, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { avanzado = true }) { Icon(Icons.Filled.Edit, "Editar punto", tint = TextoSecundario) }
                }
            }
        }

        // ---------------------------------------------------- 2. medidor
        Tarjeta {
            Medidor(nivel, maximo)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Máximo", fontSize = 12.sp, color = TextoSecundario)
                    Text("${maximo?.f1() ?: "--"} dB(A)", fontWeight = FontWeight.Bold, fontFamily = Mono)
                }
                IconButton(onClick = { vm.reiniciarMaximo() }) { Icon(Icons.Filled.Refresh, "Reiniciar", tint = VerdeOscuro) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Micrófono", fontSize = 12.sp, color = TextoSecundario)
                    Text(vm.sonometro.fuenteDescripcion, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        // ---------------------------------------------------- 3. estado en una fila
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Semaforito(if (permisoMic) Icons.Filled.Mic else Icons.Filled.MicOff, "Micrófono", permisoMic, Modifier.weight(1f))
            Semaforito(if (gps.conSenal) Icons.Filled.GpsFixed else Icons.Filled.GpsNotFixed,
                if (gps.conSenal) "GPS ±${gps.precisionM?.f0() ?: "?"} m" else "Sin GPS", gps.conSenal, Modifier.weight(1f))
            Semaforito(Icons.Filled.CameraAlt, if (a.tomarFotos) "Foto" else "Sin foto", permisoCamara && a.tomarFotos, Modifier.weight(1f))
            Semaforito(if (servidor.enLinea) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                if (cuenta.tipo == EstadoCuentaTipo.SIN_SESION || cuenta.tipo == EstadoCuentaTipo.OMITIDA) "Sin sesión" else if (servidor.enLinea) "En línea" else "${servidor.pendientes} en cola",
                servidor.enLinea, Modifier.weight(1f))
        }
        if (!a.calibrado) Insignia("SIN CALIBRAR · valores referenciales", Ambar, AmbarSuave)
        if (saturado) Insignia("SATURACIÓN DEL MICRÓFONO", Rojo, RojoSuave)
        if (!permisoMic || !permisoGps) {
            Tarjeta(fondo = AmbarSuave, borde = AmbarSuave) {
                Text("Faltan permisos", fontWeight = FontWeight.Bold)
                Text("La app necesita micrófono, ubicación y cámara.", fontSize = 13.sp, color = TextoSecundario)
                Spacer(Modifier.height(8.dp))
                BotonSecundario("Conceder permisos", Icons.Filled.Mic, onClick = pedirPermisos)
            }
        }
        errorMic?.let { Tarjeta(fondo = RojoSuave, borde = RojoSuave) { Text(it, color = Rojo, fontWeight = FontWeight.Bold) } }

        // ---------------------------------------------------- 4. modo
        if (!sesion.activa) {
            TituloSeccion("¿Cómo va a medir?")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModoMedicion.values().forEach { m ->
                    TarjetaModo(m, m == modo) { vm.fijarModo(m) }
                }
            }
            Text(
                when (modo) {
                    ModoMedicion.PUNTUAL -> "Se guardará una medición de ${etiquetaDuracion(a.duracionS)}."
                    ModoMedicion.RECORRIDO -> "Camine con el celular: se guardará un tramo cada ${a.intervaloTramoS} s con su coordenada."
                    ModoMedicion.JORNADA -> "Medición larga: se guarda un bloque cada ${MainViewModel.BLOQUE_JORNADA_MIN} min y se acumula la dosis."
                    ModoMedicion.CONTINUO -> "Medirá ${etiquetaDuracion(a.duracionS)} cada ${a.intervaloMonitoreoMin} min en el mismo punto."
                },
                fontSize = 12.sp, color = TextoSecundario
            )
        }

        // ---------------------------------------------------- 5. boton grande / sesion
        if (sesion.activa) {
            Tarjeta(fondo = VerdeSuave, borde = VerdeSuave) {
                Text("${sesion.modo.etiqueta} en curso · ${f.punto}", fontWeight = FontWeight.Bold, color = VerdeOscuro)
                Spacer(Modifier.height(8.dp))
                if (sesion.enPausa) {
                    Text("Siguiente medición en ${sesion.segundosParaSiguiente / 60} min ${sesion.segundosParaSiguiente % 60} s",
                        fontFamily = Mono, fontWeight = FontWeight.Bold)
                } else {
                    LinearProgressIndicator(progress = { sesion.progreso }, modifier = Modifier.fillMaxWidth().height(10.dp),
                        color = Verde, trackColor = Blanco)
                    Spacer(Modifier.height(8.dp))
                    FilaDato("Tiempo del tramo", "${sesion.transcurridoS.f0()} / ${sesion.objetivoS.f0()} s", mono = true)
                    FilaDato("Leq parcial", "${sesion.leqParcial.f1()} dB(A)", colorNivel(sesion.leqParcial), mono = true)
                    FilaDato("Lmax", "${sesion.lmaxParcial.f1()} dB(A)", mono = true)
                }
                if (sesion.modo != ModoMedicion.PUNTUAL) {
                    FilaDato("Mediciones guardadas", sesion.tramos.toString(), mono = true)
                    FilaDato("Fotos tomadas", sesion.fotos.toString(), mono = true)
                }
                if (sesion.modo == ModoMedicion.RECORRIDO)
                    FilaDato("Distancia recorrida", "${sesion.distanciaM.f0()} m", mono = true)
                if (sesion.modo == ModoMedicion.JORNADA) {
                    FilaDato("Tiempo total", "${((System.currentTimeMillis() - sesion.inicioMs) / 60000.0).f0()} min", mono = true)
                    FilaDato("Dosis acumulada", "${sesion.dosisPct.f0()} %", if (sesion.dosisPct >= 100) Rojo else VerdeOscuro, mono = true)
                    if (sesion.dosisPct > 0)
                        FilaDato("Nivel equivalente 8 h", "${Norma.twa8h(sesion.dosisPct).f1()} dB(A)", mono = true)
                }
                Spacer(Modifier.height(10.dp))
                BotonPrincipal("DETENER", Icons.Filled.Stop, Modifier.fillMaxWidth(), color = Rojo) { vm.detenerSesion() }
            }
        } else {
            val motivo = vm.impedimento()
            BotonGrande(
                texto = when (modo) {
                    ModoMedicion.PUNTUAL -> "MEDIR ${etiquetaDuracion(a.duracionS)}"
                    ModoMedicion.RECORRIDO -> "INICIAR RECORRIDO"
                    ModoMedicion.JORNADA -> "INICIAR JORNADA"
                    ModoMedicion.CONTINUO -> "INICIAR MONITOREO"
                },
                habilitado = permisoMic && motivo == null
            ) { vm.iniciarSesion() }
            if (motivo != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = Ambar, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(motivo, fontSize = 12.sp, color = Ambar)
                }
                if (motivo.contains("proyecto")) BotonSecundario("Crear proyecto", null, Modifier.fillMaxWidth(), onClick = irAProyecto)
            }
        }

        // ---------------------------------------------------- 5b. segundo plano
        Tarjeta(relleno = 12.dp) {
            Text("Segundo plano", fontWeight = FontWeight.SemiBold, color = TextoSecundario)
            Spacer(Modifier.height(6.dp))
            Interruptor("Seguir midiendo con la pantalla apagada o la app minimizada", a.segundoPlano) { vm.fijarSegundoPlano(it) }
            Interruptor("Compartir mi ubicación con el tablero aunque no esté midiendo", a.compartirUbicacion) { vm.fijarCompartirUbicacion(it) }
            Spacer(Modifier.height(8.dp))
            Text("¿Cómo lleva el celular?", fontSize = 12.sp, color = TextoSecundario)
            Spacer(Modifier.height(4.dp))
            Chips(listOf("FIJO", "CUERPO"), a.posicionCelular, { if (it == "FIJO") "Fijo en un punto" else "En el bolsillo o el cuerpo" }) { vm.fijarPosicionCelular(it) }
            Spacer(Modifier.height(6.dp))
            if (a.posicionCelular == "CUERPO") {
                Text("Con el micrófono tapado el nivel sale más bajo que el real. Cada medición queda marcada como \"en el cuerpo\" para no confundirla con una medición de punto.",
                    fontSize = 12.sp, color = Ambar)
            } else {
                Text("Con el celular fijo y el micrófono libre el dato es más confiable.", fontSize = 12.sp, color = TextoSecundario)
            }
            if (a.segundoPlano || a.compartirUbicacion) {
                Spacer(Modifier.height(6.dp))
                Text("Aparecerá un aviso fijo mientras SONOMIN trabaja en segundo plano. Si su celular cierra la app (Xiaomi, Huawei, Oppo, Samsung), quite el ahorro de batería para SONOMIN.",
                    fontSize = 12.sp, color = TextoSecundario)
                Spacer(Modifier.height(6.dp))
                val contexto = androidx.compose.ui.platform.LocalContext.current
                BotonSecundario("Ajustes de batería", null, Modifier.fillMaxWidth()) {
                    try {
                        contexto.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {
                        vm.avisar("Abra Ajustes › Batería y quite la restricción de SONOMIN.")
                    }
                }
            }
            if (!servidor.enLinea && a.compartirUbicacion) {
                Spacer(Modifier.height(6.dp))
                Text("Sin conexión con la nube: la ubicación se compartirá cuando vuelva la señal.", fontSize = 12.sp, color = Ambar)
            }
        }
        Spacer(Modifier.height(8.dp))

        // ---------------------------------------------------- 6. opciones
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { avanzado = !avanzado }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Tune, null, tint = TextoSecundario, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Opciones de la medición", fontWeight = FontWeight.SemiBold, color = TextoSecundario, modifier = Modifier.weight(1f))
            Icon(if (avanzado) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = TextoSecundario)
        }
        AnimatedVisibility(avanzado) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Campo(f.punto, { v -> vm.editar { it.copy(punto = v) } }, "Nombre del punto", icono = Icons.Filled.Place)
                Campo(f.labor, { v -> vm.editar { it.copy(labor = v) } }, "Labor / área", icono = Icons.Filled.Construction)
                CampoSugerencias(f.fuente, { v -> vm.editar { it.copy(fuente = v) } }, "Fuente de ruido dominante", FUENTES_RUIDO, Icons.Filled.Warning)

                TituloSeccion("Ámbito")
                Chips(listOf("SUPERFICIE", "INTERIOR"), f.ambito, { if (it == "INTERIOR") "Interior mina" else "Superficie" }) { amb ->
                    vm.editar { it.copy(ambito = amb, origen = if (amb == "INTERIOR" && it.origen == OrigenPosicion.GPS) OrigenPosicion.PUNTO else it.origen) }
                }

                TituloSeccion("Duración de cada medición")
                Chips(DURACIONES, a.duracionS, { etiquetaDuracion(it) }) { vm.fijarDuracion(it) }

                if (modo == ModoMedicion.RECORRIDO) {
                    TituloSeccion("Un tramo cada")
                    Chips(listOf(10, 20, 30, 60), a.intervaloTramoS, { "$it s" }) { vm.guardarAjustes(a.copy(intervaloTramoS = it)) }
                }
                if (modo == ModoMedicion.CONTINUO) {
                    TituloSeccion("Repetir cada")
                    Chips(listOf(5, 10, 15, 30, 60), a.intervaloMonitoreoMin, { "$it min" }) { vm.guardarAjustes(a.copy(intervaloMonitoreoMin = it)) }
                }

                TituloSeccion("Posición")
                Tarjeta(relleno = 12.dp) {
                    Chips(OrigenPosicion.values().toList(), f.origen, { it.etiqueta }) { o -> vm.editar { it.copy(origen = o) } }
                    Spacer(Modifier.height(8.dp))
                    when (f.origen) {
                        OrigenPosicion.GPS -> if (gps.conSenal) {
                            FilaDato("Este", "${gps.utm?.este?.f2() ?: "-"} m", mono = true)
                            FilaDato("Norte", "${gps.utm?.norte?.f2() ?: "-"} m", mono = true)
                            FilaDato("Cota", "${gps.cota.f1()} m (${gps.tipoCota})", mono = true)
                            FilaDato("Zona", gps.utm?.etiquetaZona ?: "-", mono = true)
                            FilaDato("Hora GPS", SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(gps.tiempoMs)), mono = true)
                            Spacer(Modifier.height(6.dp))
                            BotonSecundario("Guardar como punto de control", Icons.Filled.AddLocationAlt, Modifier.fillMaxWidth()) { dialogoPunto = true }
                        } else {
                            Text("Buscando satélites. Bajo tierra no hay GPS: use un punto de control.", fontSize = 13.sp, color = Ambar)
                        }
                        OrigenPosicion.PUNTO -> if (puntos.isEmpty()) {
                            Text("No hay puntos de control registrados.", fontSize = 13.sp, color = TextoSecundario)
                            BotonSecundario("Ir a Puntos de control", Icons.Filled.Place, Modifier.fillMaxWidth(), onClick = irAPuntos)
                        } else {
                            SelectorPunto(puntos, puntos.firstOrNull { it.id == f.puntoId }) { vm.seleccionarPunto(it) }
                        }
                        OrigenPosicion.MANUAL -> {
                            Campo(f.esteManual, { v -> vm.editar { it.copy(esteManual = v) } }, "Este (m)", numerico = true)
                            Spacer(Modifier.height(6.dp))
                            Campo(f.norteManual, { v -> vm.editar { it.copy(norteManual = v) } }, "Norte (m)", numerico = true)
                            Spacer(Modifier.height(6.dp))
                            Campo(f.cotaManual, { v -> vm.editar { it.copy(cotaManual = v) } }, "Cota (msnm)", numerico = true)
                        }
                    }
                }

                Campo(f.horasExposicion, { v -> vm.editar { it.copy(horasExposicion = v) } },
                    "Horas de exposición del trabajador en este punto", numerico = true, icono = Icons.Filled.Schedule)
                Text("Zona para el ECA de ruido (D.S. 085-2003-PCM)", fontSize = 12.sp, color = TextoSecundario)
                Chips(ZonaEca.values().toList(), ZonaEca.de(f.zonaEca), { it.etiqueta }) { z -> vm.editar { it.copy(zonaEca = z.name) } }
                Campo(f.observacion, { v -> vm.editar { it.copy(observacion = v) } }, "Observación", icono = Icons.Filled.Notes, lineas = 2)

                Interruptor("Tomar foto de evidencia en cada medición", a.tomarFotos) { vm.guardarAjustes(a.copy(tomarFotos = it)) }
                Interruptor("Enviar al servidor en tiempo real", a.envioAutomatico) { vm.guardarAjustes(a.copy(envioAutomatico = it)) }
                Spacer(Modifier.height(20.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
    }

    if (dialogoPunto) DialogoPuntoDesdeGps(vm, gps, f) { dialogoPunto = false }
    ultima?.let { m ->
        if (!sesion.activa) DialogoResultado(m) { vm.cerrarResultado() }
    }
}

// ------------------------------------------------------------------ piezas

@Composable
private fun BotonGrande(texto: String, habilitado: Boolean, onClick: () -> Unit) {
    BotonPrincipal(texto, Icons.Filled.PlayArrow, Modifier.fillMaxWidth().height(72.dp), habilitado = habilitado, onClick = onClick)
}

@Composable
private fun Semaforito(icono: ImageVector, texto: String, ok: Boolean, modifier: Modifier = Modifier) {
    val color = if (ok) VerdeOscuro else Ambar
    val fondo = if (ok) VerdeSuave else AmbarSuave
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(fondo).padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icono, null, tint = color, modifier = Modifier.size(18.dp))
        Text(texto, fontSize = 10.sp, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun TarjetaModo(m: ModoMedicion, seleccionado: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (seleccionado) VerdeSuave else Blanco)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(22.dp).clip(RoundedCornerShape(11.dp))
                .background(if (seleccionado) Verde else Fondo),
            contentAlignment = Alignment.Center
        ) { if (seleccionado) Icon(Icons.Filled.Check, null, tint = Blanco, modifier = Modifier.size(15.dp)) }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(m.etiqueta, fontWeight = FontWeight.Bold, color = if (seleccionado) VerdeOscuro else TextoPrincipal)
            Text(m.descripcion, fontSize = 12.sp, color = TextoSecundario)
        }
    }
}

@Composable
fun Interruptor(texto: String, valor: Boolean, onCambio: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = valor, onCheckedChange = onCambio,
            colors = SwitchDefaults.colors(checkedThumbColor = Blanco, checkedTrackColor = Verde))
    }
}

@Composable
fun SelectorPunto(puntos: List<PuntoControl>, actual: PuntoControl?, onSeleccion: (PuntoControl) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = abierto, onExpandedChange = { abierto = it }) {
        OutlinedTextField(
            value = actual?.let { "${it.nombre} · ${it.labor}" } ?: "Seleccione un punto de control",
            onValueChange = {}, readOnly = true, label = { Text("Punto de control") },
            modifier = Modifier.menuAnchor().fillMaxWidth(),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = abierto) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Verde, unfocusedBorderColor = Borde)
        )
        ExposedDropdownMenu(expanded = abierto, onDismissRequest = { abierto = false }) {
            puntos.forEach { p ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(p.nombre, fontWeight = FontWeight.Bold)
                            Text("${if (p.ambito == "INTERIOR") "Interior" else "Superficie"} · ${p.labor} · E ${p.este.f0()} N ${p.norte.f0()}",
                                fontSize = 12.sp, color = TextoSecundario)
                        }
                    },
                    onClick = { onSeleccion(p); abierto = false }
                )
            }
        }
    }
}

@Composable
fun DialogoPuntoDesdeGps(vm: MainViewModel, gps: EstadoGps, f: Formulario, onCerrar: () -> Unit) {
    var nombre by remember { mutableStateOf(f.punto) }
    var labor by remember { mutableStateOf(f.labor) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Nuevo punto de control") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("E ${gps.utm?.este?.f2()}  N ${gps.utm?.norte?.f2()}  Cota ${gps.cota.f1()}", fontFamily = Mono, fontSize = 13.sp)
                Campo(nombre, { nombre = it }, "Nombre del punto")
                Campo(labor, { labor = it }, "Labor / área")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val u = gps.utm
                if (nombre.isBlank() || u == null) { vm.avisar("Indique un nombre."); return@TextButton }
                vm.guardarPunto(
                    PuntoControl(
                        nombre = nombre.trim(), labor = labor.trim(), ambito = f.ambito, este = u.este, norte = u.norte,
                        cota = gps.cota, zonaEca = f.zonaEca,
                        descripcion = "Levantado con GPS del celular (± ${gps.precisionM?.f0() ?: "?"} m)"
                    )
                )
                vm.avisar("Punto guardado.")
                onCerrar()
            }) { Text("Guardar", fontWeight = FontWeight.Bold, color = VerdeOscuro) }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}

@Composable
fun DialogoResultado(m: Medicion, onCerrar: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCerrar,
        confirmButton = { TextButton(onClick = onCerrar) { Text("Aceptar", fontWeight = FontWeight.Bold, color = VerdeOscuro) } },
        title = { Text("Medición guardada") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { DetalleMedicion(m) } }
    )
}

/** Resultados y memoria de calculo de una medicion. */
@Composable
fun DetalleMedicion(m: Medicion) {
    val zona = ZonaEca.de(m.zonaEca)
    val limEca = Norma.limiteEca(zona, m.inicioMs)
    val t = Norma.tiempoPermitidoH(m.leq)
    val dosis = Norma.dosisPct(m.leq, m.horasExposicion)
    Tarjeta(fondo = fondoNivel(m.leq), borde = fondoNivel(m.leq)) {
        Text(m.punto, fontWeight = FontWeight.Bold)
        Text("${m.proyecto.ifBlank { "sin proyecto" }} · ${ModoMedicion.de(m.modo).etiqueta}", fontSize = 12.sp, color = TextoSecundario)
        Text(SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(m.inicioMs)), fontSize = 12.sp, color = TextoSecundario)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(m.leq.f1(), fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = colorNivel(m.leq), fontFamily = Mono)
            Text(" dB(A) Leq", fontWeight = FontWeight.Bold, color = TextoSecundario, modifier = Modifier.padding(bottom = 8.dp))
        }
        Insignia(textoSemaforo(m.leq), colorNivel(m.leq), Blanco)
    }
    Spacer(Modifier.height(10.dp))
    FilaDato("Lmax / Lmin", "${m.lmax.f1()} / ${m.lmin.f1()}", mono = true)
    FilaDato("L10 / L50 / L90", "${m.l10.f1()} / ${m.l50.f1()} / ${m.l90.f1()}", mono = true)
    FilaDato("Duración", "${m.duracionS.f0()} s", mono = true)
    FilaDato("Este / Norte", if (m.este != null && m.norte != null) "${m.este.f1()} / ${m.norte.f1()}" else "—", mono = true)
    FilaDato("Cota", m.cota?.let { "${it.f1()} m" } ?: "—", mono = true)
    FilaDato("Origen de posición", m.origenPosicion)
    FilaDato("Fuente", m.fuenteRuido.ifBlank { "—" })
    FilaDato("Fotos de evidencia", m.fotosLista().size.toString())
    if (m.audioClip.isNotBlank()) FilaDato("Clip de audio", "Guardado (${if (m.enviado) "enviado" else "pendiente"})")
    if (m.huella.isNotBlank()) FilaDato("Huella SHA-256", m.huella.take(16) + "…", mono = true)
    if (m.espectro.isNotBlank()) FilaDato("Espectro 1/3 de octava", "guardado (${Espectro.BANDAS} bandas)")
    FilaDato("Enviada al servidor", if (m.enviado) "Sí" else "Pendiente", if (m.enviado) VerdeOscuro else Ambar)
    if (m.saturacionPct > 0) FilaDato("Saturación del micrófono", "${m.saturacionPct.f1()} %", Rojo)
    if (!m.calibrado) FilaDato("Calibración", "Sin calibrar", Ambar)
    Spacer(Modifier.height(10.dp))
    FotosMedicion(m)
    Spacer(Modifier.height(10.dp))
    Text("Serie de 1 s", fontWeight = FontWeight.Bold, fontSize = 13.sp)
    GraficoSerie(m.serieLista(), alto = 120.dp)
    Spacer(Modifier.height(10.dp))
    Text("MEMORIA DE CÁLCULO", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = Azul)
    Spacer(Modifier.height(4.dp))
    Tarjeta(fondo = Fondo, relleno = 12.dp) {
        val texto = """
PASO 1 · Nivel equivalente
Leq = 10·log10( (1/n)·Σ 10^(Li/10) )
n = ${m.bloquesTotales} bloques de 125 ms (Fast)
Leq = ${m.leq.f1()} dB(A)

PASO 2 · Tiempo permitido (Anexo 12, D.S. 024-2016-EM)
Tabla: 82→16 h · 85→8 h · 88→4 h · 91→1.5 h · 94→1 h · 97→30 min · 100→15 min
Para ${m.leq.f1()} dB(A):  T = ${Norma.formatoTiempo(t)}
${if (Norma.sobreTabla(m.leq)) "Nivel sobre la tabla: T extrapolado con tasa de 3 dB." else ""}

PASO 3 · Dosis (Guía N° 1)
D = 100 · C / T = 100 · ${m.horasExposicion.f1()} / ${t.f3()} = ${dosis.f0()} %
Nivel equivalente 8 h = 85 + 10·log10(D/100) = ${Norma.twa8h(dosis).f1()} dB(A)
${if (dosis >= 100) "→ SOBREEXPOSICIÓN: la dosis llega o supera el 100 %" else "→ Dosis dentro del límite"}

PASO 4 · ECA ruido (D.S. 085-2003-PCM)
${zona.etiqueta}, horario ${if (Norma.esDiurno(m.inicioMs)) "diurno (07:01–22:00)" else "nocturno (22:01–07:00)"}
Límite = ${limEca.f0()} dB(A) → ${if (m.leq <= limEca) "CUMPLE" else "NO CUMPLE (excede ${(m.leq - limEca).f1()} dB)"}
""".trimIndent()
        Text(texto, fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
