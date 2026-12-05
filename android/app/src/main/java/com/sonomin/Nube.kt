package com.sonomin

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.net.URLEncoder

/**
 * Datos de acceso a Supabase. La dirección y la clave pública vienen integradas en la app (NubeIntegrada);
 * los ajustes avanzados pueden reemplazarlas. La persona solo escribe su correo y contraseña al iniciar sesión,
 * y la contraseña nunca se guarda ni aparece en ningún registro.
 */
data class NubeConfig(val url: String, val anonKey: String) {
    /** URL base normalizada, sin barra final y con https:// si el usuario lo omitio. */
    val base: String
        get() {
            var u = url.trim().removeSuffix("/")
            if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            return u
        }

    override fun toString(): String = "NubeConfig(url=$url)"

    companion object {
        fun de(a: Ajustes) = NubeConfig(
            a.nubeUrl.trim().ifEmpty { NubeIntegrada.URL },
            a.nubeAnonKey.trim().ifEmpty { NubeIntegrada.ANON_KEY }
        )
    }
}

/** Estado de la cuenta de la persona en la nube. OMITIDA = eligió seguir sin conexión en esta apertura de la app. */
enum class EstadoCuentaTipo { INICIANDO, SIN_SESION, CONECTADA, SIN_RED, OMITIDA }

class ResultadoRegistro(val ok: Boolean, val mensaje: String, val confirmar: Boolean)

class ResultadoCuenta(val ok: Boolean, val mensaje: String, val correo: String, val estado: EstadoCuentaTipo)

/**
 * Cliente de Supabase (nube) segun SONOMIN_nube/CONTRATO.md.
 * Solo HttpURLConnection y org.json. Todas las funciones publicas devuelven un mensaje en
 * español claro y nunca lanzan excepciones de red. No se escribe ninguna contraseña ni token en el log.
 */
object Nube {
    private const val ETIQUETA = "SONOMIN"
    private val COLUMNAS_NUEVAS = listOf("posicion_celular", "espectro_tercios", "huella_sha256", "audio_clip")

    private class Sesion(val cfg: NubeConfig, val token: String, val refresh: String, val venceMs: Long, val correo: String)

    /** Resultado de renovar con el token guardado. Invalida = el servidor lo rechazó; SinRed = no se pudo preguntar. */
    private sealed class Renovacion {
        class Ok(val sesion: Sesion) : Renovacion()
        object SinRed : Renovacion()
        object Invalida : Renovacion()
    }
    private class Respuesta(val codigo: Int, val cuerpo: String)
    private class NubeError(val mensaje: String) : Exception(mensaje)

    private val candado = Mutex()
    private var sesion: Sesion? = null      // solo se toca dentro de candado
    private var recordada: CuentaGuardada? = null   // sesión del Keystore aún sin renovar (p. ej. sin red al abrir)
    private var recordar = true                     // ¿se guarda la sesión para conectar sola al abrir?
    @Volatile private var alVencerSesion: (() -> Unit)? = null

    /** El ViewModel se entera cuando el servidor rechaza para siempre la sesión guardada. */
    fun alVencer(fn: (() -> Unit)?) { alVencerSesion = fn }

    // ------------------------------------------------------------------ API publica

