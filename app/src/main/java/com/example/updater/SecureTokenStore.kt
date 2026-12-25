package com.example.updater

import android.content.Context
import java.security.KeyStore

/**
 * Utilidad de limpieza heredada (0.2.1.4.1 / 0.3.0.0.1).
 *
 * Desde la migración al actualizador público sin tokens, Research Hub ya no
 * solicita, cifra ni almacena credenciales de GitHub. Esta clase conserva
 * únicamente la detección y eliminación silenciosa de cualquier token y clave
 * de Android Keystore creados por versiones anteriores (<= 0.2.1.4).
 */
class SecureTokenStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun hasToken(): Boolean =
        prefs.contains(KEY_IV) && prefs.contains(KEY_CIPHERTEXT)

    fun clearToken() {
        prefs.edit()
            .remove(KEY_IV)
            .remove(KEY_CIPHERTEXT)
            .apply()
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            if (keyStore.containsAlias(KEY_ALIAS)) {
                keyStore.deleteEntry(KEY_ALIAS)
            }
        } catch (_: Exception) {
            // No exponer errores de borrado de keystore
        }
    }

    companion object {
        const val PREFS_NAME = "research_hub_secure_token"
        private const val KEY_ALIAS = "research_hub_github_token_key"
        private const val KEY_IV = "token_iv"
        private const val KEY_CIPHERTEXT = "token_ciphertext"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
