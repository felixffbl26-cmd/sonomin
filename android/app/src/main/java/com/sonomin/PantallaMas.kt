package com.sonomin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SubPantalla { MENU, EXPORTAR, SERVIDOR, PUNTOS, CALIBRACION, PERFIL, RESPALDO }

@Composable
fun PantallaMas(vm: MainViewModel, permisoMic: Boolean, inicial: SubPantalla, onCambio: (SubPantalla) -> Unit) {
    val servidor by vm.servidor.collectAsStateWithLifecycle()
    val ms by vm.mediciones.collectAsStateWithLifecycle()
    val puntos by vm.puntos.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()

    when (inicial) {
        SubPantalla.MENU -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            EncabezadoPantalla("MÁS", "Envío, informes, puntos y calibración")
            Opcion(Icons.Filled.CloudSync, "Nube y tiempo real",
                if (!servidor.configurado) "Sin configurar" else if (servidor.enLinea) "En línea · ${servidor.pendientes} pendientes"
                else "Configurado · ${servidor.pendientes} pendientes por enviar") { onCambio(SubPantalla.SERVIDOR) }
            Opcion(Icons.Filled.Backup, "Respaldo, audio y actualización",
                "Respaldo ${if (a.respaldoUltimo.isBlank()) "pendiente" else a.respaldoUltimo} · versión ${vm.versionApp}") { onCambio(SubPantalla.RESPALDO) }
            Opcion(Icons.Filled.Upload, "Exportar e informes", "${ms.size} mediciones · CSV y PDF") { onCambio(SubPantalla.EXPORTAR) }
            Opcion(Icons.Filled.Place, "Puntos de control", "${puntos.size} estaciones para interior mina") { onCambio(SubPantalla.PUNTOS) }
            Opcion(Icons.Filled.Tune, "Calibración del celular",
                if (a.calibrado) "Calibrado · ajuste ${a.offsetCal.f1()} dB" else "SIN CALIBRAR") { onCambio(SubPantalla.CALIBRACION) }
            Opcion(Icons.Filled.Person, "Perfil y normativa", a.evaluador.ifBlank { "Sin evaluador registrado" }) { onCambio(SubPantalla.PERFIL) }
        }
        SubPantalla.EXPORTAR -> ConBarra("Exportar e informes", onCambio) { PantallaExportar(vm) }
        SubPantalla.SERVIDOR -> ConBarra("Servidor en tiempo real", onCambio) { PantallaServidor(vm) }
        SubPantalla.PUNTOS -> ConBarra("Puntos de control", onCambio) { PantallaPuntos(vm) }
        SubPantalla.CALIBRACION -> ConBarra("Calibración", onCambio) { PantallaCalibracion(vm, permisoMic) }
        SubPantalla.PERFIL -> ConBarra("Perfil y normativa", onCambio) { PantallaPerfil(vm) }
        SubPantalla.RESPALDO -> ConBarra("Respaldo, audio y actualización", onCambio) { PantallaRespaldo(vm) }
    }
}

@Composable
private fun ConBarra(titulo: String, onCambio: (SubPantalla) -> Unit, contenido: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 6.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onCambio(SubPantalla.MENU) }) { Icon(Icons.Filled.ArrowBack, "Volver", tint = TextoPrincipal) }
            Text(titulo, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
        }
        contenido()
    }
}

@Composable
private fun Opcion(icono: ImageVector, titulo: String, detalle: String, onClick: () -> Unit) {
    Tarjeta(relleno = 12.dp, modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconoCirculo(icono)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(titulo, fontWeight = FontWeight.Bold)
                Text(detalle, fontSize = 12.sp, color = TextoSecundario)
            }
            Icon(Icons.Filled.ChevronRight, null, tint = TextoSecundario)
        }
    }
}

// ============================================================ servidor