    /** Prueba de conexion con la sesion abierta: lectura de perfiles. Correcto solo con rol celular o admin. */
    suspend fun probar(cfg: NubeConfig): ResultadoEnvio {
        validar(cfg)?.let { return ResultadoEnvio(false, it) }
        return try {
            val r = pedir(cfg, "GET", "/rest/v1/perfiles?select=rol", emptyMap(), null, 15_000, 15_000)
            if (r.codigo !in 200..299) return ResultadoEnvio(false, errorHttp(r, "No se pudo leer el perfil"))
            val roles = ArrayList<String>()
            val arreglo = JSONArray(r.cuerpo)
            for (i in 0 until arreglo.length()) {
                val rol = arreglo.optJSONObject(i)?.optString("rol", "") ?: ""
                if (rol.isNotEmpty()) roles.add(rol)
            }
            when {
                roles.isEmpty() -> ResultadoEnvio(false,
                    "Su cuenta todavía no tiene rol. Pida al administrador que se lo asigne desde la pestaña Accesos del tablero.")
                roles.any { it == "celular" || it == "admin" } -> ResultadoEnvio(true, "Conectado a la nube (rol ${roles.joinToString("/")}).")
                else -> ResultadoEnvio(false,
                    "Rol insuficiente (${roles.joinToString("/")}): para enviar mediciones el usuario debe tener rol celular o admin.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultadoEnvio(false, traducir(e))
        }
    }

    /**
     * Entrega completa de una medicion: primero sube todas las fotos y despues inserta la fila.
     * Devuelve ok solo si TODO subio; si falla algo, la medicion queda pendiente y se reintenta
     * (fotos con x-upsert y fila con ignore-duplicates: repetir no duplica nada).
     */
    suspend fun entregar(cfg: NubeConfig, m: Medicion, subirFotos: Boolean): ResultadoEnvio {
        for (ruta in rutasLocales(m, subirFotos)) {
            val r = enviarFoto(cfg, m.uuid, ruta)
            if (!r.ok) return ResultadoEnvio(false, "Foto ${File(ruta).name}: ${r.mensaje}")
        }
        // El clip de audio es opcional: si el servidor aún no tiene su carpeta (falta el SQL v7) no bloquea el envío.
        if (m.audioClip.isNotBlank() && File(m.audioClip).exists()) {
            val r = enviarAudio(cfg, m.uuid, m.audioClip)
            if (!r.ok) return ResultadoEnvio(false, "Audio: ${r.mensaje}")
        }
        return enviarMedicion(cfg, m, subirFotos)
    }

    /** Sube el clip WAV al bucket `audios` como "<uuid>/<archivo>.wav". Los rechazos permanentes (sin bucket/permiso) se omiten. */
    suspend fun enviarAudio(cfg: NubeConfig, uuid: String, ruta: String): ResultadoEnvio {
        validar(cfg)?.let { return ResultadoEnvio(false, it) }
        return try {
            val archivo = File(ruta)
            if (!archivo.exists()) return ResultadoEnvio(true, "El clip ya no está en el celular")
            val bytes = withContext(Dispatchers.IO) { archivo.readBytes() }
            val r = pedir(
                cfg, "POST", "/storage/v1/object/audios/$uuid/${codificar(archivo.name)}",
                mapOf("x-upsert" to "true", "Content-Type" to "audio/wav"),
                bytes, 20_000, 60_000
            )
            when {
                r.codigo in 200..299 -> ResultadoEnvio(true, "Audio subido")
                r.codigo in 400..404 || r.codigo == 413 -> {
                    Log.w(ETIQUETA, "nube: audio omitido (HTTP ${r.codigo})")
                    ResultadoEnvio(true, "Audio omitido")
                }
                else -> ResultadoEnvio(false, errorHttp(r, "No se pudo subir el audio"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultadoEnvio(false, traducir(e))
        }
    }

    /** Inserta la fila en `mediciones` (upsert on_conflict=uuid, ignore-duplicates). No sube fotos. */
    suspend fun enviarMedicion(cfg: NubeConfig, m: Medicion, conFotos: Boolean = true): ResultadoEnvio {
        validar(cfg)?.let { return ResultadoEnvio(false, it) }
        return try {
            val cuerpo = Envio.json(m)
            cuerpo.remove("fecha_hora")          // columna generada desde inicio_ms: nunca se envia
            val rutas = JSONArray()
            if (conFotos) rutasLocales(m, true).map { rutaRemota(m.uuid, it) }.distinct().forEach { rutas.put(it) }
            cuerpo.put("fotos", rutas)
            if (m.audioClip.isNotBlank() && File(m.audioClip).exists()) cuerpo.put("audio_clip", "${m.uuid}/${File(m.audioClip).name}")
            val cabeceras = mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal", "Content-Type" to "application/json")
            var r = pedir(cfg, "POST", "/rest/v1/mediciones?on_conflict=uuid", cabeceras, cuerpo.toString().toByteArray(Charsets.UTF_8), 15_000, 20_000)
            // Si la base de datos aun no tiene alguna columna nueva (falta ejecutar el SQL v6 o v7) se reintenta sin ella:
            // un SQL pendiente nunca debe frenar el envio de las mediciones.
            var intentos = 0
            while (r.codigo == 400 && intentos < 6) {
                val col = Regex("'([a-z_0-9]+)' column").find(r.cuerpo)?.groupValues?.get(1)
                    ?: COLUMNAS_NUEVAS.firstOrNull { r.cuerpo.contains(it) && cuerpo.has(it) }
                    ?: break
                if (!cuerpo.has(col)) break
                cuerpo.remove(col)
                intentos++
                r = pedir(cfg, "POST", "/rest/v1/mediciones?on_conflict=uuid", cabeceras, cuerpo.toString().toByteArray(Charsets.UTF_8), 15_000, 20_000)
            }
            // 409 = ya existia esa medicion (uuid repetido): cuenta como entregada.
            if (r.codigo in 200..299 || r.codigo == 409) ResultadoEnvio(true, "Medición ${m.punto} enviada a la nube")
            else ResultadoEnvio(false, errorHttp(r, "No se pudo guardar la medición"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultadoEnvio(false, traducir(e))
        }
    }

    /** Sube una foto al bucket `fotos` como "<uuid>/<archivo>.jpg" (x-upsert: repetir es seguro). */
    suspend fun enviarFoto(cfg: NubeConfig, uuid: String, ruta: String): ResultadoEnvio {
        validar(cfg)?.let { return ResultadoEnvio(false, it) }
        return try {
            val archivo = File(ruta)
            if (!archivo.exists()) return ResultadoEnvio(false, "La foto ya no está en el celular")
            val bytes = withContext(Dispatchers.IO) { archivo.readBytes() }
            val r = pedir(
                cfg, "POST", "/storage/v1/object/fotos/$uuid/${codificar(archivo.name)}",
                mapOf("x-upsert" to "true", "Content-Type" to "image/jpeg"),
                bytes, 20_000, 45_000
            )
            if (r.codigo in 200..299) ResultadoEnvio(true, "Foto subida")
            else ResultadoEnvio(false, errorHttp(r, "No se pudo subir la foto"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(ETIQUETA, "nube: foto no subida (${e.javaClass.simpleName})")
            ResultadoEnvio(false, traducir(e))
        }
    }

    /**
     * Nivel en vivo: upsert de la fila de este celular (id = identificador del equipo; 'celular' si no viene) con merge-duplicates. El cuerpo puede traer solo
     * `midiendo=false` para el cierre. Si no trae `midiendo`, se envia true.
     */
    suspend fun enviarVivo(cfg: NubeConfig, cuerpo: JSONObject): Boolean {
        if (validar(cfg) != null) return false
        val r = try {
            withTimeoutOrNull(5_000L) {
                if (!cuerpo.has("id")) cuerpo.put("id", "celular")
                if (!cuerpo.has("midiendo")) cuerpo.put("midiendo", true)
                val cabeceras = mapOf("Prefer" to "resolution=merge-duplicates,return=minimal", "Content-Type" to "application/json")
                var res = pedir(cfg, "POST", "/rest/v1/vivo?on_conflict=id", cabeceras, cuerpo.toString().toByteArray(Charsets.UTF_8), 3_500, 3_500)
                if (res.codigo == 400 && (res.cuerpo.contains("compartiendo") || res.cuerpo.contains("posicion_celular"))) {
                    // la base de datos aun no tiene las columnas nuevas (falta ejecutar el SQL v6): se envia sin ellas
                    cuerpo.remove("compartiendo"); cuerpo.remove("posicion_celular")
                    res = pedir(cfg, "POST", "/rest/v1/vivo?on_conflict=id", cabeceras, cuerpo.toString().toByteArray(Charsets.UTF_8), 3_500, 3_500)
                }
                res
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return r != null && r.codigo in 200..299
    }

    // ------------------------------------------------------------------ alertas del administrador

    /**
     * Alertas vigentes dirigidas a esta persona (todos, su proyecto o ella). La función `mis_alertas` de la base
     * de datos aplica los permisos. Devuelve null si no hay conexión o la función aun no existe.
     */
    suspend fun misAlertas(cfg: NubeConfig): List<AlertaApp>? {
        if (validar(cfg) != null) return null
        return try {
            val r = withTimeoutOrNull(9_000L) {
                pedir(cfg, "POST", "/rest/v1/rpc/mis_alertas", mapOf("Content-Type" to "application/json"), "{}".toByteArray(Charsets.UTF_8), 5_000, 6_000)
            } ?: return null
            if (r.codigo !in 200..299) return null
            val arr = JSONArray(r.cuerpo)
            val lista = ArrayList<AlertaApp>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val creado = try { java.time.OffsetDateTime.parse(o.optString("creado")).toInstant().toEpochMilli() } catch (e: Exception) { System.currentTimeMillis() }
                lista += AlertaApp(
                    id = o.getString("id"),
                    titulo = o.optString("titulo"),
                    mensaje = o.optString("mensaje"),
                    nivel = o.optString("nivel", "ADVERTENCIA"),
                    creadoMs = creado,
                    autor = if (o.isNull("autor")) "" else o.optString("autor"),
                    recibida = !o.isNull("recibida"),
                    leida = !o.isNull("leida")
                )
            }
            lista
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** Avisa al tablero que esta persona recibió (leida=false) o confirmó (leida=true) la alerta. */
    suspend fun confirmarAlerta(cfg: NubeConfig, id: String, leida: Boolean, dispositivo: String): Boolean {
        if (validar(cfg) != null) return false
        return try {
            val cuerpo = JSONObject().put("p_alerta", id).put("p_leida", leida).put("p_dispositivo", dispositivo)
            val r = withTimeoutOrNull(9_000L) {
                pedir(cfg, "POST", "/rest/v1/rpc/alerta_confirmar", mapOf("Content-Type" to "application/json"), cuerpo.toString().toByteArray(Charsets.UTF_8), 5_000, 6_000)
            }
            r != null && r.codigo in 200..299
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------------ fotos

    /** Fotos de la medicion que existen en el celular (las borradas no se pueden subir nunca: no bloquean). */
    private fun rutasLocales(m: Medicion, subirFotos: Boolean): List<String> =
        if (!subirFotos) emptyList() else m.fotosLista().filter { File(it).exists() }

    private fun rutaRemota(uuid: String, ruta: String): String = "$uuid/${File(ruta).name}"

    private fun codificar(nombre: String): String = URLEncoder.encode(nombre, "UTF-8").replace("+", "%20")

    // ------------------------------------------------------------------ sesion

    private fun validar(cfg: NubeConfig): String? = when {
        cfg.base.isEmpty() -> "Falta la URL del proyecto de Supabase."
        cfg.anonKey.isEmpty() -> "Falta la clave anon de Supabase."
        else -> null
    }

    /**
     * Token vigente. `rechazado` es el token que acaba de recibir 401: se descarta y se renueva,
     * salvo que otra llamada ya lo haya renovado. Sin `rechazado`, se usa el cache hasta
     * expires_in - 60 s y despues se renueva con el token guardado. Sin sesión no hay forma de entrar sola:
     * la persona debe iniciar sesión.
     */
    private suspend fun token(cfg: NubeConfig, rechazado: String?): String = candado.withLock {
        val actual = sesion?.takeIf { it.cfg == cfg }
        if (actual != null) {
            if (rechazado == null && System.currentTimeMillis() < actual.venceMs) return@withLock actual.token
            if (rechazado != null && actual.token != rechazado) return@withLock actual.token
        }
        val refresh = actual?.refresh?.takeIf { it.isNotEmpty() } ?: recordada?.refresh ?: ""
        val correo = actual?.correo?.takeIf { it.isNotEmpty() } ?: recordada?.correo ?: ""
        if (refresh.isEmpty()) throw NubeError("Inicie sesión con su cuenta para enviar los datos a la nube.")
        when (val r = refrescar(cfg, refresh, correo)) {
            is Renovacion.SinRed -> throw NubeError("Sin red: no se pudo renovar la sesión. Se reintentará sola.")
            is Renovacion.Invalida -> {
                sesion = null
                recordada = null
                borrarGuardada()
                alVencerSesion?.invoke()
                throw NubeError("La sesión venció o fue cerrada. Inicie sesión de nuevo.")
            }
            is Renovacion.Ok -> {
                sesion = r.sesion
                recordada = null
                recordarSesion(r.sesion)
                r.sesion.token
            }
        }
    }

    private suspend fun iniciarSesion(cfg: NubeConfig, correo: String, clave: String): Sesion {
        val cuerpo = JSONObject().put("email", correo).put("password", clave).toString().toByteArray(Charsets.UTF_8)
        val r = llamar("POST", "${cfg.base}/auth/v1/token?grant_type=password", cabecerasBase(cfg), cuerpo, 10_000, 15_000)
        if (r.codigo !in 200..299) throw errorLogin(r)
        return leerSesion(cfg, r, "", correo)
    }

    /**
     * Renueva la sesión con el token guardado. Invalida = el servidor lo rechazó (vencido, revocado o cuenta
     * eliminada): hay que iniciar sesión de nuevo. SinRed = no se pudo preguntar: la sesión se conserva.
     */
    private suspend fun refrescar(cfg: NubeConfig, refresh: String, correo: String): Renovacion {
        return try {
            val cuerpo = JSONObject().put("refresh_token", refresh).toString().toByteArray(Charsets.UTF_8)
            val r = llamar("POST", "${cfg.base}/auth/v1/token?grant_type=refresh_token", cabecerasBase(cfg), cuerpo, 10_000, 15_000)
            when {
                r.codigo >= 500 || r.codigo == 429 -> Renovacion.SinRed
                r.codigo !in 200..299 -> Renovacion.Invalida
                else -> Renovacion.Ok(leerSesion(cfg, r, refresh, correo))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Renovacion.SinRed
        }
    }

    private fun leerSesion(cfg: NubeConfig, r: Respuesta, refreshAnterior: String, correoAnterior: String): Sesion {
        val j = JSONObject(r.cuerpo)
        val acceso = j.optString("access_token", "")
        if (acceso.isEmpty()) throw NubeError("Supabase no devolvió una sesión válida.")
        val expiraS = j.optLong("expires_in", 3600L)
        val vence = System.currentTimeMillis() + (expiraS - 60L).coerceAtLeast(0L) * 1000L
        val correo = j.optJSONObject("user")?.optString("email", "")?.takeIf { it.isNotEmpty() } ?: correoAnterior
        return Sesion(cfg, acceso, j.optString("refresh_token", refreshAnterior), vence, correo)
    }

    /** Guarda cifrado el token nuevo (Supabase rota el token en cada renovación). */
    private suspend fun recordarSesion(s: Sesion) {
        if (recordar) withContext(Dispatchers.IO) { CuentaSegura.guardar(s.correo, s.refresh) }
    }

    private suspend fun borrarGuardada() = withContext(Dispatchers.IO) { CuentaSegura.borrar() }

    // ------------------------------------------------------------------ cuenta de la persona

    /** ¿Hay una sesión (viva o recordada) para enviar datos? */
    suspend fun haySesion(): Boolean = candado.withLock { sesion != null || recordada != null }

    /**
     * Al abrir la app: busca la sesión guardada y la renueva sin pedir nada. SIN_RED deja la sesión guardada
     * para renovarla cuando vuelva la señal (la app sigue midiendo y encola los envíos).
     */
    suspend fun restaurar(cfg: NubeConfig): ResultadoCuenta = candado.withLock {
        val guardada = recordada
            ?: sesion?.let { CuentaGuardada(it.correo, it.refresh) }
            ?: withContext(Dispatchers.IO) { CuentaSegura.leer() }
        if (guardada == null) return@withLock ResultadoCuenta(false, "", "", EstadoCuentaTipo.SIN_SESION)
        recordar = true
        when (val r = refrescar(cfg, guardada.refresh, guardada.correo)) {
            is Renovacion.SinRed -> {
                recordada = guardada
                ResultadoCuenta(false, "Sin red: se conectará sola cuando haya señal.", guardada.correo, EstadoCuentaTipo.SIN_RED)
            }
            is Renovacion.Invalida -> {
                sesion = null
                recordada = null
                borrarGuardada()
                ResultadoCuenta(false, "La sesión guardada venció. Inicie sesión de nuevo.", guardada.correo, EstadoCuentaTipo.SIN_SESION)
            }
            is Renovacion.Ok -> {
                sesion = r.sesion
                recordada = null
                recordarSesion(r.sesion)
                ResultadoCuenta(true, "Sesión restaurada.", r.sesion.correo, EstadoCuentaTipo.CONECTADA)
            }
        }
    }

    /** Inicio de sesión con la cuenta ya registrada de la persona. Solo entra quien tiene rol celular o admin. */
    suspend fun entrar(cfg: NubeConfig, correo: String, clave: String, recordarEnKeystore: Boolean): ResultadoCuenta {
        validar(cfg)?.let { return ResultadoCuenta(false, it, correo, EstadoCuentaTipo.SIN_SESION) }
        val c = correo.trim()
        if (c.isEmpty() || clave.isEmpty()) return ResultadoCuenta(false, "Escriba su correo y su contraseña.", c, EstadoCuentaTipo.SIN_SESION)
        return try {
            val nueva = iniciarSesion(cfg, c, clave)
            candado.withLock {
                sesion = nueva
                recordada = null
                recordar = recordarEnKeystore
            }
            val p = probar(cfg)
            if (!p.ok) {
                cerrar(cfg)
                return ResultadoCuenta(false, p.mensaje, c, EstadoCuentaTipo.SIN_SESION)
            }
            withContext(Dispatchers.IO) {
                if (recordarEnKeystore) CuentaSegura.guardar(nueva.correo.ifEmpty { c }, nueva.refresh) else CuentaSegura.borrar()
            }
            ResultadoCuenta(true, p.mensaje, nueva.correo.ifEmpty { c }, EstadoCuentaTipo.CONECTADA)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultadoCuenta(false, traducir(e), c, EstadoCuentaTipo.SIN_SESION)
        }
    }

    private val CORREO_VALIDO = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

    /**
     * Crea la cuenta de una persona nueva (igual que «Solicitar acceso» del tablero web). La cuenta queda SIN rol:
     * no puede enviar ni ver datos hasta que el administrador la apruebe en la pestaña Accesos del tablero.
     * No deja ninguna sesión abierta en el teléfono.
     */
    suspend fun registrar(cfg: NubeConfig, nombre: String, correo: String, clave: String, motivo: String): ResultadoRegistro {
        validar(cfg)?.let { return ResultadoRegistro(false, it, false) }
        val c = correo.trim()
        if (nombre.isBlank()) return ResultadoRegistro(false, "Escriba su nombre y cargo.", false)
        if (!CORREO_VALIDO.matches(c)) return ResultadoRegistro(false, "Escriba un correo válido.", false)
        if (clave.length < 8) return ResultadoRegistro(false, "La contraseña debe tener al menos 8 caracteres.", false)
        return try {
            val cuerpo = JSONObject()
                .put("email", c).put("password", clave)
                .put("data", JSONObject().put("nombre", nombre.trim()).put("motivo", motivo.trim()))
                .toString().toByteArray(Charsets.UTF_8)
            val r = llamar("POST", "${cfg.base}/auth/v1/signup", cabecerasBase(cfg), cuerpo, 10_000, 15_000)
            if (r.codigo !in 200..299) throw errorRegistro(r)
            val j = JSONObject(r.cuerpo)
            val usuario = j.optJSONObject("user") ?: j
            // Con la confirmación de correo activa, un correo ya registrado vuelve como usuario sin identidades.
            val identidades = usuario.optJSONArray("identities")
            if (identidades != null && identidades.length() == 0)
                return ResultadoRegistro(false, "Ese correo ya tiene una cuenta. Use «Entrar», o pida al administrador que apruebe su acceso.", false)
            val acceso = j.optString("access_token", "")
            if (acceso.isNotEmpty()) {
                // Sin confirmación de correo el servidor abre sesión: se cierra al instante, la app no la guarda.
                try {
                    llamar(
                        "POST", "${cfg.base}/auth/v1/logout?scope=local",
                        mapOf("apikey" to cfg.anonKey, "Authorization" to "Bearer $acceso"), null, 5_000, 8_000
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // no importa: la sesión nunca se guardó
                }
                ResultadoRegistro(true, "Solicitud enviada. Cuando el administrador apruebe su acceso podrá entrar con su correo y contraseña.", false)
            } else {
                ResultadoRegistro(
                    true,
                    "Cuenta creada. Revise su correo (también spam) y toque el enlace para confirmarla. " +
                        "Después el administrador debe aprobar su acceso; cuando lo haga podrá entrar.",
                    true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultadoRegistro(false, traducir(e), false)
        }
    }

    /** Activa o desactiva «conectar automáticamente al abrir» con la sesión que ya está abierta. */
    suspend fun fijarRecordar(valor: Boolean) {
        val s = candado.withLock { recordar = valor; sesion }
        withContext(Dispatchers.IO) {
            if (valor && s != null) CuentaSegura.guardar(s.correo, s.refresh)
            if (!valor) CuentaSegura.borrar()
        }
    }

    /** Cierra la sesión en el servidor (solo este teléfono) y borra lo guardado. */
    suspend fun cerrar(cfg: NubeConfig) {
        val s = candado.withLock {
            val anterior = sesion
            sesion = null
            recordada = null
            anterior
        }
        borrarGuardada()
        if (s != null) {
            try {
                llamar(
                    "POST", "${cfg.base}/auth/v1/logout?scope=local",
                    mapOf("apikey" to cfg.anonKey, "Authorization" to "Bearer ${s.token}"), null, 5_000, 8_000
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // sin red: igual queda cerrada en este teléfono
            }
        }
    }

    private fun cabecerasBase(cfg: NubeConfig): Map<String, String> =
        mapOf("apikey" to cfg.anonKey, "Content-Type" to "application/json")

    // ------------------------------------------------------------------ HTTP

    /** Peticion con sesion; ante 401 borra el token, reloguea y reintenta UNA vez. */
    private suspend fun pedir(
        cfg: NubeConfig, metodo: String, ruta: String, extra: Map<String, String>,
        cuerpo: ByteArray?, conectarMs: Int, leerMs: Int
    ): Respuesta {
        val direccion = "${cfg.base}$ruta"
        var tk = token(cfg, null)
        var r = llamar(metodo, direccion, cabecerasConSesion(cfg, tk, extra), cuerpo, conectarMs, leerMs)
        if (esFalloDeSesion(r)) {
            tk = token(cfg, tk)
            r = llamar(metodo, direccion, cabecerasConSesion(cfg, tk, extra), cuerpo, conectarMs, leerMs)
        }
        return r
    }

    private fun cabecerasConSesion(cfg: NubeConfig, token: String, extra: Map<String, String>): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["apikey"] = cfg.anonKey
        h["Authorization"] = "Bearer $token"
        h.putAll(extra)
        return h
    }

    /** 401, o el 400 con que Storage informa un JWT vencido (dice "InvalidJWT" / "exp" claim timestamp check failed). */
    private fun esFalloDeSesion(r: Respuesta): Boolean =
        r.codigo == 401 || (r.codigo == 400 && (r.cuerpo.contains("jwt", ignoreCase = true) || r.cuerpo.contains("claim", ignoreCase = true)))

    private suspend fun llamar(
        metodo: String, direccion: String, cabeceras: Map<String, String>,
        cuerpo: ByteArray?, conectarMs: Int, leerMs: Int
    ): Respuesta = withContext(Dispatchers.IO) { ejecutar(metodo, direccion, cabeceras, cuerpo, conectarMs, leerMs) }

    /** Bloqueante: llamar siempre desde Dispatchers.IO. */
    private fun ejecutar(
        metodo: String, direccion: String, cabeceras: Map<String, String>,
        cuerpo: ByteArray?, conectarMs: Int, leerMs: Int
    ): Respuesta {
        val con = URL(direccion).openConnection() as HttpURLConnection
        try {
            con.requestMethod = metodo
            con.connectTimeout = conectarMs
            con.readTimeout = leerMs
            con.useCaches = false
            for ((clave, valor) in cabeceras) con.setRequestProperty(clave, valor)
            if (cuerpo != null) {
                con.doOutput = true
                con.setFixedLengthStreamingMode(cuerpo.size)
                con.outputStream.use { it.write(cuerpo) }
            }
            val codigo = con.responseCode
            val flujo = if (codigo in 200..299) con.inputStream else con.errorStream
            val texto = flujo?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Respuesta(codigo, texto)
        } finally {
            con.disconnect()
        }
    }

    // ------------------------------------------------------------------ mensajes de error

    private fun errorLogin(r: Respuesta): NubeError {
        val t = r.cuerpo.lowercase()
        val mensaje = when {
            "email not confirmed" in t || "email_not_confirmed" in t ->
                "Falta confirmar su correo: abra el mensaje que le llegó (revise también spam) y toque el enlace. Después podrá entrar."
            "invalid login credentials" in t || "invalid_credentials" in t || "invalid_grant" in t ->
                "Credenciales inválidas: revise el correo y la contraseña."
            "api key" in t || "apikey" in t -> "La clave anon no es válida: copie de nuevo la clave anon public del proyecto."
            r.codigo == 404 -> "No se encontró el proyecto: revise la URL."
            r.codigo == 429 -> "Demasiados intentos seguidos. Espere un minuto y vuelva a probar."
            r.codigo >= 500 -> "Supabase no está respondiendo (HTTP ${r.codigo}). Intente en unos minutos."
            else -> "No se pudo iniciar sesión (HTTP ${r.codigo})."
        }
        return NubeError(mensaje)
    }

    private fun errorRegistro(r: Respuesta): NubeError {
        val t = r.cuerpo.lowercase()
        val mensaje = when {
            "already registered" in t || "already exists" in t || "user_already_exists" in t ->
                "Ese correo ya tiene una cuenta. Use «Entrar», o pida al administrador que apruebe su acceso."
            "weak_password" in t || "password" in t -> "La contraseña debe tener al menos 8 caracteres."
            "signups not allowed" in t || "signup is disabled" in t || "signup_disabled" in t ->
                "El registro está cerrado. Pida al administrador que le cree una cuenta."
            "over_email_send_rate_limit" in t || r.codigo == 429 -> "Demasiados intentos seguidos. Espere unos minutos y vuelva a probar."
            "validate email" in t || "invalid format" in t || "email_address_invalid" in t -> "Ese correo no es válido. Revíselo."
            r.codigo == 404 -> "No se encontró el proyecto: revise la URL."
            r.codigo >= 500 -> "Supabase no está respondiendo (HTTP ${r.codigo}). Intente en unos minutos."
            else -> "No se pudo crear la cuenta (HTTP ${r.codigo})."
        }
        return NubeError(mensaje)
    }

    private fun errorHttp(r: Respuesta, que: String): String {
        val t = r.cuerpo.lowercase()
        return when {
            r.codigo == 401 -> "$que: la sesión fue rechazada (HTTP 401). Cierre sesión y vuelva a entrar."
            r.codigo == 403 || "row-level security" in t ->
                "$que: rol insuficiente. El usuario debe tener rol celular o admin en la tabla perfiles."
            r.codigo == 404 -> "$que: no se encontró la tabla o el bucket. ¿Se ejecutó el esquema.sql en Supabase?"
            "pgrst204" in t || ("column" in t && "schema cache" in t) ->
                "$que: a la tabla mediciones le faltan columnas nuevas (estacion, foto_sellada). Aplique el esquema v5 en Supabase."
            r.codigo == 429 -> "$que: demasiadas peticiones, se reintentará."
            r.codigo >= 500 -> "$que: Supabase no responde (HTTP ${r.codigo})."
            else -> "$que (HTTP ${r.codigo}) ${r.cuerpo.take(120)}".trim()
        }
    }

    private fun traducir(e: Exception): String = when (e) {
        is NubeError -> e.mensaje
        is MalformedURLException, is IllegalArgumentException -> "La URL del proyecto no es válida."
        is javax.net.ssl.SSLException -> "No se pudo establecer la conexión segura con Supabase. Revise la URL y la fecha/hora del celular."
        is IOException -> "Sin red: no se pudo contactar a Supabase. Revise internet y la URL."
        is JSONException -> "Supabase respondió algo inesperado. Revise la URL del proyecto."
        else -> "Error inesperado (${e.javaClass.simpleName})."
    }
}

/** La nube viene integrada en la app (NubeIntegrada) y tiene prioridad; el servidor local solo se usa si no hay nube. */
val Ajustes.usaNube: Boolean get() = nubeUrl.isNotBlank() || NubeIntegrada.URL.isNotBlank()
val Ajustes.hayDestino: Boolean get() = usaNube || servidorUrl.isNotBlank()
