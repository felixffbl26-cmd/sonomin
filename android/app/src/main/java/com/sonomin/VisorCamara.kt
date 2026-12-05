package com.sonomin

import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/** Visor en vivo de la cámara trasera (la misma que toma la foto de evidencia). */
@Composable
fun VisorCamara(camara: Camara, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val vista = remember {
        PreviewView(ctx).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE    // funciona también dentro de un diálogo
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    DisposableEffect(vista) {
        camara.agregarVisor(vista)
        onDispose { camara.quitarVisor(vista) }
    }
    AndroidView(factory = { vista }, modifier = modifier)
}
