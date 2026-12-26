package com.example.updater

import android.content.Context

/**
 * Preferencias ligeras del actualizador para evitar consultas innecesarias
 * (ahorro de batería y datos) y no repetir avisos que el usuario descartó.
 */
class UpdatePreferences(
    context: Context,
    prefsName: String = PREFS_NAME
) {
    private val prefs = context.applicationContext.getSharedPreferences(
        prefsName,
        Context.MODE_PRIVATE
    )

    fun lastCheckAtMs(): Long = prefs.getLong(KEY_LAST_CHECK_AT, 0L)

    fun recordCheck(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_CHECK_AT, nowMs).apply()
    }

    fun shouldAutoCheck(
        nowMs: Long = System.currentTimeMillis(),
        intervalMs: Long = AUTO_CHECK_INTERVAL_MS
    ): Boolean {
        val last = lastCheckAtMs()
        if (last <= 0L) return true
        // Si el reloj del dispositivo retrocedió, permitir nueva comprobación segura
        if (nowMs < last) return true
        return (nowMs - last) >= intervalMs
    }

    fun dismissedReleaseTag(): String? = prefs.getString(KEY_DISMISSED_TAG, null)

    fun isDismissed(tagName: String): Boolean {
        val dismissed = dismissedReleaseTag() ?: return false
        return dismissed == tagName
    }

    fun dismissRelease(tagName: String) {
        prefs.edit().putString(KEY_DISMISSED_TAG, tagName).apply()
    }

    fun clearDismissed() {
        prefs.edit().remove(KEY_DISMISSED_TAG).apply()
    }

    fun selectedChannel(defaultChannel: UpdateChannel): UpdateChannel {
        val raw = prefs.getString(KEY_UPDATE_CHANNEL, null)
        return UpdateChannel.fromStorageKey(raw, defaultChannel)
    }

    fun setSelectedChannel(channel: UpdateChannel) {
        prefs.edit().putString(KEY_UPDATE_CHANNEL, channel.name.lowercase()).apply()
    }

    companion object {
        const val PREFS_NAME = "research_hub_updater_prefs"
        private const val KEY_LAST_CHECK_AT = "last_check_at_ms"
        private const val KEY_DISMISSED_TAG = "dismissed_release_tag"
        private const val KEY_UPDATE_CHANNEL = "update_channel"
        const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L // 24 horas
    }
}
