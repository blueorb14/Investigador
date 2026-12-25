package com.example.updater

import com.example.AppInfo
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ParsedReleaseMetadata(
    val apkSha256: String? = null,
    val versionCode: Int? = null,
    val applicationId: String? = null,
    val certSha256: String? = null
)

/**
 * Extrae metadatos verificables (SHA-256, versionCode, applicationId, certificado)
 * publicados dinámicamente por el flujo de GitHub Actions en el cuerpo de la release.
 */
object ReleaseMetadataParser {
    private val SHA256_REGEX = Regex("""\*\*SHA-256:\*\*\s*`([0-9a-fA-F]{64})`""")
    private val CERT_SHA256_REGEX = Regex("""\*\*Certificado SHA-256:\*\*\s*`([0-9a-fA-F]{64})`""")
    private val VERSION_CODE_REGEX = Regex("""\*\*versionCode:\*\*\s*`(\d+)`""")
    private val APP_ID_REGEX = Regex("""\*\*Paquete \(applicationId\):\*\*\s*`([^`]+)`""")

    fun parse(body: String?): ParsedReleaseMetadata {
        if (body.isNullOrBlank()) return ParsedReleaseMetadata()
        return ParsedReleaseMetadata(
            apkSha256 = SHA256_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase(),
            versionCode = VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull(),
            applicationId = APP_ID_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim(),
            certSha256 = CERT_SHA256_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase()
        )
    }

    fun isAllowedRepositoryUrl(url: String, owner: String, repo: String): Boolean {
        val expectedPrefix = "https://github.com/$owner/$repo/"
        return url.startsWith(expectedPrefix, ignoreCase = true) ||
            url.equals("https://github.com/$owner/$repo", ignoreCase = true)
    }

    fun evaluateCompatibilityWarning(
        meta: ParsedReleaseMetadata,
        currentApplicationId: String,
        currentVersionCode: Int,
        installedCertSha256: String? = null
    ): String? {
        if (!meta.applicationId.isNullOrBlank() && meta.applicationId != currentApplicationId) {
            return "El paquete de la release (${meta.applicationId}) no coincide con el instalado ($currentApplicationId)."
        }
        if (meta.versionCode != null && meta.versionCode <= currentVersionCode) {
            return "El versionCode publicado (${meta.versionCode}) no supera al instalado ($currentVersionCode); Android podría rechazar la actualización."
        }
        val normInstalled = installedCertSha256?.replace(":", "")?.trim()?.lowercase()
        val normRelease = meta.certSha256?.replace(":", "")?.trim()?.lowercase()
        if (!normInstalled.isNullOrBlank() && !normRelease.isNullOrBlank() && normInstalled != normRelease) {
            return "La firma de la release no coincide con la instalación actual; Android impedirá actualizar directamente sin desinstalar."
        }
        return null
    }
}

/**
 * Cliente de consulta para Releases de GitHub (compatible con repositorio privado).
 *
 * A partir de 0.1.2 (distribución privada fuera de Google Play Creator Program),
 * aporta metadatos verificables (asset IDs de APK y .sha256, SHA-256, versionCode y firma)
 * consumidos por [ApkUpdateDownloader] y [ApkInstallerHelper].
 */
