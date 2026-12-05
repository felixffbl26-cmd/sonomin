package com.sonomin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Alerta enviada por el administrador desde el tablero. `leida` = esta persona ya la confirmó. */
data class AlertaApp(
    val id: String,
    val titulo: String,
    val mensaje: String,
    val nivel: String,          // INFORMATIVA | ADVERTENCIA | URGENTE
    val creadoMs: Long,
    val autor: String,
    val recibida: Boolean,
    val leida: Boolean
) {
    val urgente: Boolean get() = nivel == "URGENTE"
    val etiquetaNivel: String
        get() = when (nivel) { "URGENTE" -> "URGENTE"; "ADVERTENCIA" -> "Advertencia"; else -> "Informativa" }
}

/** Notificación del sistema para cuando la alerta llega con la app minimizada. */
object NotificadorAlertas {
    const val CANAL = "sonomin_alertas"

    private fun permitido(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun crearCanal(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT < 26 || nm.getNotificationChannel(CANAL) != null) return
        val c = NotificationChannel(CANAL, "Alertas del administrador", NotificationManager.IMPORTANCE_HIGH)
        c.description = "Avisos que el administrador envía desde el tablero."
        c.enableVibration(true)
        c.vibrationPattern = longArrayOf(0, 400, 200, 400)
        nm.createNotificationChannel(c)
    }

    fun mostrar(ctx: Context, a: AlertaApp) {
        if (!permitido(ctx)) return
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            crearCanal(nm)
            val abrir = PendingIntent.getActivity(
                ctx, a.id.hashCode(), Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notificacion)
                .setContentTitle((if (a.urgente) "URGENTE · " else "") + a.titulo)
                .setContentText(a.mensaje)
                .setStyle(NotificationCompat.BigTextStyle().bigText(a.mensaje))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(if (a.urgente) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setContentIntent(abrir)
                .build()
            nm.notify(a.id.hashCode(), n)
        } catch (_: Exception) {}
    }

    fun quitar(ctx: Context, id: String) {
        try { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id.hashCode()) } catch (_: Exception) {}
    }
}
