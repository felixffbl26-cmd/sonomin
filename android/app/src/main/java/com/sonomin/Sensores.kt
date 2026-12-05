package com.sonomin

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.altitude.AltitudeConverter
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

// ============================================================ MICRÓFONO

/** Un bloque de 125 ms (constante "Fast" del sonómetro). */
data class Bloque(val dbfs: Double, val saturado: Boolean, val bandas: DoubleArray? = null)

class Sonometro(private val context: Context) {
    companion object {
        const val FS = 44100                 // única frecuencia garantizada en todo Android
        const val BLOQUE = FS / 8            // 125 ms
        const val BLOQUES_POR_SEGUNDO = 8
        private const val DESCARTE_INICIAL = 6   // estabilización del filtro (0.75 s)
        const val SEGUNDOS_ANILLO = 10           // duración máxima de un clip de audio
    }

    private val _bloques = MutableSharedFlow<Bloque>(extraBufferCapacity = 64)
    val bloques: SharedFlow<Bloque> = _bloques

    private val _activo = MutableStateFlow(false)
    val activo: StateFlow<Boolean> = _activo

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    var fuenteDescripcion: String = "-"
        private set

    private var trabajo: Job? = null

    /**
     * Últimos segundos de audio (solo si la persona activó los clips de audio). Se usa para guardar un clip corto
     * cuando el nivel supera el límite; nunca se graba de forma continua ni sale del celular sin ese permiso.
     */
    @Volatile var guardarAnillo: Boolean = false
    private val anillo = ShortArray(FS * SEGUNDOS_ANILLO)
    private var anilloPos = 0
    private var anilloLleno = false

    private fun anilloEscribir(b: ShortArray, n: Int) = synchronized(anillo) {
        for (i in 0 until n) {
            anillo[anilloPos] = b[i]
            anilloPos++
            if (anilloPos == anillo.size) { anilloPos = 0; anilloLleno = true }
        }
    }

    /** Copia ordenada (del más antiguo al más reciente) del audio guardado; null si no hay nada. */
    fun ultimosSegundos(): ShortArray? = synchronized(anillo) {
        val total = if (anilloLleno) anillo.size else anilloPos
        if (total < FS) return null
        val salida = ShortArray(total)
        val inicio = if (anilloLleno) anilloPos else 0
        for (i in 0 until total) salida[i] = anillo[(inicio + i) % anillo.size]
        salida
    }

    private fun anilloVaciar() = synchronized(anillo) { anilloPos = 0; anilloLleno = false }

    private fun soportaSinProcesar(): Boolean = try {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
    } catch (e: Exception) { false }

    @SuppressLint("MissingPermission")
    fun iniciar(scope: CoroutineScope) {
        if (trabajo?.isActive == true) return
        trabajo = scope.launch(Dispatchers.Default) {
            var grabadora: AudioRecord? = null
            try {
                val sinProcesar = soportaSinProcesar()
                val fuente = if (sinProcesar) MediaRecorder.AudioSource.UNPROCESSED
                             else MediaRecorder.AudioSource.VOICE_RECOGNITION
                fuenteDescripcion = if (sinProcesar) "UNPROCESSED" else "VOICE_RECOGNITION"
                val minimo = AudioRecord.getMinBufferSize(FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(fuente, FS, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, max(minimo, BLOQUE * 4))
                grabadora = rec
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    _error.value = "No se pudo abrir el micrófono."
                    return@launch
                }
                val filtro = FiltroPonderacionA(FS.toDouble())
                val tercios = AnalizadorTercios(FS.toDouble())
                val buffer = ShortArray(BLOQUE)
                anilloVaciar()
                rec.startRecording()
                _activo.value = true
                _error.value = null
                var contador = 0
                while (isActive) {
                    var leidos = 0
                    while (leidos < BLOQUE && isActive) {
                        val n = rec.read(buffer, leidos, BLOQUE - leidos)
                        if (n <= 0) break
                        leidos += n
                    }
                    if (leidos == 0) continue
                    var suma = 0.0
                    var saturado = false
                    for (i in 0 until leidos) {
                        val muestra = buffer[i].toInt()
                        if (abs(muestra) >= 32000) saturado = true
                        val y = filtro.procesar(muestra / 32768.0)
                        suma += y * y
                    }
                    tercios.agregar(buffer, leidos)
                    if (guardarAnillo) anilloEscribir(buffer, leidos) else if (anilloPos != 0 || anilloLleno) anilloVaciar()
                    contador++
                    if (contador <= DESCARTE_INICIAL) continue
                    val dbfs = 10.0 * log10((suma / leidos).coerceAtLeast(1e-13))
                    _bloques.tryEmit(Bloque(dbfs, saturado, tercios.bandas()))
                }
            } catch (e: SecurityException) {
                _error.value = "Permiso de micrófono denegado."
            } catch (e: Exception) {
                _error.value = "Error de micrófono: ${e.message}"
            } finally {
                try { grabadora?.stop() } catch (_: Exception) {}
                grabadora?.release()
                anilloVaciar()
                _activo.value = false
            }
        }
    }