class GitHubUpdateClient(
    private val owner: String = AppInfo.REPO_OWNER,
    private val repo: String = AppInfo.REPO_NAME,
    private val currentFullVersion: String = AppInfo.FULL_VERSION,
    private val currentVersionCode: Int = AppInfo.VERSION_CODE,
    private val currentApplicationId: String = BuildConfig.APPLICATION_ID,
    private val installedCertSha256: String? = null,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val repoAdapter = moshi.adapter(GitHubRepoResponse::class.java)
    private val releasesAdapter = moshi.adapter<List<GitHubReleaseResponse>>(
        Types.newParameterizedType(List::class.java, GitHubReleaseResponse::class.java)
    )

    suspend fun validateToken(token: String): TokenValidationResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext TokenValidationResult(false, "Introduce un token de acceso personal de GitHub.")
        }

        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $cleanToken")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyStr = response.body?.string().orEmpty()
                        val repoInfo = repoAdapter.fromJson(bodyStr)
                        if (repoInfo != null) {
                            val visibility = if (repoInfo.isPrivate) "privado" else "público"
                            TokenValidationResult(
                                isValid = true,
                                message = "Acceso verificado al repositorio ${repoInfo.fullName} ($visibility).",
                                repoIsPrivate = repoInfo.isPrivate
                            )
                        } else {
                            TokenValidationResult(
                                isValid = false,
                                message = "Respuesta inesperada de GitHub al validar el repositorio."
                            )
                        }
                    }
                    401 -> TokenValidationResult(
                        isValid = false,
                        message = "Token inválido o expirado (HTTP 401)."
                    )
                    403 -> TokenValidationResult(
                        isValid = false,
                        message = "Acceso denegado o límite de API alcanzado (HTTP 403). Verifica los permisos del token."
                    )
                    404 -> TokenValidationResult(
                        isValid = false,
                        message = "Repositorio $owner/$repo no encontrado o el token no tiene acceso a él (HTTP 404)."
                    )
                    else -> TokenValidationResult(
                        isValid = false,
                        message = "GitHub devolvió HTTP ${response.code} al validar el acceso."
                    )
                }
            }
        } catch (e: IOException) {
            TokenValidationResult(
                isValid = false,
                message = "Error de red al conectar con GitHub: ${e.message ?: "sin conexión"}."
            )
        }
    }

    suspend fun checkForUpdates(token: String?): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (token.isNullOrBlank()) {
            return@withContext UpdateCheckResult.NotConfigured
        }

        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases?per_page=30")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyStr = response.body?.string().orEmpty()
                        val releases = releasesAdapter.fromJson(bodyStr).orEmpty()
                            .filter { !it.isDraft }
                            .filter { ReleaseMetadataParser.isAllowedRepositoryUrl(it.htmlUrl, owner, repo) }
                        if (releases.isEmpty()) {
                            return@withContext UpdateCheckResult.UpToDate(latestTag = null)
                        }
                        val best = releases.maxWithOrNull { a, b ->
                            val byVersion = VersionComparator.compareVersions(a.tagName, b.tagName)
                            if (byVersion != 0) {
                                byVersion
                            } else {
                                val aMeta = ReleaseMetadataParser.parse(a.body)
                                val bMeta = ReleaseMetadataParser.parse(b.body)
                                val byCode = (aMeta.versionCode ?: -1).compareTo(bMeta.versionCode ?: -1)
                                if (byCode != 0) {
                                    byCode
                                } else {
                                    (a.publishedAt ?: "").compareTo(b.publishedAt ?: "")
                                }
                            }
                        } ?: return@withContext UpdateCheckResult.UpToDate(latestTag = null)

                        val bestMeta = ReleaseMetadataParser.parse(best.body)
                        val versionComparison = VersionComparator.compareVersions(best.tagName, currentFullVersion)
                        val isNewer = versionComparison > 0 ||
                            (versionComparison == 0 &&
                                bestMeta.versionCode != null &&
                                bestMeta.versionCode > currentVersionCode)
                        if (!isNewer) {
                            return@withContext UpdateCheckResult.UpToDate(latestTag = best.tagName)
                        }

                        val apkAsset = best.assets.firstOrNull {
                            it.name.endsWith(".apk", ignoreCase = true)
                        }
                        val sha256Asset = best.assets.firstOrNull { asset ->
                            val lower = asset.name.lowercase()
                            lower.endsWith(".sha256") || lower.endsWith(".sha256.txt")
                        }
                        val warning = ReleaseMetadataParser.evaluateCompatibilityWarning(
                            meta = bestMeta,
                            currentApplicationId = currentApplicationId,
                            currentVersionCode = currentVersionCode,
                            installedCertSha256 = installedCertSha256
                        )
                        val normInstalled = installedCertSha256?.replace(":", "")?.trim()?.lowercase()
                        val normRelease = bestMeta.certSha256?.replace(":", "")?.trim()?.lowercase()
                        val certCompatible: Boolean? = if (!normInstalled.isNullOrBlank() && !normRelease.isNullOrBlank()) {
                            normInstalled == normRelease
                        } else {
                            null
                        }
                        UpdateCheckResult.UpdateAvailable(
                            AvailableReleaseInfo(
                                tagName = best.tagName,
                                title = best.name?.takeIf { it.isNotBlank() } ?: best.tagName,
                                notes = best.body?.trim().orEmpty()
                                    .ifEmpty { "Sin notas de versión publicadas." },
                                publishedAt = best.publishedAt,
                                htmlUrl = best.htmlUrl,
                                apkAssetName = apkAsset?.name,
                                apkSizeBytes = apkAsset?.sizeBytes,
                                apkDownloadUrl = apkAsset?.browserDownloadUrl,
                                isNewerThanCurrent = true,
                                apkSha256 = bestMeta.apkSha256,
                                releaseVersionCode = bestMeta.versionCode,
                                releaseApplicationId = bestMeta.applicationId,
                                certSha256 = bestMeta.certSha256,
                                compatibilityWarning = warning,
                                apkAssetId = apkAsset?.id,
                                certCompatible = certCompatible,
                                sha256AssetId = sha256Asset?.id,
                                sha256AssetName = sha256Asset?.name,
                                sha256DownloadUrl = sha256Asset?.browserDownloadUrl
                            )
                        )
                    }
                    401 -> UpdateCheckResult.Error("Token de GitHub inválido o revocado (HTTP 401).")
                    403 -> UpdateCheckResult.Error("Acceso denegado o límite de peticiones de GitHub alcanzado (HTTP 403).")
                    404 -> UpdateCheckResult.Error("No se encontró $owner/$repo o no tienes permiso de lectura (HTTP 404).")
                    else -> UpdateCheckResult.Error("Error al consultar releases en GitHub (HTTP ${response.code}).")
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Error de conexión al consultar GitHub: ${e.message ?: "sin red"}.")
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Tamaño no disponible"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(java.util.Locale.US, "%.2f MB", mb)
        } else {
            val kb = bytes / 1024.0
            String.format(java.util.Locale.US, "%.1f KB", kb)
        }
    }
}
