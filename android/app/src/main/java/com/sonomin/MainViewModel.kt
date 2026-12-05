package com.sonomin

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.hypot

enum class OrigenPosicion(val etiqueta: String) { GPS("GPS"), PUNTO("Punto de control"), MANUAL("Manual") }

data class Formulario(
    val ambito: String = "SUPERFICIE",
    val origen: OrigenPosicion = OrigenPosicion.GPS,
    val puntoId: Long? = null,
    val punto: String = "",
    val labor: String = "",
    val fuente: String = "",
    val observacion: String = "",
    val esteManual: String = "",
    val norteManual: String = "",
    val cotaManual: String = "",
    val zonaEca: String = ZonaEca.INDUSTRIAL.name,
    val horasExposicion: String = "8"
)

/** Estado de la sesion de medicion, comun a los cuatro modos. */
data class EstadoSesion(
    val activa: Boolean = false,
    val modo: ModoMedicion = ModoMedicion.PUNTUAL,
    val recorridoId: String = "",
    val inicioMs: Long = 0,
    val transcurridoS: Double = 0.0,
    val objetivoS: Double = 0.0,
    val leqParcial: Double = 0.0,
    val lmaxParcial: Double = 0.0,
    val saturados: Int = 0,
    val tramos: Int = 0,
    val distanciaM: Double = 0.0,
    val dosisPct: Double = 0.0,
    val enPausa: Boolean = false,
    val segundosParaSiguiente: Int = 0,
    val fotos: Int = 0
) {
    val progreso: Float get() = if (objetivoS <= 0) 0f else (transcurridoS / objetivoS).toFloat().coerceIn(0f, 1f)
}

data class EstadoCalibracion(val activa: Boolean = false, val progreso: Float = 0f, val leqFsCapturado: Double? = null)

data class EstadoServidor(
    val configurado: Boolean = false,
    val enLinea: Boolean = false,
    val pendientes: Int = 0,
    val ultimoMensaje: String = "",
    val ultimoEnvioMs: Long = 0
)

