package com.sonomin

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Servicio en primer plano: mantiene vivo el proceso para seguir midiendo ruido y leyendo la ubicación
 * con la pantalla apagada o la app minimizada. Android exige que muestre una notificación fija.
 *
 * Reglas de Android que se respetan:
 *  - Se inicia siempre desde la app abierta (la persona pulsa MEDIR o activa el interruptor): desde Android 11
 *    el micrófono no se puede activar desde cero en segundo plano.
 *  - Tipos declarados: micrófono y ubicación, solo los que tienen permiso concedido.
 *  - La lógica de medición sigue en MainViewModel; este servicio solo la mantiene viva y la hace visible.
 */
class ServicioSegundoPlano : Service() {
    private var bloqueo: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_DETENER) {
            val cb = alDetener
            if (cb != null) cb() else terminar()
            return START_NOT_STICKY
        }
        val medir = intent?.getBooleanExtra(EXTRA_MEDIR, false) ?: false
        val ubicacion = intent?.getBooleanExtra(EXTRA_UBICACION, false) ?: false
        val texto = intent?.getStringExtra(EXTRA_TEXTO) ?: ""
        if (!medir && !ubicacion) { terminar(); return START_NOT_STICKY }

        crearCanal(this)
        val tipos = tiposPermitidos(this, medir, ubicacion)
        if (Build.VERSION.SDK_INT >= 29 && tipos == 0) {
            Log.w(ETIQUETA, "segundo plano: faltan permisos de micrófono/ubicación")
            terminar()
            return START_NOT_STICKY
        }
        try {
            ServiceCompat.startForeground(this, ID_NOTIF, construir(this, medir, ubicacion, texto), tipos)
            activo = true
        } catch (e: Exception) {
            // p. ej. permiso denegado o inicio no permitido: la medición sigue en primer plano, sin servicio
            Log.w(ETIQUETA, "segundo plano no disponible: ${e.javaClass.simpleName}")
            terminar()
            return START_NOT_STICKY
        }
        ajustarBloqueo(medir)
        return START_NOT_STICKY
    }

    private fun ajustarBloqueo(medir: Boolean) {
        try {
            if (medir) {
                if (bloqueo == null) {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    bloqueo = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SONOMIN:medicion").apply { setReferenceCounted(false) }
                }
                if (bloqueo?.isHeld != true) bloqueo?.acquire(12L * 60 * 60 * 1000)
            } else {
                if (bloqueo?.isHeld == true) bloqueo?.release()
            }
        } catch (e: Exception) {
            Log.w(ETIQUETA, "bloqueo de CPU no disponible")
        }
    }

    private fun terminar() {
        activo = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        activo = false
        try { if (bloqueo?.isHeld == true) bloqueo?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        private const val ETIQUETA = "SONOMIN"
        const val CANAL = "sonomin_segundo_plano"
        const val ID_NOTIF = 4101
        const val ACCION_DETENER = "com.sonomin.DETENER_SEGUNDO_PLANO"
        private const val EXTRA_MEDIR = "medir"
        private const val EXTRA_UBICACION = "ubicacion"
        private const val EXTRA_TEXTO = "texto"

        /** true mientras el servicio está en primer plano. */
        @Volatile var activo: Boolean = false
            private set

        /** El ViewModel se registra aquí para detener la medición cuando se pulsa "Detener" en la notificación. */
        @Volatile var alDetener: (() -> Unit)? = null

        private fun tiene(ctx: Context, permiso: String) =
            ContextCompat.checkSelfPermission(ctx, permiso) == PackageManager.PERMISSION_GRANTED

        /** Tipos de servicio que se pueden declarar según los permisos concedidos (0 si ninguno). */
        private fun tiposPermitidos(ctx: Context, medir: Boolean, ubicacion: Boolean): Int {
            if (Build.VERSION.SDK_INT < 29) return 0
            var t = 0
            val ubic = tiene(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || tiene(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
            if ((medir || ubicacion) && ubic) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (medir && Build.VERSION.SDK_INT >= 30 && tiene(ctx, Manifest.permission.RECORD_AUDIO)) {
                t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            return t
        }

        /** Enciende, actualiza o apaga el servicio según lo que se necesita. Llamar con la app abierta. */
        fun sincronizar(ctx: Context, medir: Boolean, ubicacion: Boolean, texto: String) {
            val app = ctx.applicationContext
            if (!medir && !ubicacion) {
                app.stopService(Intent(app, ServicioSegundoPlano::class.java))
                activo = false
                return
            }
            val i = Intent(app, ServicioSegundoPlano::class.java)
                .putExtra(EXTRA_MEDIR, medir).putExtra(EXTRA_UBICACION, ubicacion).putExtra(EXTRA_TEXTO, texto)
            try {
                ContextCompat.startForegroundService(app, i)
            } catch (e: Exception) {
                Log.w(ETIQUETA, "no se pudo iniciar el servicio: ${e.javaClass.simpleName}")
            }
        }

        /** Cambia solo el texto de la notificación (nivel en vivo, estado del GPS). */
        fun actualizarTexto(ctx: Context, medir: Boolean, ubicacion: Boolean, texto: String) {
            if (!activo) return
            try {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(ID_NOTIF, construir(ctx.applicationContext, medir, ubicacion, texto))
            } catch (_: Exception) {}
        }

        private fun crearCanal(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CANAL) != null) return
            val c = NotificationChannel(CANAL, "Medición en segundo plano", NotificationManager.IMPORTANCE_LOW)
            c.description = "Aviso fijo mientras SONOMIN mide ruido o comparte la ubicación."
            c.setShowBadge(false)
            nm.createNotificationChannel(c)
        }

        private fun construir(ctx: Context, medir: Boolean, ubicacion: Boolean, texto: String): Notification {
            val abrir = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val detener = PendingIntent.getService(
                ctx, 1, Intent(ctx, ServicioSegundoPlano::class.java).setAction(ACCION_DETENER),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val titulo = if (medir) "SONOMIN está midiendo ruido" else "SONOMIN comparte su ubicación"
            val detalle = texto.ifBlank { if (medir) "Midiendo en segundo plano" else "Ubicación en segundo plano" }
            return NotificationCompat.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_notificacion)
                .setContentTitle(titulo)
                .setContentText(detalle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(abrir)
                .addAction(0, if (medir) "Detener" else "Dejar de compartir", detener)
                .build()
        }
    }
}
