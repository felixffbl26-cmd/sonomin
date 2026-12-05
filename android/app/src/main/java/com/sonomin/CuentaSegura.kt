package com.sonomin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class CuentaGuardada(val correo: String, val refresh: String)

/**
 * Sesión guardada de forma cifrada con el Keystore de Android (AES-256-GCM; la llave no sale del chip de seguridad).
 * Solo se guarda el correo y el token de renovación, nunca la contraseña. Si la persona desactiva
 * «conectar automáticamente al abrir», no se guarda nada.
 */
object CuentaSegura {
    private const val ALIAS = "sonomin_cuenta"
    private const val PREFS = "sonomin_cuenta"
    private const val K_CORREO = "c"
    private const val K_REFRESH = "r"

    @Volatile private var contexto: Context? = null

    fun iniciar(c: Context) {
        contexto = c.applicationContext
    }

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun cifrar(texto: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, llave())
        val datos = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(datos, Base64.NO_WRAP)
    }

    private fun descifrar(texto: String): String? {
        val partes = texto.split(":")
        if (partes.size != 2) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, Base64.decode(partes[0], Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(partes[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }

    private fun prefs() = contexto?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun leer(): CuentaGuardada? = try {
        val p = prefs()
        val correo = p?.getString(K_CORREO, null)?.let { descifrar(it) }
        val refresh = p?.getString(K_REFRESH, null)?.let { descifrar(it) }
        if (!correo.isNullOrEmpty() && !refresh.isNullOrEmpty()) CuentaGuardada(correo, refresh) else null
    } catch (e: Exception) {
        null    // llave invalidada o datos dañados: se pedirá iniciar sesión de nuevo
    }

    fun guardar(correo: String, refresh: String) {
        try {
            prefs()?.edit()?.putString(K_CORREO, cifrar(correo))?.putString(K_REFRESH, cifrar(refresh))?.apply()
        } catch (e: Exception) {
            // sin Keystore: la sesión vive solo mientras la app está abierta
        }
    }

    fun actualizarRefresh(refresh: String) {
        try {
            prefs()?.edit()?.putString(K_REFRESH, cifrar(refresh))?.apply()
        } catch (e: Exception) {
        }
    }

    fun borrar() {
        try {
            prefs()?.edit()?.clear()?.apply()
        } catch (e: Exception) {
        }
    }
}
