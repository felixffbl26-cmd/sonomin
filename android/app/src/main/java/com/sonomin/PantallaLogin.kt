package com.sonomin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Pantalla de inicio de sesión: solo correo y contraseña de la cuenta ya registrada. */
@Composable
fun PantallaLogin(vm: MainViewModel) {
    val cuenta by vm.cuenta.collectAsStateWithLifecycle()
    val a by vm.ajustes.collectAsStateWithLifecycle()
    var correo by remember(a.nubeEmail) { mutableStateOf(a.nubeEmail) }
    var clave by remember { mutableStateOf("") }
    var recordar by remember { mutableStateOf(true) }
    // Modo «Crear cuenta» (persona nueva): la cuenta queda pendiente hasta que el administrador la apruebe.
    var crear by remember { mutableStateOf(false) }
    var nombre by remember { mutableStateOf("") }
    var motivo by remember { mutableStateOf("") }
    var clave2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var aviso by remember { mutableStateOf("") }

    fun cambiarModo(nuevo: Boolean) {
        crear = nuevo; error = ""; aviso = ""; clave = ""; clave2 = ""
    }
    fun registrar() {
        error = ""; aviso = ""
        if (clave.length < 8) { error = "La contraseña debe tener al menos 8 caracteres."; return }
        if (clave != clave2) { error = "Las dos contraseñas no coinciden."; return }
        vm.registrarCuenta(nombre, correo, clave, motivo) { r ->
            if (!r.ok) {
                error = r.mensaje
            } else {
                // Cuenta creada: se vuelve a «Entrar» con el correo ya escrito y el aviso de lo que sigue.
                crear = false; clave = ""; clave2 = ""; nombre = ""; motivo = ""; aviso = r.mensaje
            }
        }
    }

    fun entrar() {
        if (!cuenta.ocupado) vm.entrarCuenta(correo.trim(), clave, recordar)
    }

    Column(
        Modifier.fillMaxSize().background(Blanco).imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Spacer(Modifier.height(16.dp))
        LogoSonomin(110.dp)
        Spacer(Modifier.height(14.dp))
        Text("SONOMIN", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Azul)
        Text(if (crear) "Cree su cuenta" else "Inicie sesión con su cuenta", fontSize = 14.sp, color = TextoSecundario, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))

        if (crear) {
            Campo(nombre, { nombre = it }, "Nombre y cargo", icono = Icons.Filled.Person, habilitado = !cuenta.ocupado)
            Spacer(Modifier.height(10.dp))
            Campo(correo, { correo = it }, "Correo", icono = Icons.Filled.Email, habilitado = !cuenta.ocupado)
            Spacer(Modifier.height(10.dp))
            Campo(clave, { clave = it }, "Contraseña (mínimo 8 caracteres)", icono = Icons.Filled.Lock, habilitado = !cuenta.ocupado, oculto = true)
            Spacer(Modifier.height(10.dp))
            Campo(clave2, { clave2 = it }, "Repita la contraseña", icono = Icons.Filled.Lock, habilitado = !cuenta.ocupado, oculto = true)
            Spacer(Modifier.height(10.dp))
            Campo(motivo, { motivo = it }, "Empresa, unidad minera o proyecto (opcional)", icono = Icons.Filled.Business, habilitado = !cuenta.ocupado)
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Rojo, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Al crear la cuenta recibirá un correo para confirmarla. Después, el administrador debe aprobar su acceso antes de poder enviar mediciones.",
                fontSize = 12.sp, color = TextoSecundario, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
            BotonPrincipal(
                if (cuenta.ocupado) "CREANDO…" else "CREAR CUENTA", null, Modifier.fillMaxWidth(),
                habilitado = !cuenta.ocupado && nombre.isNotBlank() && correo.isNotBlank() && clave.isNotEmpty() && clave2.isNotEmpty()
            ) { registrar() }
            Spacer(Modifier.height(10.dp))
            BotonSecundario("Ya tengo cuenta · Entrar", null, Modifier.fillMaxWidth(), habilitado = !cuenta.ocupado) { cambiarModo(false) }
        } else {
            Campo(correo, { correo = it }, "Correo", icono = Icons.Filled.Email, habilitado = !cuenta.ocupado)
            Spacer(Modifier.height(10.dp))
            Campo(clave, { clave = it }, "Contraseña", icono = Icons.Filled.Lock, habilitado = !cuenta.ocupado, oculto = true)
            Spacer(Modifier.height(10.dp))
            Interruptor("Conectar automáticamente al abrir la app", recordar) { recordar = it }

            if (aviso.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(aviso, color = VerdeOscuro, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
            }
            if (cuenta.mensaje.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(cuenta.mensaje, color = Rojo, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(16.dp))
            BotonPrincipal(
                if (cuenta.ocupado) "ENTRANDO…" else "INICIAR SESIÓN", null, Modifier.fillMaxWidth(),
                habilitado = !cuenta.ocupado && correo.isNotBlank() && clave.isNotEmpty()
            ) { entrar() }
            Spacer(Modifier.height(10.dp))
            BotonSecundario("¿Es nuevo? Crear cuenta", null, Modifier.fillMaxWidth(), habilitado = !cuenta.ocupado) { cambiarModo(true) }
            Spacer(Modifier.height(10.dp))
            BotonSecundario("Continuar sin conexión", null, Modifier.fillMaxWidth(), habilitado = !cuenta.ocupado) {
                vm.continuarSinConexion()
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Sin conexión puede medir; los datos quedan en cola y se envían al iniciar sesión. " +
                "La contraseña nunca se guarda en el teléfono.",
            fontSize = 12.sp, color = TextoSecundario, textAlign = TextAlign.Center
        )
    }
}
