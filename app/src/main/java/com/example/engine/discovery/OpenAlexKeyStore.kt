package com.example.engine.discovery

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

sealed class OpenAlexKeyReadResult {
    data object Absent : OpenAlexKeyReadResult()
    data class Present(val apiKey: String) : OpenAlexKeyReadResult()
    data class RecoveredCorrupted(val userMessage: String) : OpenAlexKeyReadResult()
}

/**
 * Abstracción interna de cifrado para permitir probar recuperación segura ante
 * fallos de Android Keystore en pruebas JVM/Robolectric sin alterar el flujo real.
 */
interface KeyStoreCipherBackend {
    fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray
    fun deleteKeyAliasSafely()
}

class AndroidKeyStoreCipherBackend(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : KeyStoreCipherBackend {

    override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val ciphertext = cipher.doFinal(plaintext)
        return cipher.iv to ciphertext
    }

    override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (!keyStore.containsAlias(keyAlias)) {
            throw UnrecoverableKeyException("La clave de cifrado de OpenAlex no está disponible en Android Keystore.")
        }
        val secretKey = keyStore.getKey(keyAlias, null) as? SecretKey
            ?: throw UnrecoverableKeyException("El alias de Android Keystore no contiene una clave simétrica válida.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    override fun deleteKeyAliasSafely() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        } catch (_: Exception) {
            // No propagar errores de borrado del alias inválido ni registrar detalles sensibles
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(keyAlias)) {
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "research_hub_openalex_api_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val AES_KEY_SIZE_BITS = 256
    }
}

/**
 * Almacén opcional de la API key propia del usuario para OpenAlex.
 *
 * Garantías de recuperación segura:
 * - Nunca almacena claves en texto plano ni las expone en logs o mensajes.
 * - Ante restauración de backup sin clave de Android Keystore, invalidación o corrupción
 *   limpia EXCLUSIVAMENTE su propio archivo de preferencias y su alias de Keystore,
 *   degrada a "sin API key configurada" y nunca toca Room, imágenes ni archivos `.rhub`.
 */
class OpenAlexKeyStore(
    private val prefs: SharedPreferences,
    private val backend: KeyStoreCipherBackend = AndroidKeyStoreCipherBackend()
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        backend = AndroidKeyStoreCipherBackend()
    )

    fun saveApiKey(rawApiKey: String): Boolean {
        val clean = rawApiKey.trim()
        if (clean.isEmpty()) {
            clearApiKey()
            return true
        }
        return try {
            val (iv, ciphertext) = backend.encrypt(clean.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .remove(KEY_RECOVERY_WARNING)
                .apply()
            true
        } catch (_: GeneralSecurityException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = false)
            false
        } catch (_: IllegalArgumentException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = false)
            false
        }
    }

    fun readApiKey(): OpenAlexKeyReadResult {
        val ivEncoded = prefs.getString(KEY_IV, null)
        val cipherEncoded = prefs.getString(KEY_CIPHERTEXT, null)

        if (ivEncoded == null && cipherEncoded == null) {
            val warning = prefs.getString(KEY_RECOVERY_WARNING, null)
            return if (warning != null) {
                OpenAlexKeyReadResult.RecoveredCorrupted(warning)
            } else {
                OpenAlexKeyReadResult.Absent
            }
        }

        if (ivEncoded.isNullOrBlank() || cipherEncoded.isNullOrBlank()) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            return OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        }

        return try {
            val iv = Base64.decode(ivEncoded, Base64.NO_WRAP)
            val ciphertext = Base64.decode(cipherEncoded, Base64.NO_WRAP)
            if (iv.isEmpty() || ciphertext.isEmpty()) {
                clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
                return OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
            }
            val plaintext = backend.decrypt(iv, ciphertext).toString(Charsets.UTF_8).trim()
            if (plaintext.isEmpty()) {
                clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
                OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
            } else {
                OpenAlexKeyReadResult.Present(plaintext)
            }
        } catch (_: AEADBadTagException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        } catch (_: KeyPermanentlyInvalidatedException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        } catch (_: UnrecoverableKeyException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        } catch (_: KeyStoreException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        } catch (_: GeneralSecurityException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        } catch (_: IllegalArgumentException) {
            clearOnlyInvalidKeyMaterial(recordRecoveryWarning = true)
            OpenAlexKeyReadResult.RecoveredCorrupted(RECOVERY_MESSAGE)
        }
    }

    fun getApiKeyOrNull(): String? = (readApiKey() as? OpenAlexKeyReadResult.Present)?.apiKey

    fun hasApiKey(): Boolean = readApiKey() is OpenAlexKeyReadResult.Present

    fun pendingRecoveryWarning(): String? = prefs.getString(KEY_RECOVERY_WARNING, null)

    fun dismissRecoveryWarning() {
        prefs.edit().remove(KEY_RECOVERY_WARNING).apply()
    }

    fun clearApiKey() {
        clearOnlyInvalidKeyMaterial(recordRecoveryWarning = false)
    }

    private fun clearOnlyInvalidKeyMaterial(recordRecoveryWarning: Boolean) {
        val editor = prefs.edit()
            .remove(KEY_IV)
            .remove(KEY_CIPHERTEXT)
        if (recordRecoveryWarning) {
            editor.putString(KEY_RECOVERY_WARNING, RECOVERY_MESSAGE)
        } else {
            editor.remove(KEY_RECOVERY_WARNING)
        }
        editor.apply()
        backend.deleteKeyAliasSafely()
    }

    companion object {
        const val PREFS_NAME = "research_hub_openalex_key"
        internal const val KEY_IV = "openalex_key_iv"
        internal const val KEY_CIPHERTEXT = "openalex_key_ciphertext"
        internal const val KEY_RECOVERY_WARNING = "openalex_recovery_warning"
        const val RECOVERY_MESSAGE =
            "La clave de OpenAlex guardada no pudo recuperarse (posible restauración o cambio de dispositivo) y se eliminó de forma segura. Tus investigaciones no se vieron afectadas. Vuelve a introducirla si deseas usarla."
    }
}