/** Cuenta de la persona en la nube. conectarAlAbrir = se guarda la sesión (cifrada) para entrar sola al abrir la app. */
data class EstadoCuentaApp(
    val tipo: EstadoCuentaTipo = EstadoCuentaTipo.INICIANDO,
    val correo: String = "",
    val mensaje: String = "",
    val ocupado: Boolean = false,
    val conectarAlAbrir: Boolean = true
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val db = BaseDatos.obtener(app)
    private val repo = RepositorioAjustes(app)
    val sonometro = Sonometro(app)
    val gps = Gps(app, viewModelScope)
    val camara = Camara(app)

    val ajustes: StateFlow<Ajustes> = repo.flujo.stateIn(viewModelScope, SharingStarted.Eagerly, Ajustes())
    val mediciones: StateFlow<List<Medicion>> = db.mediciones().todas().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val puntos: StateFlow<List<PuntoControl>> = db.puntos().todos().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val proyectos: StateFlow<List<Proyecto>> = db.proyectos().todos().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _nivelVivo = MutableStateFlow<Double?>(null)
    val nivelVivo: StateFlow<Double?> = _nivelVivo.asStateFlow()
    private val _saturadoVivo = MutableStateFlow(false)
    val saturadoVivo: StateFlow<Boolean> = _saturadoVivo.asStateFlow()
    private val _maxVivo = MutableStateFlow<Double?>(null)
    val maxVivo: StateFlow<Double?> = _maxVivo.asStateFlow()

    private val _formulario = MutableStateFlow(Formulario())
    val formulario: StateFlow<Formulario> = _formulario.asStateFlow()

    private val _sesion = MutableStateFlow(EstadoSesion())
    val sesion: StateFlow<EstadoSesion> = _sesion.asStateFlow()

    private val _ultima = MutableStateFlow<Medicion?>(null)
    val ultima: StateFlow<Medicion?> = _ultima.asStateFlow()

    private val _calibracion = MutableStateFlow(EstadoCalibracion())
    val calibracion: StateFlow<EstadoCalibracion> = _calibracion.asStateFlow()

    private val _servidor = MutableStateFlow(EstadoServidor())
    val servidor: StateFlow<EstadoServidor> = _servidor.asStateFlow()

    private val _cuenta = MutableStateFlow(EstadoCuentaApp())
    val cuenta: StateFlow<EstadoCuentaApp> = _cuenta.asStateFlow()

    private val _mensajes = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val mensajes = _mensajes.asSharedFlow()

    private val consumidoresMic = mutableSetOf<String>()
    private var trabajoSesion: Job? = null
    private var trabajoVivo: Job? = null

    /** Identificador estable de este celular (para ver varios equipos a la vez en el tablero) y su nombre. */
    private val idDispositivo: String by lazy {
        val idAndroid: String? = try {
            Settings.Secure.getString(getApplication<Application>().contentResolver, Settings.Secure.ANDROID_ID)
        } catch (e: Exception) { null }
        "cel-" + (idAndroid?.takeIf { it.isNotBlank() } ?: "sin-id")
    }
    private val nombreDispositivo: String = (Build.MANUFACTURER.replaceFirstChar { it.uppercase() } + " " + Build.MODEL).trim()
    private var detenerSolicitado = false
    private var avisoSinSelloDado = false     // el aviso de foto sin rotulo se muestra una vez por sesion

    // ---- segundo plano y alertas del administrador
    private val _visible = MutableStateFlow(true)             // la pantalla de la app esta a la vista
    private var servicioMedir = false
    private var servicioUbicacion = false
    private val _alertas = MutableStateFlow<List<AlertaApp>>(emptyList())
    /** Alertas del administrador que esta persona aun no confirmo (la mas reciente primero). */
    val alertas: StateFlow<List<AlertaApp>> = _alertas.asStateFlow()
    private val alertasAvisadas = mutableSetOf<String>()
    private val alertasLeidasLocal = mutableSetOf<String>()

    val proyectoActivo: Proyecto?
        get() = proyectos.value.firstOrNull { it.id == ajustes.value.proyectoActivo }

    init {
        CuentaSegura.iniciar(app)
        Nube.alVencer {
            viewModelScope.launch {
                _cuenta.update { it.copy(tipo = EstadoCuentaTipo.SIN_SESION, mensaje = "La sesión venció. Inicie sesión de nuevo.", ocupado = false) }
                _servidor.update { it.copy(enLinea = false) }
            }
        }
        abrirCuenta()
        // El boton "Detener" de la notificacion fija detiene la medicion y deja de compartir la ubicacion.
        ServicioSegundoPlano.alDetener = {
            viewModelScope.launch {
                if (_sesion.value.activa) detenerSesion()
                if (ajustes.value.compartirUbicacion) fijarCompartirUbicacion(false)
                sincronizarServicio()
            }
        }
        // El servicio sigue lo que se necesita: medicion activa con "segundo plano" y/o ubicacion compartida.
        viewModelScope.launch {
            combine(
                ajustes.map { it.segundoPlano to it.compartirUbicacion }.distinctUntilChanged(),
                sesion.map { it.activa }.distinctUntilChanged()
            ) { _, _ -> Unit }.collect { sincronizarServicio() }
        }
        viewModelScope.launch { while (isActive) { delay(5_000); actualizarNotificacion() } }
        viewModelScope.launch { while (isActive) { delay(5_000); enviarUbicacionCompartida() } }
        viewModelScope.launch {
            while (isActive) {
                delay(if (_visible.value || ServicioSegundoPlano.activo) 5_000L else 20_000L)
                revisarAlertas()
            }
        }
        viewModelScope.launch {
            sonometro.bloques.collect { b ->
                val nivel = b.dbfs + ajustes.value.offsetCal
                _nivelVivo.value = nivel
                _saturadoVivo.value = b.saturado
                val m = _maxVivo.value
                if (m == null || nivel > m) _maxVivo.value = nivel
            }
        }
        viewModelScope.launch {
            ajustes.collect {
                gps.correccionGeoidal = it.correccionGeoidal
                sonometro.guardarAnillo = it.clipsAudio
            }
        }
        vigilarRed()
        // Respaldo diario en el celular y busqueda de versiones nuevas (sin molestar: una vez al abrir y cada 6 horas)
        viewModelScope.launch {
            delay(20_000)
            while (isActive) {
                try { respaldoDiarioSiToca() } catch (e: Exception) { /* nunca debe afectar a la medicion */ }
                delay(30 * 60_000L)
            }
        }
        viewModelScope.launch {
            delay(12_000)
            while (isActive) {
                if (ajustes.value.avisarActualizaciones) buscarActualizacion(manual = false)
                delay(6 * 3_600_000L)
            }
        }
        viewModelScope.launch {
            val a = repo.flujo.first()
            _formulario.update { it.copy(zonaEca = a.zonaEcaDefecto) }
            _servidor.update { it.copy(configurado = a.hayDestino) }
            refrescarPendientes()
        }
        // Reintento periodico de las mediciones que quedaron sin enviar.
        viewModelScope.launch {
            while (isActive) {
                delay(45_000)
                reintentarCuenta()
                if (ajustes.value.envioAutomatico) enviarPendientes(silencioso = true)
            }
        }
    }

    // ------------------------------------------------------------ conexion automatica

    private val _redDisponible = MutableStateFlow(true)
    /** Hay red (datos o wifi). Cuando vuelve, la cuenta se reconecta y la cola de pendientes se envia sola. */
    val redDisponible: StateFlow<Boolean> = _redDisponible.asStateFlow()
    private var redCallback: ConnectivityManager.NetworkCallback? = null

    private fun vigilarRed() {
        try {
            val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _redDisponible.value = true
                    viewModelScope.launch {
                        delay(1_500)              // la red recien conectada tarda un momento en dejar pasar datos
                        reintentarCuenta()
                        val a = ajustes.value
                        if (a.usaNube && _cuenta.value.tipo == EstadoCuentaTipo.CONECTADA) {
                            val r = Nube.probar(NubeConfig.de(a))
                            _servidor.update { it.copy(enLinea = r.ok, ultimoMensaje = r.mensaje) }
                        }
                        if (a.envioAutomatico) enviarPendientes(silencioso = true)
                        revisarAlertas()
                    }
                }
                override fun onLost(network: Network) {
                    _redDisponible.value = false
                    _servidor.update { it.copy(enLinea = false) }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            redCallback = cb
        } catch (e: Exception) {
            // sin permiso o sin servicio: queda el reintento periodico de cada 45 s
        }
    }

    // ------------------------------------------------------------ respaldo en el celular

    private suspend fun respaldoDiarioSiToca() {
        val a = ajustes.value
        if (!a.respaldoDiario || a.respaldoUltimo == RespaldoLocal.hoy()) return
        val lista = withContext(Dispatchers.IO) { db.mediciones().todas().first() }
        if (lista.isEmpty()) return
        val donde = RespaldoLocal.hacer(getApplication<Application>(), lista)
        if (donde != null) repo.guardar(ajustes.value.copy(respaldoUltimo = RespaldoLocal.hoy()))
    }

    /** Respaldo inmediato (boton "Respaldar ahora"). */
    fun respaldarAhora() = viewModelScope.launch {
        val lista = withContext(Dispatchers.IO) { db.mediciones().todas().first() }
        if (lista.isEmpty()) { avisar("Todavía no hay mediciones para respaldar."); return@launch }
        val donde = RespaldoLocal.hacer(getApplication<Application>(), lista)
        if (donde != null) {
            repo.guardar(ajustes.value.copy(respaldoUltimo = RespaldoLocal.hoy()))
            avisar("Respaldo guardado en $donde")
        } else avisar("No se pudo escribir el respaldo en este celular.")
    }

    /** Abre la hoja de compartir de Android con el respaldo (de ahi se elige Google Drive). */
    fun respaldoACompartir() = viewModelScope.launch {
        val lista = withContext(Dispatchers.IO) { db.mediciones().todas().first() }
        if (lista.isEmpty()) { avisar("Todavía no hay mediciones para respaldar."); return@launch }
        try { RespaldoLocal.compartir(getApplication<Application>(), lista) } catch (e: Exception) { avisar("No se pudo abrir el menú de compartir.") }
    }

    fun fijarClipsAudio(v: Boolean) = viewModelScope.launch { repo.guardar(ajustes.value.copy(clipsAudio = v)) }
    fun fijarRespaldoDiario(v: Boolean) = viewModelScope.launch { repo.guardar(ajustes.value.copy(respaldoDiario = v)) }
    fun fijarAvisarActualizaciones(v: Boolean) = viewModelScope.launch { repo.guardar(ajustes.value.copy(avisarActualizaciones = v)) }

    // ------------------------------------------------------------ actualizacion de la app

    private val _actualizacion = MutableStateFlow<EstadoActualizacion>(EstadoActualizacion.Nada)
    val actualizacion: StateFlow<EstadoActualizacion> = _actualizacion.asStateFlow()
    private var versionIgnorada = 0
    private var trabajoDescarga: Job? = null

    val versionApp: String get() = Actualizador.nombreActual(getApplication<Application>()) + " (" + Actualizador.versionActual(getApplication<Application>()) + ")"

    fun buscarActualizacion(manual: Boolean) = viewModelScope.launch {
        val actual = _actualizacion.value
        if (actual is EstadoActualizacion.Descargando || actual is EstadoActualizacion.Lista) return@launch
        if (manual) _actualizacion.value = EstadoActualizacion.Buscando
        try {
            val v = Actualizador.buscar(getApplication<Application>())
            if (v == null) {
                _actualizacion.value = if (manual) EstadoActualizacion.AlDia else EstadoActualizacion.Nada
            } else if (manual || v.versionCode != versionIgnorada) {
                _actualizacion.value = EstadoActualizacion.Disponible(v)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _actualizacion.value = if (manual) EstadoActualizacion.Error("No se pudo consultar: ${e.message ?: "sin conexión"}") else EstadoActualizacion.Nada
        }
    }

    fun descargarActualizacion() {
        val v = (_actualizacion.value as? EstadoActualizacion.Disponible)?.v ?: return
        _actualizacion.value = EstadoActualizacion.Descargando(v, 0f)
        trabajoDescarga = viewModelScope.launch {
            try {
                val ruta = Actualizador.descargar(getApplication<Application>(), v) { p ->
                    _actualizacion.value = EstadoActualizacion.Descargando(v, p)
                }
                _actualizacion.value = EstadoActualizacion.Lista(v, ruta)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _actualizacion.value = EstadoActualizacion.Error("Descarga fallida: ${e.message ?: "sin conexión"}")
            }
        }
    }

    fun instalarActualizacion() {
        val l = _actualizacion.value as? EstadoActualizacion.Lista ?: return
        val app = getApplication<Application>()
        if (!Actualizador.puedeInstalar(app)) {
            avisar("Active «Permitir desde esta fuente» para SONOMIN y vuelva a tocar Instalar.")
            Actualizador.pedirPermisoInstalar(app)
            return
        }
        try { Actualizador.instalar(app, l.ruta) } catch (e: Exception) { avisar("No se pudo abrir el instalador.") }
    }

    fun omitirActualizacion() {
        val v = (_actualizacion.value as? EstadoActualizacion.Disponible)?.v
        if (v != null) versionIgnorada = v.versionCode
        trabajoDescarga?.cancel()
        _actualizacion.value = EstadoActualizacion.Nada
    }

    fun cerrarEstadoActualizacion() { if (_actualizacion.value is EstadoActualizacion.Error || _actualizacion.value is EstadoActualizacion.AlDia) _actualizacion.value = EstadoActualizacion.Nada }

    fun avisar(texto: String) { _mensajes.tryEmit(texto) }

    // ------------------------------------------------------------ cuenta en la nube

    private fun aplicarCuenta(r: ResultadoCuenta, conectarAlAbrir: Boolean = true) {
        _cuenta.value = EstadoCuentaApp(r.estado, r.correo, r.mensaje, false, conectarAlAbrir)
        if (r.estado == EstadoCuentaTipo.CONECTADA) {
            _servidor.update { it.copy(enLinea = true, configurado = true, ultimoMensaje = r.mensaje) }
            enviarPendientes(silencioso = true)
        } else {
            _servidor.update { it.copy(enLinea = false) }
        }
    }

    /** Al abrir la app: restaura la sesión guardada (si la hay) sin pedir nada. Con mala señal no bloquea: pasa a SIN_RED. */
    private fun abrirCuenta() = viewModelScope.launch {
        val a = repo.flujo.first()
        val cfg = NubeConfig.de(a)
        val trabajo = viewModelScope.async { Nube.restaurar(cfg) }   // sigue aunque se agote la espera: no se pierde el token renovado
        val r = withTimeoutOrNull(9_000) { trabajo.await() }
        if (r == null) {
            _cuenta.value = EstadoCuentaApp(EstadoCuentaTipo.SIN_RED, a.nubeEmail, "Sin señal: se conectará sola cuando haya red.")
            launch {
                val tarde = trabajo.await()
                if (_cuenta.value.tipo == EstadoCuentaTipo.SIN_RED && tarde.estado != EstadoCuentaTipo.SIN_RED) aplicarCuenta(tarde)
            }
            return@launch
        }
        // Migración: versiones anteriores guardaban correo y contraseña en los ajustes. Se usan una vez y se borra la contraseña.
        if (r.estado == EstadoCuentaTipo.SIN_SESION && a.nubeEmail.isNotBlank() && a.nubePassword.isNotBlank()) {
            val e = Nube.entrar(cfg, a.nubeEmail, a.nubePassword, true)
            repo.guardar(a.copy(nubePassword = ""))
            if (e.ok) { aplicarCuenta(e); return@launch }
        } else if (a.nubePassword.isNotEmpty()) {
            repo.guardar(a.copy(nubePassword = ""))
        }
        aplicarCuenta(r)
    }

    /** Cada 45 s, si se abrió sin señal, vuelve a intentar renovar la sesión guardada. */
    private suspend fun reintentarCuenta() {
        if (_cuenta.value.tipo != EstadoCuentaTipo.SIN_RED) return
        val r = Nube.restaurar(NubeConfig.de(ajustes.value))
        if (r.estado != EstadoCuentaTipo.SIN_RED) aplicarCuenta(r)
    }

    fun entrarCuenta(correo: String, clave: String, conectarAlAbrir: Boolean) = viewModelScope.launch {
        if (_cuenta.value.ocupado) return@launch
        _cuenta.update { it.copy(ocupado = true, mensaje = "", conectarAlAbrir = conectarAlAbrir) }
        val r = Nube.entrar(NubeConfig.de(ajustes.value), correo, clave, conectarAlAbrir)
        if (r.ok) {
            val a = repo.flujo.first()
            repo.guardar(a.copy(nubeEmail = r.correo, nubePassword = ""))
        }
        aplicarCuenta(r, conectarAlAbrir)
    }

    /** Crea la cuenta de una persona nueva; queda pendiente de aprobación del administrador. */
    fun registrarCuenta(
        nombre: String, correo: String, clave: String, motivo: String,
        alTerminar: (ResultadoRegistro) -> Unit
    ) = viewModelScope.launch {
        if (_cuenta.value.ocupado) return@launch
        _cuenta.update { it.copy(ocupado = true, mensaje = "") }
        val r = Nube.registrar(NubeConfig.de(ajustes.value), nombre, correo, clave, motivo)
        _cuenta.update { it.copy(ocupado = false, correo = if (r.ok) correo.trim() else it.correo) }
        alTerminar(r)
    }

    fun salirCuenta() = viewModelScope.launch {
        Nube.cerrar(NubeConfig.de(ajustes.value))
        _cuenta.value = EstadoCuentaApp(EstadoCuentaTipo.SIN_SESION, ajustes.value.nubeEmail, "Sesión cerrada en este teléfono.")
        _servidor.update { it.copy(enLinea = false) }
    }

    fun fijarConectarAlAbrir(valor: Boolean) = viewModelScope.launch {
        Nube.fijarRecordar(valor)
        _cuenta.update { it.copy(conectarAlAbrir = valor) }
    }

    /** Seguir midiendo sin conexión; los envíos quedan en cola hasta iniciar sesión. */
    fun continuarSinConexion() {
        _cuenta.update { it.copy(tipo = EstadoCuentaTipo.OMITIDA, mensaje = "") }
    }

    /** Desde Más › Nube: volver a mostrar la pantalla de inicio de sesión. */
    fun pedirInicioSesion() {
        _cuenta.update { it.copy(tipo = EstadoCuentaTipo.SIN_SESION, mensaje = "") }
    }

    // ------------------------------------------------------------ microfono y GPS

    fun usarMicrofono(clave: String, activo: Boolean) {
        if (activo) consumidoresMic += clave else consumidoresMic -= clave
        if (consumidoresMic.isNotEmpty()) sonometro.iniciar(viewModelScope) else liberarMicSiLibre()
    }

    private fun liberarMicSiLibre() {
        if (consumidoresMic.isEmpty() && !_sesion.value.activa && !_calibracion.value.activa) {
            sonometro.detener(); _nivelVivo.value = null
        }
    }

    fun reiniciarMaximo() { _maxVivo.value = null }
    fun iniciarGps() = gps.iniciar()
    /** Con el servicio en segundo plano activo el GPS sigue encendido aunque se cierre la pantalla. */
    fun detenerGps() { if (!ServicioSegundoPlano.activo) gps.detener() }

    // ------------------------------------------------------------ segundo plano

    fun fijarVisible(v: Boolean) { _visible.value = v }

    fun fijarSegundoPlano(v: Boolean) = viewModelScope.launch { repo.guardar(ajustes.value.copy(segundoPlano = v)) }

    fun fijarPosicionCelular(p: String) = viewModelScope.launch { repo.guardar(ajustes.value.copy(posicionCelular = p)) }

    fun fijarCompartirUbicacion(v: Boolean) = viewModelScope.launch {
        repo.guardar(ajustes.value.copy(compartirUbicacion = v))
        val a = ajustes.value
        if (!v && a.usaNube) {
            // el tablero deja de mostrar este celular como "compartiendo"
            Nube.enviarVivo(NubeConfig.de(a), JSONObject().put("id", idDispositivo).put("midiendo", _sesion.value.activa)
                .put("compartiendo", false).put("ts", System.currentTimeMillis()))
        }
    }

    private fun textoServicio(): String {
        val g = gps.estado.value
        val gpsTxt = if (g.conSenal) "GPS ±${(g.precisionM ?: 0.0).f0()} m" else "sin GPS"
        val s = _sesion.value
        return if (s.activa) "${(_nivelVivo.value ?: 0.0).f1()} dB(A) · ${s.modo.etiqueta} · $gpsTxt" else "Ubicación compartida · $gpsTxt"
    }

    /** Enciende, actualiza o apaga el servicio en primer plano segun lo que se necesita. */
    private fun sincronizarServicio() {
        val medir = _sesion.value.activa && ajustes.value.segundoPlano
        val ubicacion = ajustes.value.compartirUbicacion
        servicioMedir = medir
        servicioUbicacion = ubicacion
        val ctx = getApplication<Application>()
        if (medir || ubicacion) {
            gps.iniciar()
            ServicioSegundoPlano.sincronizar(ctx, medir, ubicacion, textoServicio())
        } else {
            ServicioSegundoPlano.sincronizar(ctx, false, false, "")
            if (!_visible.value) gps.detener()
        }
    }

    private fun actualizarNotificacion() {
        if (!ServicioSegundoPlano.activo) return
        ServicioSegundoPlano.actualizarTexto(getApplication(), servicioMedir, servicioUbicacion, textoServicio())
    }

    /** Ubicacion sin medir: una fila en `vivo` con midiendo=false y compartiendo=true cada 5 s. */
    private suspend fun enviarUbicacionCompartida() {
        val a = ajustes.value
        if (!a.compartirUbicacion || _sesion.value.activa || !a.usaNube || _cuenta.value.tipo != EstadoCuentaTipo.CONECTADA) return
        val g = gps.estado.value
        if (!g.conSenal) return
        try {
        val cuerpo = JSONObject().apply {
            put("id", idDispositivo)
            put("dispositivo", nombreDispositivo)
            put("proyecto", proyectoActivo?.nombre ?: "")
            put("latitud", g.latitud)
            put("longitud", g.longitud)
            put("precision_m", g.precisionM ?: JSONObject.NULL)
            put("este", g.utm?.este ?: JSONObject.NULL)
            put("norte", g.utm?.norte ?: JSONObject.NULL)
            put("cota", g.cota)
            put("evaluador", a.evaluador)
            put("midiendo", false)
            put("compartiendo", true)
            put("posicion_celular", a.posicionCelular)
            put("ts", System.currentTimeMillis())
        }
        Nube.enviarVivo(NubeConfig.de(a), cuerpo)
        } catch (_: org.json.JSONException) {
            // valor no finito: se omite este envio
        }
    }

    // ------------------------------------------------------------ alertas del administrador

    /** Pregunta a la nube por alertas nuevas (cada 5 s con la app o el servicio activos). */
    private suspend fun revisarAlertas() {
        val a = ajustes.value
        if (!a.usaNube || _cuenta.value.tipo != EstadoCuentaTipo.CONECTADA) return
        val cfg = NubeConfig.de(a)
        val lista = Nube.misAlertas(cfg) ?: return
        val ctx = getApplication<Application>()
        // confirmaciones de lectura que no llegaron al servidor: se reintentan
        for (al in lista) {
            if (al.id in alertasLeidasLocal) {
                if (al.leida) alertasLeidasLocal.remove(al.id)
                else Nube.confirmarAlerta(cfg, al.id, true, nombreDispositivo)
            }
        }
        val porLeer = lista.filter { !it.leida && it.id !in alertasLeidasLocal }
        for (al in porLeer) {
            if (alertasAvisadas.add(al.id)) {
                if (!al.recibida) Nube.confirmarAlerta(cfg, al.id, false, nombreDispositivo)
                vibrar(if (al.urgente) 1200L else 400L)
                if (!_visible.value) NotificadorAlertas.mostrar(ctx, al)
            }
        }
        _alertas.value = porLeer
    }

    /** La persona pulso "Entendido": el tablero muestra la alerta como leida. */
    fun marcarAlertaLeida(id: String) {
        alertasLeidasLocal += id
        _alertas.update { l -> l.filter { it.id != id } }
        NotificadorAlertas.quitar(getApplication(), id)
        viewModelScope.launch {
            val a = ajustes.value
            if (a.usaNube) Nube.confirmarAlerta(NubeConfig.de(a), id, true, nombreDispositivo)
        }
    }

    // ------------------------------------------------------------ proyectos

    fun crearProyecto(p: Proyecto, activar: Boolean = true) = viewModelScope.launch {
        val id = withContext(Dispatchers.IO) { db.proyectos().insertar(p) }
        if (activar) repo.guardar(ajustes.value.copy(proyectoActivo = id))
        avisar("Proyecto \"${p.nombre}\" creado.")
    }

    fun actualizarProyecto(p: Proyecto) = viewModelScope.launch(Dispatchers.IO) { db.proyectos().actualizar(p) }

    fun activarProyecto(p: Proyecto) = viewModelScope.launch {
        repo.guardar(ajustes.value.copy(proyectoActivo = p.id, zonaEcaDefecto = p.zonaEca))
        _formulario.update { it.copy(zonaEca = p.zonaEca, punto = "") }
        avisar("Proyecto activo: ${p.nombre}")
    }

    fun eliminarProyecto(p: Proyecto) = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) { db.mediciones().cuentaProyecto(p.id) }
        if (n > 0) { avisar("El proyecto tiene $n mediciones: exporte o borrelas primero."); return@launch }
        withContext(Dispatchers.IO) { db.proyectos().eliminar(p) }
        if (ajustes.value.proyectoActivo == p.id) repo.guardar(ajustes.value.copy(proyectoActivo = 0))
    }

    /** Siguiente nombre correlativo de punto dentro del proyecto activo: P-01, P-02, ... */
    fun siguientePunto(): String {
        val pid = ajustes.value.proyectoActivo
        val usados = mediciones.value.filter { it.proyectoId == pid }
            .mapNotNull { Regex("^P-(\\d+)$").find(it.punto.trim())?.groupValues?.get(1)?.toIntOrNull() }
        val n = (usados.maxOrNull() ?: 0) + 1
        return "P-" + n.toString().padStart(2, '0')
    }

    // ------------------------------------------------------------ formulario

    fun editar(cambio: (Formulario) -> Formulario) = _formulario.update(cambio)

    fun seleccionarPunto(p: PuntoControl) = _formulario.update {
        it.copy(puntoId = p.id, punto = p.nombre, labor = p.labor, ambito = p.ambito, zonaEca = p.zonaEca, origen = OrigenPosicion.PUNTO)
    }

    fun fijarDuracion(s: Int) = viewModelScope.launch { repo.guardar(ajustes.value.copy(duracionS = s)) }
    fun fijarModo(m: ModoMedicion) = viewModelScope.launch { repo.guardar(ajustes.value.copy(modo = m.name)) }
    fun guardarAjustes(a: Ajustes) = viewModelScope.launch {
        repo.guardar(a)
        _servidor.update { it.copy(configurado = a.hayDestino) }
        avisar("Datos guardados.")
    }

    /** Motivo por el que aun no se puede medir, o null si todo esta listo. */
    fun impedimento(): String? {
        val f = _formulario.value
        if (ajustes.value.proyectoActivo == 0L) return "Cree o elija un proyecto en la pestaña Proyecto."
        if (f.punto.isBlank()) return "Indique el nombre del punto."
        when (f.origen) {
            OrigenPosicion.GPS -> if (!gps.estado.value.conSenal) return "Sin señal GPS. Use un punto de control o coordenada manual."
            OrigenPosicion.PUNTO -> if (puntos.value.none { it.id == f.puntoId }) return "Seleccione un punto de control."
            OrigenPosicion.MANUAL -> if (f.esteManual.aDouble() == null || f.norteManual.aDouble() == null || f.cotaManual.aDouble() == null)
                return "Complete Este, Norte y Cota."
        }
        val h = f.horasExposicion.aDouble()
        if (h == null || h <= 0 || h > 24) return "Horas de exposición: valor entre 0 y 24."
        return null
    }

    // ------------------------------------------------------------ medicion

    fun iniciarSesion() {
        impedimento()?.let { avisar(it); return }
        if (_sesion.value.activa) return
        val modo = ModoMedicion.de(ajustes.value.modo)
        sonometro.iniciar(viewModelScope)
        detenerSolicitado = false
        avisoSinSelloDado = false
        val recorridoId = UUID.randomUUID().toString().take(8)
        _sesion.value = EstadoSesion(
            activa = true, modo = modo, recorridoId = if (modo == ModoMedicion.PUNTUAL) "" else recorridoId,
            inicioMs = System.currentTimeMillis(),
            objetivoS = when (modo) {
                ModoMedicion.PUNTUAL, ModoMedicion.CONTINUO -> ajustes.value.duracionS.toDouble()
                ModoMedicion.RECORRIDO -> ajustes.value.intervaloTramoS.toDouble()
                ModoMedicion.JORNADA -> BLOQUE_JORNADA_MIN * 60.0
            }
        )
        iniciarLatidoVivo()
        trabajoSesion = viewModelScope.launch {
            when (modo) {
                ModoMedicion.PUNTUAL -> {
                    medirTramo(1, "", ajustes.value.duracionS.toDouble())
                    cerrarSesion()
                }
                ModoMedicion.RECORRIDO -> {
                    var i = 1
                    while (!detenerSolicitado && isActive) {
                        val ok = medirTramo(i, recorridoId, ajustes.value.intervaloTramoS.toDouble())
                        if (!ok) break
                        i++
                    }
                    cerrarSesion()
                }
                ModoMedicion.JORNADA -> {
                    var i = 1
                    while (!detenerSolicitado && isActive) {
                        val ok = medirTramo(i, recorridoId, BLOQUE_JORNADA_MIN * 60.0)
                        if (!ok) break
                        i++
                    }
                    cerrarSesion()
                }
                ModoMedicion.CONTINUO -> {
                    var i = 1
                    while (!detenerSolicitado && isActive) {
                        val ok = medirTramo(i, recorridoId, ajustes.value.duracionS.toDouble())
                        if (!ok) break
                        val espera = ajustes.value.intervaloMonitoreoMin * 60
                        for (s in espera downTo 1) {
                            if (detenerSolicitado) break
                            _sesion.update { it.copy(enPausa = true, segundosParaSiguiente = s) }
                            delay(1000)
                        }
                        _sesion.update { it.copy(enPausa = false, segundosParaSiguiente = 0) }
                        i++
                    }
                    cerrarSesion()
                }
            }
        }
    }

    fun detenerSesion() { detenerSolicitado = true }

    /**
     * Mide un tramo completo y lo guarda. Devuelve false si el tramo se corto tan pronto
     * que no alcanza el minimo de 3 s (se descarta).
     */
    private suspend fun medirTramo(secuencia: Int, recorridoId: String, duracionS: Double): Boolean {
        val objetivo = (duracionS * Sonometro.BLOQUES_POR_SEGUNDO).toInt().coerceAtLeast(8)
        val offset = ajustes.value.offsetCal
        val niveles = ArrayList<Double>(objetivo)
        val tercios = Espectro.Acumulador()
        // clip de audio (solo con permiso de la persona): se guarda el momento mas fuerte que pase el limite
        val clipsActivos = ajustes.value.clipsAudio
        var maxClip = Double.NEGATIVE_INFINITY
        var clipProgramadoEn = -1
        var clipMuestras: ShortArray? = null
        var saturados = 0
        val inicio = System.currentTimeMillis()
        val posInicio = gps.estado.value
        _sesion.update {
            it.copy(transcurridoS = 0.0, objetivoS = duracionS, leqParcial = 0.0, lmaxParcial = 0.0, saturados = 0)
        }
        val recolector = viewModelScope.launch {
            sonometro.bloques.collect { b ->
                val nivelB = b.dbfs + offset
                niveles += nivelB
                tercios.agregar(b.bandas)
                if (clipsActivos) {
                    if (nivelB >= Norma.LIMITE_OCUPACIONAL && nivelB > maxClip + 1.0) {
                        maxClip = nivelB
                        clipProgramadoEn = niveles.size + 4 * Sonometro.BLOQUES_POR_SEGUNDO   // 4 s despues del pico
                    }
                    if (clipProgramadoEn in 1..niveles.size) { clipMuestras = sonometro.ultimosSegundos(); clipProgramadoEn = -1 }
                }
                if (b.saturado) saturados++
                if (niveles.size % 4 == 0) {
                    _sesion.update {
                        it.copy(
                            transcurridoS = niveles.size / Sonometro.BLOQUES_POR_SEGUNDO.toDouble(),
                            leqParcial = Niveles.leq(niveles), lmaxParcial = niveles.max(), saturados = saturados
                        )
                    }
                }
            }
        }
        while (niveles.size < objetivo && !detenerSolicitado) {
            delay(150)
            if (!_sesion.value.activa) break
        }
        recolector.cancel()
        if (niveles.size < 3 * Sonometro.BLOQUES_POR_SEGUNDO) return false
        if (clipsActivos && clipProgramadoEn > 0) clipMuestras = sonometro.ultimosSegundos()

        val espectroTxt = tercios.niveles(offset)?.let { Espectro.aTexto(it) } ?: ""
        var m = construir(inicio, niveles, saturados, secuencia, recorridoId, posInicio, espectroTxt)
        clipMuestras?.let { muestras ->
            val ruta = withContext(Dispatchers.IO) { ClipAudio.guardar(getApplication<Application>(), m.uuid, muestras, Sonometro.FS) }
            m = m.copy(audioClip = ruta)
        }

        // Foto de evidencia con los datos impresos encima. Se toma ANTES de guardar la medicion
        // para que el reenvio automatico nunca envie una medicion sin su foto.
        if (ajustes.value.tomarFotos && camara.disponible && _visible.value) {   // con la pantalla apagada Android no deja usar la camara
            val ruta = camara.tomar(Camara.nombreFoto(m.punto))
            if (ruta != null) {
                // decodificar y recomprimir la foto es pesado: nunca en el hilo principal
                val lineas = lineasSello(m)
                val sellada = withContext(Dispatchers.IO) { Camara.sellar(ruta, lineas) }
                m = m.copy(fotos = ruta, fotoSellada = sellada)
                _sesion.update { it.copy(fotos = it.fotos + 1) }
                if (!sellada && !avisoSinSelloDado) {
                    avisoSinSelloDado = true
                    avisar("La foto se guardó sin rótulo de datos; la página mostrará los datos de la medición.")
                }
            }
        }
        val id = withContext(Dispatchers.IO) { db.mediciones().insertar(m) }
        val guardada = m.copy(id = id)

        _ultima.value = guardada
        _sesion.update { s ->
            val dosis = s.dosisPct + Norma.dosisPct(guardada.leq, guardada.duracionS / 3600.0)
            s.copy(
                tramos = s.tramos + 1,
                dosisPct = dosis,
                distanciaM = s.distanciaM + distanciaEntre(posInicio, gps.estado.value)
            )
        }
        vibrar(if (guardada.leq >= Norma.LIMITE_OCUPACIONAL) 500L else 90L)
        if (guardada.saturacionPct > 1.0)
            avisar("El micrófono saturó en ${guardada.saturacionPct.f0()} % del tramo: el nivel real puede ser mayor.")
        if (ajustes.value.envioAutomatico) enviar(guardada)
        return true
    }

    private fun cerrarSesion() {
        _sesion.update { it.copy(activa = false, enPausa = false) }
        trabajoVivo?.cancel()
        liberarMicSiLibre()
    }

    fun cerrarResultado() { _ultima.value = null }

    private fun lineasSello(m: Medicion): List<String> {
        val f = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(m.inicioMs))
        return listOf(
            "SONOMIN · ${m.proyecto}",
            "Punto ${m.punto}  ${m.labor}",
            "Leq ${m.leq.f1()} dB(A)   Lmax ${m.lmax.f1()}   ${m.duracionS.f0()} s",
            "E ${m.este?.f1() ?: "-"}  N ${m.norte?.f1() ?: "-"}  Cota ${m.cota?.f1() ?: "-"} (${m.zonaUtm})",
            "$f   ${m.ambito}   ${m.origenPosicion}",
            "${m.evaluador.ifBlank { "evaluador s/n" }} · ${if (m.calibrado) "calibrado ${m.offsetCal.f1()} dB" else "SIN CALIBRAR"}"
        )
    }

    private fun distanciaEntre(a: EstadoGps, b: EstadoGps): Double {
        val ua = a.utm; val ub = b.utm
        if (ua == null || ub == null || !a.conSenal || !b.conSenal) return 0.0
        val d = hypot(ub.este - ua.este, ub.norte - ua.norte)
        return if (d > 200) 0.0 else d      // salto de GPS: se descarta
    }

    private fun construir(
        inicio: Long, niveles: List<Double>, saturados: Int,
        secuencia: Int, recorridoId: String, pos: EstadoGps, espectro: String = ""
    ): Medicion {
        val f = _formulario.value
        val a = ajustes.value
        val proy = proyectoActivo
        var este: Double? = null; var norte: Double? = null; var cota: Double? = null
        var zona = ""; var tipoCota = ""; var precision: Double? = null; var lat: Double? = null; var lon: Double? = null
        when (f.origen) {
            OrigenPosicion.GPS -> {
                val g = if (gps.estado.value.conSenal) gps.estado.value else pos
                este = g.utm?.este; norte = g.utm?.norte; cota = g.cota; zona = g.utm?.etiquetaZona ?: ""
                tipoCota = g.tipoCota; precision = g.precisionM; lat = g.latitud; lon = g.longitud
            }
            OrigenPosicion.PUNTO -> puntos.value.firstOrNull { it.id == f.puntoId }?.let { p ->
                este = p.este; norte = p.norte; cota = p.cota; zona = "19S"; tipoCota = "topografica"
            }
            OrigenPosicion.MANUAL -> {
                este = f.esteManual.aDouble(); norte = f.norteManual.aDouble(); cota = f.cotaManual.aDouble()
                zona = "19S"; tipoCota = "manual"
            }
        }
        val modo = ModoMedicion.de(a.modo)
        val nombrePunto = when (modo) {
            ModoMedicion.RECORRIDO -> "${f.punto.trim()}-T${secuencia.toString().padStart(3, '0')}"
            ModoMedicion.JORNADA -> "${f.punto.trim()}-H${secuencia.toString().padStart(2, '0')}"
            ModoMedicion.CONTINUO -> "${f.punto.trim()}-M${secuencia.toString().padStart(3, '0')}"
            ModoMedicion.PUNTUAL -> f.punto.trim()
        }
        val serie = niveles.chunked(Sonometro.BLOQUES_POR_SEGUNDO).joinToString("|") { Niveles.leq(it).f1() }
        val medicion = Medicion(
            proyectoId = a.proyectoActivo,
            proyecto = proy?.nombre ?: "",
            modo = modo.name,
            recorridoId = recorridoId,
            secuencia = secuencia,
            inicioMs = inicio,
            duracionS = niveles.size / Sonometro.BLOQUES_POR_SEGUNDO.toDouble(),
            ambito = f.ambito,
            punto = nombrePunto,
            labor = f.labor.trim(),
            fuenteRuido = f.fuente.trim(),
            este = este, norte = norte, cota = cota, zonaUtm = zona,
            origenPosicion = f.origen.etiqueta.uppercase(),
            tipoCota = tipoCota,
            precisionM = precision, latitud = lat, longitud = lon,
            leq = Niveles.leq(niveles),
            lmax = niveles.max(),
            lmin = niveles.min(),
            l10 = Niveles.percentil(niveles, 10.0),
            l50 = Niveles.percentil(niveles, 50.0),
            l90 = Niveles.percentil(niveles, 90.0),
            offsetCal = a.offsetCal,
            calibrado = a.calibrado,
            bloquesSaturados = saturados,
            bloquesTotales = niveles.size,
            fuenteAudio = sonometro.fuenteDescripcion,
            zonaEca = f.zonaEca,
            horasExposicion = f.horasExposicion.aDouble() ?: 8.0,
            evaluador = a.evaluador,
            observacion = f.observacion.trim(),
            serie = serie,
            estacion = f.punto.trim(),
            fotoSellada = null,         // se completa al tomar la foto
            posicionCelular = a.posicionCelular,
            espectro = espectro
        )
        return medicion.copy(huella = Huella.de(medicion))      // huella de integridad SHA-256
    }

    // ------------------------------------------------------------ envio en tiempo real

    private fun iniciarLatidoVivo() {
        trabajoVivo?.cancel()
        trabajoVivo = viewModelScope.launch {
            try {
            while (isActive && _sesion.value.activa) {
                val a = ajustes.value
                if (a.hayDestino) try {
                    val s = _sesion.value
                    val g = gps.estado.value
                    val f = _formulario.value
                    // misma regla que la medicion: GPS, punto de control (interior mina) o coordenadas manuales
                    val pc = if (f.origen == OrigenPosicion.PUNTO) puntos.value.firstOrNull { it.id == f.puntoId } else null
                    val este: Double? = when (f.origen) { OrigenPosicion.GPS -> g.utm?.este; OrigenPosicion.PUNTO -> pc?.este; OrigenPosicion.MANUAL -> f.esteManual.aDouble() }
                    val norte: Double? = when (f.origen) { OrigenPosicion.GPS -> g.utm?.norte; OrigenPosicion.PUNTO -> pc?.norte; OrigenPosicion.MANUAL -> f.norteManual.aDouble() }
                    val cota: Double? = when (f.origen) { OrigenPosicion.GPS -> if (g.conSenal) g.cota else null; OrigenPosicion.PUNTO -> pc?.cota; OrigenPosicion.MANUAL -> f.cotaManual.aDouble() }
                    val conGps = f.origen == OrigenPosicion.GPS && g.conSenal
                    val cuerpo = JSONObject().apply {
                        put("id", idDispositivo)
                        put("dispositivo", nombreDispositivo)
                        put("proyecto", proyectoActivo?.nombre ?: "")
                        put("punto", f.punto)
                        put("ambito", f.ambito)
                        put("modo", s.modo.name)
                        put("inicio_ms", s.inicioMs)
                        put("nivel_dba", _nivelVivo.value ?: 0.0)
                        put("leq_parcial", s.leqParcial)
                        put("lmax_parcial", s.lmaxParcial)
                        put("transcurrido_s", s.transcurridoS)
                        put("objetivo_s", s.objetivoS)
                        put("tramos", s.tramos)
                        put("dosis_pct", s.dosisPct)
                        put("este", este ?: JSONObject.NULL)
                        put("norte", norte ?: JSONObject.NULL)
                        put("cota", cota ?: JSONObject.NULL)
                        put("latitud", if (conGps) g.latitud else JSONObject.NULL)
                        put("longitud", if (conGps) g.longitud else JSONObject.NULL)
                        put("precision_m", if (conGps) (g.precisionM ?: JSONObject.NULL) else JSONObject.NULL)
                        put("evaluador", a.evaluador)
                        put("calibrado", a.calibrado)
                        put("compartiendo", a.compartirUbicacion)
                        put("posicion_celular", a.posicionCelular)
                        put("ts", System.currentTimeMillis())
                    }
                    val ok = if (a.usaNube) Nube.enviarVivo(NubeConfig.de(a), cuerpo)
                             else Envio.enviarVivo(a.servidorUrl, a.servidorClave, cuerpo)
                    _servidor.update { it.copy(enLinea = ok, ultimoEnvioMs = if (ok) System.currentTimeMillis() else it.ultimoEnvioMs) }
                } catch (e: org.json.JSONException) {
                    // un valor no finito (NaN/infinito) no debe detener el latido: se omite este envio
                }
                delay(2000)
            }
            } finally {
                // al terminar o cancelar: el tablero debe dejar de mostrar "midiendo" (aunque la corrutina este cancelada)
                withContext(NonCancellable) { cerrarVivoEnNube() }
            }
        }
    }

    private suspend fun cerrarVivoEnNube() {
        val a = ajustes.value
        if (!a.usaNube) return
        Nube.enviarVivo(NubeConfig.de(a), JSONObject().put("id", idDispositivo).put("midiendo", false).put("ts", System.currentTimeMillis()))
    }

    /**
     * Entrega una medicion completa. En la nube: primero todas las fotos y luego la fila, y solo es "ok"
     * si TODO subio (si falla algo queda pendiente y se reintenta sin duplicar). Servidor local: como antes.
     */
    private suspend fun entregar(a: Ajustes, m: Medicion): ResultadoEnvio {
        if (a.usaNube) return Nube.entregar(NubeConfig.de(a), m, a.enviarFotos)
        val r = Envio.enviarMedicion(a.servidorUrl, a.servidorClave, m)
        if (r.ok && a.enviarFotos) m.fotosLista().forEach { Envio.enviarFoto(a.servidorUrl, a.servidorClave, m.uuid, it) }
        return r
    }

    private fun enviar(m: Medicion) = viewModelScope.launch {
        val a = ajustes.value
        if (!a.hayDestino) return@launch
        val r = entregar(a, m)
        if (r.ok) {
            withContext(Dispatchers.IO) { db.mediciones().marcarEnviada(m.id) }
            _servidor.update { it.copy(enLinea = true, ultimoMensaje = "Enviada ${m.punto}", ultimoEnvioMs = System.currentTimeMillis()) }
        } else {
            _servidor.update { it.copy(enLinea = false, ultimoMensaje = r.mensaje) }
        }
        refrescarPendientes()
    }

    fun enviarPendientes(silencioso: Boolean = false) = viewModelScope.launch {
        val a = ajustes.value
        if (!a.hayDestino) { if (!silencioso) avisar("Configure la nube o la dirección del servidor."); return@launch }
        val lista = withContext(Dispatchers.IO) { db.mediciones().pendientes() }
        if (lista.isEmpty()) { if (!silencioso) avisar("No hay mediciones pendientes."); refrescarPendientes(); return@launch }
        var ok = 0
        for (m in lista) {
            val r = entregar(a, m)
            if (r.ok) {
                withContext(Dispatchers.IO) { db.mediciones().marcarEnviada(m.id) }
                ok++
            } else {
                _servidor.update { it.copy(enLinea = false, ultimoMensaje = r.mensaje) }
                break
            }
        }
        refrescarPendientes()
        if (!silencioso || ok > 0) avisar("Enviadas $ok de ${lista.size} mediciones pendientes.")
    }

    /** Si se pasan `nuevos` (lo escrito en pantalla) se guardan primero y se prueba con ellos. */
    fun probarServidor(nuevos: Ajustes? = null) = viewModelScope.launch {
        if (nuevos != null) repo.guardar(nuevos)
        val a = nuevos ?: ajustes.value
        val r = if (a.usaNube) Nube.probar(NubeConfig.de(a)) else Envio.probar(a.servidorUrl, a.servidorClave)
        _servidor.update { it.copy(enLinea = r.ok, ultimoMensaje = r.mensaje, configurado = a.hayDestino) }
        avisar(if (r.ok) (if (a.usaNube) "Nube conectada." else "Servidor conectado.") else "No se pudo conectar: ${r.mensaje}")
    }

    private fun refrescarPendientes() = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) { db.mediciones().pendientes().size }
        _servidor.update { it.copy(pendientes = n) }
    }

    // ------------------------------------------------------------ datos

    fun eliminar(m: Medicion) = viewModelScope.launch(Dispatchers.IO) { db.mediciones().eliminar(m) }
    fun eliminarTodas() = viewModelScope.launch(Dispatchers.IO) { db.mediciones().eliminarTodas() }
    fun guardarPunto(p: PuntoControl) = viewModelScope.launch(Dispatchers.IO) { db.puntos().insertar(p) }
    fun eliminarPunto(p: PuntoControl) = viewModelScope.launch(Dispatchers.IO) { db.puntos().eliminar(p) }

    fun importarPuntos(texto: String) = viewModelScope.launch {
        val (lista, errores) = Exportador.leerPuntos(texto, ajustes.value.zonaEcaDefecto)
        withContext(Dispatchers.IO) { if (lista.isNotEmpty()) db.puntos().insertarVarios(lista) }
        avisar("Importados ${lista.size} puntos" + if (errores > 0) " · $errores filas con error" else "")
    }

    // ------------------------------------------------------------ calibracion

    fun calibrar(lecturaPatron: Double, patron: String) {
        if (_calibracion.value.activa) return
        sonometro.iniciar(viewModelScope)
        _calibracion.value = EstadoCalibracion(activa = true)
        viewModelScope.launch {
            val total = 10 * Sonometro.BLOQUES_POR_SEGUNDO
            val fs = ArrayList<Double>(total)
            val trabajo = viewModelScope.launch {
                sonometro.bloques.collect { b ->
                    fs += b.dbfs
                    _calibracion.value = EstadoCalibracion(activa = true, progreso = fs.size / total.toFloat())
                }
            }
            while (fs.size < total) delay(120)
            trabajo.cancel()
            val leqFs = Niveles.leq(fs)
            val offset = lecturaPatron - leqFs
            repo.guardar(ajustes.value.copy(offsetCal = offset, calibrado = true, fechaCalMs = System.currentTimeMillis(), patron = patron))
            _calibracion.value = EstadoCalibracion(activa = false, progreso = 1f, leqFsCapturado = leqFs)
            liberarMicSiLibre()
            avisar("Calibrado: ajuste ${offset.f2()} dB")
        }
    }

    fun ajusteManual(offset: Double, patron: String) = viewModelScope.launch {
        repo.guardar(ajustes.value.copy(offsetCal = offset, calibrado = true, fechaCalMs = System.currentTimeMillis(), patron = patron))
        avisar("Ajuste manual aplicado: ${offset.f2()} dB")
    }

    fun quitarCalibracion() = viewModelScope.launch {
        repo.guardar(ajustes.value.copy(offsetCal = 110.0, calibrado = false, fechaCalMs = 0L, patron = ""))
        avisar("Calibración eliminada; valores referenciales.")
    }

    // ------------------------------------------------------------ utilitarios

    private fun vibrar(ms: Long) {
        try {
            val ctx = getApplication<Application>()
            val v: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    override fun onCleared() {
        try { redCallback?.let { (getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } } catch (_: Exception) {}
        sonometro.detener()
        gps.detener()
        camara.detener()
        super.onCleared()
    }

    companion object {
        const val BLOQUE_JORNADA_MIN = 15    // la jornada se guarda en bloques de 15 minutos
    }
}