@Composable
fun PantallaServidor(vm: MainViewModel) {
    val a by vm.ajustes.collectAsStateWithLifecycle()
    val estado by vm.servidor.collectAsStateWithLifecycle()
    val cuenta by vm.cuenta.collectAsStateWithLifecycle()
    var avanzado by remember { mutableStateOf(false) }
    var url by remember(a.servidorUrl) { mutableStateOf(a.servidorUrl) }
    var clave by remember(a.servidorClave) { mutableStateOf(a.servidorClave) }
    var nUrl by remember(a.nubeUrl) { mutableStateOf(a.nubeUrl) }
    var nKey by remember(a.nubeAnonKey) { mutableStateOf(a.nubeAnonKey) }
    val conectada = cuenta.tipo == EstadoCuentaTipo.CONECTADA || cuenta.tipo == EstadoCuentaTipo.SIN_RED

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Tarjeta(fondo = if (estado.enLinea) VerdeSuave else AmbarSuave, borde = if (estado.enLinea) VerdeSuave else AmbarSuave) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconoCirculo(Icons.Filled.CloudSync, if (estado.enLinea) VerdeOscuro else Ambar, Blanco)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (estado.enLinea) "Conectado" else if (conectada) "Sin conexión ahora" else "Sin iniciar sesión",
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (estado.ultimoEnvioMs > 0)
                            "Último envío: " + SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(estado.ultimoEnvioMs))
                        else "Todavía no se ha enviado nada",
                        fontSize = 12.sp, color = TextoSecundario
                    )
                    if (estado.ultimoMensaje.isNotBlank())
                        Text(estado.ultimoMensaje, fontSize = 11.sp, color = TextoSecundario)
                }
            }
        }
        Tarjeta {
            Text("Mi cuenta en la nube", fontWeight = FontWeight.Bold)
            Text("Las mediciones, las fotos y el nivel en vivo llegan al tablero web que ven el ingeniero y su jefe. " +
                "Si no hay señal, las mediciones quedan en cola y se reenvían solas.", fontSize = 13.sp, color = TextoSecundario)
            Spacer(Modifier.height(10.dp))
            if (conectada) {
                FilaDato("Cuenta", cuenta.correo.ifBlank { "—" })
                FilaDato("Estado", if (cuenta.tipo == EstadoCuentaTipo.CONECTADA) "Conectada" else "Sin señal (reintenta sola)",
                    if (cuenta.tipo == EstadoCuentaTipo.CONECTADA) VerdeOscuro else Ambar)
                Spacer(Modifier.height(8.dp))
                Interruptor("Conectar automáticamente al abrir la app", cuenta.conectarAlAbrir) { vm.fijarConectarAlAbrir(it) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonPrincipal("Probar conexión", null, Modifier.weight(1f)) { vm.probarServidor() }
                    BotonSecundario("Cerrar sesión", null, Modifier.weight(1f)) { vm.salirCuenta() }
                }
            } else {
                Text("Todavía no inició sesión en este teléfono.", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                BotonPrincipal("INICIAR SESIÓN", null, Modifier.fillMaxWidth()) { vm.pedirInicioSesion() }
            }
        }
        Tarjeta {
            FilaDato("Mediciones sin enviar", estado.pendientes.toString(), if (estado.pendientes > 0) Ambar else VerdeOscuro, mono = true)
            Spacer(Modifier.height(8.dp))
            BotonSecundario("Enviar pendientes ahora", Icons.Filled.Share, Modifier.fillMaxWidth(),
                habilitado = estado.pendientes > 0) { vm.enviarPendientes() }
            Spacer(Modifier.height(10.dp))
            Interruptor("Enviar automáticamente cada medición", a.envioAutomatico) { vm.guardarAjustes(a.copy(envioAutomatico = it)) }
            Interruptor("Subir también las fotos", a.enviarFotos) { vm.guardarAjustes(a.copy(enviarFotos = it)) }
        }
        Row(Modifier.fillMaxWidth().clickable { avanzado = !avanzado }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ajustes avanzados", fontWeight = FontWeight.Bold, color = TextoSecundario, modifier = Modifier.weight(1f))
            Text(if (avanzado) "Ocultar" else "Mostrar", color = VerdeOscuro, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        if (avanzado) {
            Tarjeta {
                Text("Otro proyecto de nube (opcional)", fontWeight = FontWeight.Bold)
                Text("Déjelo vacío para usar la nube de SONOMIN. Solo cambie esto si el docente o administrador se lo indica; " +
                    "tras cambiarlo, cierre sesión e inicie de nuevo.", fontSize = 13.sp, color = TextoSecundario)
                Spacer(Modifier.height(10.dp))
                Campo(nUrl, { nUrl = it }, "URL del proyecto (https://xxxx.supabase.co)")
                Spacer(Modifier.height(8.dp))
                Campo(nKey, { nKey = it }, "Clave anon public")
                Spacer(Modifier.height(10.dp))
                BotonPrincipal("GUARDAR", null, Modifier.fillMaxWidth()) {
                    vm.guardarAjustes(a.copy(nubeUrl = nUrl.trim(), nubeAnonKey = nKey.trim()))
                }
            }
            Tarjeta {
                Text("Servidor local (inactivo mientras haya nube)", fontWeight = FontWeight.Bold)
                Text("Programa de la PC en la misma red. Solo se usa si no hay nube configurada.", fontSize = 13.sp, color = TextoSecundario)
                Spacer(Modifier.height(10.dp))
                Campo(url, { url = it }, "Dirección del servidor (ej. http://192.168.1.50:8000)")
                Spacer(Modifier.height(8.dp))
                Campo(clave, { clave = it }, "Clave del servidor")
                Spacer(Modifier.height(10.dp))
                BotonPrincipal("GUARDAR", null, Modifier.fillMaxWidth()) {
                    vm.guardarAjustes(a.copy(servidorUrl = url.trim(), servidorClave = clave.trim()))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

// ============================================================ perfil

@Composable
fun PantallaPerfil(vm: MainViewModel) {
    val a by vm.ajustes.collectAsStateWithLifecycle()
    var evaluador by remember(a.evaluador) { mutableStateOf(a.evaluador) }
    var cargo by remember(a.cargo) { mutableStateOf(a.cargo) }
    var empresa by remember(a.empresa) { mutableStateOf(a.empresa) }
    var concesion by remember(a.concesion) { mutableStateOf(a.concesion) }
    var geoide by remember(a.correccionGeoidal) { mutableStateOf(if (a.correccionGeoidal == 0.0) "" else a.correccionGeoidal.f1()) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Campo(evaluador, { evaluador = it }, "Nombre del evaluador")
        Campo(cargo, { cargo = it }, "Cargo")
        Campo(empresa, { empresa = it }, "Empresa / unidad minera")
        Campo(concesion, { concesion = it }, "Concesión / labor")
        Campo(geoide, { geoide = it }, "Ondulación geoidal N (m), si el GPS da cota elipsoidal", numerico = true)
        BotonPrincipal("GUARDAR", null, Modifier.fillMaxWidth()) {
            vm.guardarAjustes(a.copy(evaluador = evaluador.trim(), cargo = cargo.trim(), empresa = empresa.trim(),
                concesion = concesion.trim(), correccionGeoidal = geoide.aDouble() ?: 0.0))
        }
        Tarjeta(fondo = Fondo) {
            Text("Base normativa aplicada", fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("• ${Norma.REF_OCUPACIONAL}", fontSize = 12.sp, color = TextoSecundario)
            Text("   Anexo 12: 82→16 h · 83→12 h · 85→8 h · 88→4 h · 91→1.5 h · 94→1 h · 97→30 min · 100→15 min",
                fontSize = 12.sp, color = TextoSecundario, fontFamily = Mono)
            Text("   Dosis (Guía N° 1): D = Σ (C / T) × 100 %", fontSize = 12.sp, color = TextoSecundario, fontFamily = Mono)
            Spacer(Modifier.height(4.dp))
            Text("• ${Norma.REF_AMBIENTAL}", fontSize = 12.sp, color = TextoSecundario)
            Text("   Industrial 80/70 · Comercial 70/60 · Residencial 60/50 · Protección especial 50/40 dB(A)",
                fontSize = 12.sp, color = TextoSecundario, fontFamily = Mono)
            Text("   Diurno 07:01–22:00 · Nocturno 22:01–07:00", fontSize = 12.sp, color = TextoSecundario, fontFamily = Mono)
            Spacer(Modifier.height(4.dp))
            Text("• Ponderación A según IEC 61672-1, respuesta Fast (125 ms).", fontSize = 12.sp, color = TextoSecundario)
        }
        Tarjeta(fondo = VerdeSuave, borde = VerdeSuave) {
            Text("Desarrollo", fontSize = 11.sp, color = TextoSecundario)
            Text("Felix Fernando Bautista Layme", fontWeight = FontWeight.Bold, color = VerdeOscuro)
            Spacer(Modifier.height(6.dp))
            Text("Asesor", fontSize = 11.sp, color = TextoSecundario)
            Text("Ing. Lesmes Gabriel Calsina Paricahua", fontWeight = FontWeight.Bold, color = VerdeOscuro)
            Text("Facultad de Ingeniería de Minas · UNA Puno", fontSize = 12.sp, color = TextoSecundario)
        }
        Spacer(Modifier.height(20.dp))
    }
}
