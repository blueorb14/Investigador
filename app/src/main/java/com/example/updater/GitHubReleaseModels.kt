package com.example.updater

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubReleaseAsset(
    @Json(name = "id") val id: Long? = null,
    @Json(name = "name") val name: String,
    @Json(name = "size") val sizeBytes: Long,
    @Json(name = "browser_download_url") val browserDownloadUrl: String,
    @Json(name = "content_type") val contentType: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseResponse(
    @Json(name = "tag_name") val tagName: String,
    @Json(name = "name") val name: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "draft") val isDraft: Boolean = false,
    @Json(name = "prerelease") val isPrerelease: Boolean = false,
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "html_url") val htmlUrl: String,
    @Json(name = "assets") val assets: List<GitHubReleaseAsset> = emptyList()
)

data class AvailableReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val publishedAt: String?,
    val htmlUrl: String,
    val apkAssetName: String?,
    val apkSizeBytes: Long?,
    val apkDownloadUrl: String?,
    val isNewerThanCurrent: Boolean,
    val apkSha256: String? = null,
    val releaseVersionCode: Int? = null,
    val releaseApplicationId: String? = null,
    val certSha256: String? = null,
    val compatibilityWarning: String? = null,
    val apkAssetId: Long? = null,
    val certCompatible: Boolean? = null,
    val sha256AssetId: Long? = null,
    val sha256AssetName: String? = null,
    val sha256DownloadUrl: String? = null,
    val isPrerelease: Boolean = false
) {
    val hasDownloadableApk: Boolean
        get() = !apkDownloadUrl.isNullOrBlank() || apkAssetId != null

    val displayVersion: String
        get() = VersionComparator.displayVersionLabel(tagName)

    /**
     * Resumen limpio para usuarios finales sin hashes SHA-256, etiquetas internas,
     * nombres de paquete ni metadatos técnicos de CI.
     */
    val userFriendlyNotes: String
        get() {
            val cleanedLines = notes.lineSequence()
                .map { it.trim() }
                .filter { line ->
                    line.isNotEmpty() &&
                        !line.startsWith("## ") &&
                        !line.startsWith("### Integridad") &&
                        !line.startsWith("*Nota de cumplimiento") &&
                        !TECHNICAL_NOTE_PREFIXES.any { line.startsWith(it, ignoreCase = true) } &&
                        !line.matches(Regex("""^\d+\.\s+.*(sha-256|applicationid|versioncode).*""", RegexOption.IGNORE_CASE))
                }
                .map { it.removePrefix("- ").removePrefix("* ").trim() }
                .filter { it.isNotEmpty() }
                .toList()
            return if (cleanedLines.isEmpty()) {
                "Incluye mejoras y correcciones para Research Hub."
            } else {
                cleanedLines.take(6).joinToString("\n") { "• $it" }
            }
        }

    companion object {
        private val TECHNICAL_NOTE_PREFIXES = listOf(
            "- **Versión pública:**",
            "- **Versión completa:**",
            "- **versionCode:**",
            "- **Paquete",
            "- **SDK ",
            "- **Tipo de compilación:**",
            "- **Fecha de compilación",
            "- **Commit",
            "- **Archivo APK:**",
            "- **SHA-256:**",
            "- **Certificado SHA-256:**",
            "- **Firmante:**",
            "- **Pruebas automatizadas:**",
            "- **Registro de compilación:**"
        )
    }
}

enum class UpdateErrorKind {
    NO_CONNECTION,
    NOT_AVAILABLE_YET,
    RATE_LIMITED,
    INVALID_RESPONSE,
    SERVER_ERROR
}

enum class UpdateChannel(val label: String, val includesPrereleases: Boolean) {
    STABLE(label = "Estable", includesPrereleases = false),
    BETA(label = "Beta", includesPrereleases = true);

    companion object {
        fun fromStorageKey(raw: String?, fallback: UpdateChannel): UpdateChannel {
            return when (raw?.trim()?.lowercase()) {
                "stable" -> STABLE
                "beta" -> BETA
                else -> fallback
            }
        }
    }
}

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data class UpToDate(
        val latestTag: String?,
        val channel: UpdateChannel = UpdateChannel.STABLE,
        val hasAnyReleaseInChannel: Boolean = true,
        val latestVersionCode: Int? = null,
        val skippedReason: String? = null
    ) : UpdateCheckResult()
    data class UpdateAvailable(val release: AvailableReleaseInfo) : UpdateCheckResult()
    data class Error(
        val message: String,
        val kind: UpdateErrorKind = UpdateErrorKind.SERVER_ERROR
    ) : UpdateCheckResult()
}
