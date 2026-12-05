package com.sonomin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Muestra la alerta más antigua que la persona todavía no confirmó. Al pulsar "Entendido" se avisa al
 * administrador (queda "leída" en el tablero) y pasa a la siguiente.
 */
@Composable
fun HostAlertas(vm: MainViewModel) {
    val lista by vm.alertas.collectAsStateWithLifecycle()
    val a = lista.lastOrNull() ?: return
    val color = if (a.urgente) Rojo else if (a.nivel == "ADVERTENCIA") Ambar else VerdeOscuro
    val hora = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date(a.creadoMs))
    AlertDialog(
        onDismissRequest = { /* no se cierra tocando fuera: hay que confirmar */ },
        containerColor = Blanco,
        title = {
            Column {
                Text(a.etiquetaNivel.uppercase(Locale.ROOT), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = color)
                Text(a.titulo, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = TextoPrincipal)
            }
        },
        text = {
            Column {
                Text(a.mensaje, fontSize = 17.sp, color = TextoPrincipal)
                Spacer(Modifier.height(10.dp))
                Text(
                    (if (a.autor.isNotBlank()) "De ${a.autor} · " else "") + hora +
                        (if (lista.size > 1) " · ${lista.size - 1} más por leer" else ""),
                    fontSize = 12.sp, color = TextoSecundario
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.marcarAlertaLeida(a.id) }) {
                Text("Entendido", fontWeight = FontWeight.ExtraBold, color = color, fontSize = 16.sp)
            }
        }
    )
}
