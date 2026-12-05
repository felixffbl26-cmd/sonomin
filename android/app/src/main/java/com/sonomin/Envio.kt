package com.sonomin

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.DataOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ResultadoEnvio(val ok: Boolean, val mensaje: String)

/**
 * Cliente del servidor SONOMIN (tiempo real).
 * Todo va por HTTP con la clave en la cabecera X-Clave. Si no hay señal, la medicion
 * queda marcada como pendiente y se reintenta despues: nunca se pierde un dato.
 */
object Envio {
    private val formato = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private fun base(url: String): String {
        var u = url.trim().removeSuffix("/")
        if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u
    }

    fun json(m: Medicion): JSONObject = JSONObject().apply {
        put("uuid", m.uuid)
        put("proyecto", m.proyecto)
        put("proyecto_id", m.proyectoId)
        put("modo", m.modo)
        put("recorrido_id", m.recorridoId)
        put("secuencia", m.secuencia)
        put("fecha_hora", formato.format(Date(m.inicioMs)))
        put("inicio_ms", m.inicioMs)
        put("turno_eca", if (Norma.esDiurno(m.inicioMs)) "DIURNO" else "NOCTURNO")
        put("ambito", m.ambito)
        put("punto", m.punto)
        // estacion: punto base escrito por el operador, sin el sufijo -T001/-M001/-H01
        put("estacion", m.estacionBase)
        put("labor", m.labor)
        put("fuente_ruido", m.fuenteRuido)
        put("este", m.este ?: JSONObject.NULL)
        put("norte", m.norte ?: JSONObject.NULL)
        put("cota", m.cota ?: JSONObject.NULL)
        put("tipo_cota", m.tipoCota)
        put("zona_utm", m.zonaUtm)
        put("latitud", m.latitud ?: JSONObject.NULL)
        put("longitud", m.longitud ?: JSONObject.NULL)
        put("origen_posicion", m.origenPosicion)
        put("precision_m", m.precisionM ?: JSONObject.NULL)
        put("duracion_s", m.duracionS)
        put("leq_dba", m.leq)
        put("lmax_dba", m.lmax)
        put("lmin_dba", m.lmin)
        put("l10_dba", m.l10)
        put("l50_dba", m.l50)
        put("l90_dba", m.l90)
        put("zona_eca", m.zonaEca)
        put("limite_eca_dba", Norma.limiteEca(ZonaEca.de(m.zonaEca), m.inicioMs))
        put("limite_ocupacional_dba", Norma.LIMITE_OCUPACIONAL)
        put("tiempo_permitido_h", Norma.tiempoPermitidoH(m.leq))
        put("horas_exposicion", m.horasExposicion)
        put("dosis_pct", Norma.dosisPct(m.leq, m.horasExposicion))
        put("offset_cal_db", m.offsetCal)
        put("calibrado", m.calibrado)
        put("saturacion_pct", m.saturacionPct)
        put("fuente_audio", m.fuenteAudio)
        put("evaluador", m.evaluador)
        put("observacion", m.observacion)
        put("serie_1s", m.serie)
        put("fotos", m.fotosLista().size)
        put("foto_sellada", m.fotoSellada ?: JSONObject.NULL)
        put("posicion_celular", m.posicionCelular)
        put("espectro_tercios", m.espectro)
        put("huella_sha256", m.huella)
    }

    private suspend fun postJson(url: String, clave: String, ruta: String, cuerpo: String, msEspera: Int = 12000): ResultadoEnvio =
        withContext(Dispatchers.IO) {
            val destino = base(url)
            if (destino.isEmpty()) return@withContext ResultadoEnvio(false, "Servidor sin configurar")
            var con: HttpURLConnection? = null
            try {
                con = (URL("$destino$ruta").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = msEspera
                    readTimeout = msEspera
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("X-Clave", clave)
                }
                con.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
                val codigo = con.responseCode
                val respuesta = (if (codigo in 200..299) con.inputStream else con.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""
                if (codigo in 200..299) ResultadoEnvio(true, respuesta.take(200))
                else ResultadoEnvio(false, "HTTP $codigo ${respuesta.take(120)}")
            } catch (e: Exception) {
                ResultadoEnvio(false, e.message ?: "sin conexion")
            } finally {
                con?.disconnect()
            }
        }

    suspend fun probar(url: String, clave: String): ResultadoEnvio {
        val r = postJson(url, clave, "/api/ping", JSONObject().put("app", "SONOMIN").toString(), 8000)
        return if (r.ok) ResultadoEnvio(true, "Conectado con el servidor") else r
    }

    suspend fun enviarMedicion(url: String, clave: String, m: Medicion): ResultadoEnvio =
        postJson(url, clave, "/api/medicion", json(m).toString())

    /** Nivel en vivo mientras se mide: el tablero de la PC lo dibuja en tiempo real. */
    suspend fun enviarVivo(url: String, clave: String, cuerpo: JSONObject): Boolean {
        if (base(url).isEmpty()) return false
        val r = withTimeoutOrNull(4000L) { postJson(url, clave, "/api/vivo", cuerpo.toString(), 3500) }
        return r?.ok == true
    }

    /** Sube la foto de evidencia asociada a una medicion. */
    suspend fun enviarFoto(url: String, clave: String, uuid: String, ruta: String): Boolean = withContext(Dispatchers.IO) {
        val archivo = File(ruta)
        val destino = base(url)
        if (destino.isEmpty() || !archivo.exists()) return@withContext false
        var con: HttpURLConnection? = null
        try {
            val direccion = "$destino/api/foto?uuid=$uuid&nombre=${archivo.name}"
            con = (URL(direccion).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 30000
                doOutput = true
                setFixedLengthStreamingMode(archivo.length().toInt())
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("X-Clave", clave)
            }
            DataOutputStream(con.outputStream).use { salida ->
                archivo.inputStream().use { it.copyTo(salida) }
            }
            val ok = con.responseCode in 200..299
            if (!ok) Log.w("SONOMIN", "foto rechazada: ${con.responseCode}")
            ok
        } catch (e: Exception) {
            Log.w("SONOMIN", "no se pudo subir la foto: ${e.message}")
            false
        } finally {
            con?.disconnect()
        }
    }
}
