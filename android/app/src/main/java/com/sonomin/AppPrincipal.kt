@file:OptIn(ExperimentalMaterial3Api::class)

package com.sonomin

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private data class Pestana(val titulo: String, val icono: ImageVector)

private val PESTANAS = listOf(
    Pestana("Proyecto", Icons.Filled.Folder),
    Pestana("Medir", Icons.Filled.Mic),
    Pestana("Datos", Icons.Filled.ListAlt),
    Pestana("Análisis", Icons.Filled.Insights),
    Pestana("Más", Icons.Filled.MoreHoriz)
)

@Composable
fun AppPrincipal(vm: MainViewModel) {
    var splash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(1600); splash = false }
    val cuenta by vm.cuenta.collectAsStateWithLifecycle()
    val sesion by vm.sesion.collectAsStateWithLifecycle()
    when {
        splash || cuenta.tipo == EstadoCuentaTipo.INICIANDO -> PantallaInicio()
        // una medición en curso no se interrumpe aunque venza la sesión de la nube
        cuenta.tipo == EstadoCuentaTipo.SIN_SESION && !sesion.activa -> PantallaLogin(vm)
        else -> Principal(vm)
    }
}

@Composable
fun PantallaInicio() {
    Column(
        Modifier.fillMaxSize().background(Blanco).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.weight(1f))
        LogoSonomin(170.dp)
        Spacer(Modifier.height(24.dp))
        Text("SONOMIN", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Azul)
        Text("MONITOREO DE RUIDO EN MINERÍA", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Verde, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text("FACULTAD DE INGENIERÍA DE MINAS - PUNO", fontSize = 14.sp, color = TextoSecundario, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo_una), "UNA Puno", Modifier.size(78.dp), contentScale = ContentScale.Fit)
            Image(painterResource(R.drawable.fim_logo), "FIM", Modifier.size(78.dp), contentScale = ContentScale.Fit)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Principal(vm: MainViewModel) {
    val ctx = LocalContext.current
    val avisos = remember { SnackbarHostState() }
    var pestana by rememberSaveable { mutableIntStateOf(0) }
    var sub by rememberSaveable { mutableStateOf(SubPantalla.MENU) }
    val sesion by vm.sesion.collectAsStateWithLifecycle()
    val servidor by vm.servidor.collectAsStateWithLifecycle()
    val redDisponible by vm.redDisponible.collectAsStateWithLifecycle()

    fun tiene(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    var permisoMic by remember { mutableStateOf(tiene(Manifest.permission.RECORD_AUDIO)) }
    var permisoGps by remember { mutableStateOf(tiene(Manifest.permission.ACCESS_FINE_LOCATION)) }
    var permisoCam by remember { mutableStateOf(tiene(Manifest.permission.CAMERA)) }
    var permisoNotif by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || tiene(Manifest.permission.POST_NOTIFICATIONS)) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        permisoMic = r[Manifest.permission.RECORD_AUDIO] ?: permisoMic
        permisoGps = r[Manifest.permission.ACCESS_FINE_LOCATION] ?: permisoGps
        permisoCam = r[Manifest.permission.CAMERA] ?: permisoCam
        permisoNotif = r[Manifest.permission.POST_NOTIFICATIONS] ?: permisoNotif
    }
    val pedirPermisos = {
        val lista = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.CAMERA
        )
        // Android 13+: sin este permiso las alertas y el aviso fijo del segundo plano no se ven
        if (Build.VERSION.SDK_INT >= 33) lista += Manifest.permission.POST_NOTIFICATIONS
        pedir.launch(lista.toTypedArray())
    }
    LaunchedEffect(Unit) { if (!permisoMic || !permisoGps || !permisoCam || !permisoNotif) pedirPermisos() }
    DisposableEffect(permisoGps) {
        if (permisoGps) vm.iniciarGps()
        onDispose { vm.detenerGps() }
    }
    LaunchedEffect(Unit) { vm.mensajes.collect { avisos.showSnackbar(it) } }
    BackHandler(enabled = pestana == 4 && sub != SubPantalla.MENU) { sub = SubPantalla.MENU }

    Scaffold(
        containerColor = Fondo,
        snackbarHost = { SnackbarHost(avisos) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SONOMIN", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = TextoPrincipal)
                        Text(
                            when {
                                sesion.activa -> "Midiendo · ${sesion.modo.etiqueta}"
                                servidor.enLinea && servidor.pendientes == 0 -> "Conectado · al día"
                                servidor.enLinea -> "Conectado · ${servidor.pendientes} por enviar"
                                !redDisponible -> "Sin red · ${servidor.pendientes} guardadas, se enviarán solas"
                                servidor.pendientes > 0 -> "Reconectando · ${servidor.pendientes} por enviar"
                                else -> vm.proyectoActivo?.nombre ?: "Sin proyecto"
                            },
                            fontSize = 11.sp, color = if (sesion.activa) Rojo else VerdeOscuro, maxLines = 1
                        )
                    }
                },
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                        Punto(if (sesion.activa) Rojo else if (servidor.enLinea) Verde else Borde, 10.dp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Blanco)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Blanco, tonalElevation = 0.dp) {
                PESTANAS.forEachIndexed { i, p ->
                    NavigationBarItem(
                        selected = pestana == i,
                        onClick = { pestana = i; if (i == 4) sub = SubPantalla.MENU },
                        icon = { Icon(p.icono, p.titulo) },
                        label = { Text(p.titulo, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = VerdeSuave, selectedIconColor = VerdeOscuro, selectedTextColor = VerdeOscuro,
                            unselectedIconColor = TextoSecundario, unselectedTextColor = TextoSecundario
                        )
                    )
                }
            }
        }
    ) { relleno ->
        Box(Modifier.padding(relleno).fillMaxSize()) {
            when (pestana) {
                0 -> PantallaProyecto(vm) { pestana = 1 }
                1 -> PantallaMedir(
                    vm, permisoMic, permisoGps, permisoCam, pedirPermisos,
                    irAProyecto = { pestana = 0 },
                    irAPuntos = { pestana = 4; sub = SubPantalla.PUNTOS }
                )
                2 -> PantallaRegistros(vm)
                3 -> PantallaAnalisis(vm)
                else -> PantallaMas(vm, permisoMic, sub) { sub = it }
            }
            HostAlertas(vm)
            HostActualizacion(vm)
        }
    }
}