    fun detener() {
        trabajo?.cancel()
        trabajo = null
    }
}

// ============================================================ GPS

data class EstadoGps(
    val conSenal: Boolean = false,
    val latitud: Double = 0.0,
    val longitud: Double = 0.0,
    val utm: CoordUtm? = null,
    val cota: Double = 0.0,
    val tipoCota: String = "msnm",
    val precisionM: Double? = null,
    val edadS: Long = 0,
    val tiempoMs: Long = 0,
    val proveedor: String = ""
)

class Gps(private val context: Context, private val scope: CoroutineScope) {
    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val _estado = MutableStateFlow(EstadoGps())
    val estado: StateFlow<EstadoGps> = _estado
    var correccionGeoidal: Double = 0.0
    private var escuchando = false

    private val oyente = object : LocationListener {
        override fun onLocationChanged(location: Location) { procesar(location) }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Requerido en API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    fun gpsHabilitado(): Boolean = try { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) } catch (e: Exception) { false }

    @SuppressLint("MissingPermission")
    fun iniciar() {
        if (escuchando) return
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, oyente, Looper.getMainLooper())
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { procesar(it) }
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 0f, oyente, Looper.getMainLooper())
            }
            escuchando = true
        } catch (e: SecurityException) {
            escuchando = false
        }
    }

    fun detener() {
        try { lm.removeUpdates(oyente) } catch (_: Exception) {}
        escuchando = false
    }

    private fun procesar(loc: Location) {
        val actual = _estado.value
        // Se prefiere GPS; la red solo se usa si no hay fijación GPS reciente.
        if (loc.provider == LocationManager.NETWORK_PROVIDER && actual.conSenal &&
            actual.proveedor == LocationManager.GPS_PROVIDER &&
            System.currentTimeMillis() - actual.tiempoMs < 15000) return
        scope.launch(Dispatchers.IO) {
            var cota = loc.altitude
            var tipo = "elipsoidal"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    AltitudeConverter().addMslAltitudeToLocation(context, loc)
                    if (loc.hasMslAltitude()) {
                        cota = loc.mslAltitudeMeters
                        tipo = "msnm"
                    }
                } catch (_: Exception) {}
            }
            if (tipo == "elipsoidal" && correccionGeoidal != 0.0) {
                cota = loc.altitude - correccionGeoidal
                tipo = "msnm (corr. geoidal)"
            }
            _estado.value = EstadoGps(
                conSenal = true,
                latitud = loc.latitude,
                longitud = loc.longitude,
                utm = ConversorUtm.desdeGeograficas(loc.latitude, loc.longitude),
                cota = cota,
                tipoCota = tipo,
                precisionM = if (loc.hasAccuracy()) loc.accuracy.toDouble() else null,
                tiempoMs = System.currentTimeMillis(),
                proveedor = loc.provider ?: ""
            )
        }
    }
}
