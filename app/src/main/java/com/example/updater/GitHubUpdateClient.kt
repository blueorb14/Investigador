package com.example.updater

import com.example.AppInfo
import com.example.BuildConfig
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

data class ParsedReleaseMetadata(
    val apkSha256: String? = null,
    val versionCode: Int? = null,
    val applicationId: String? = null,
    val certSha256: String? = null,
    val metadataValidationError: String? = null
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

    private val RAW_SHA256_LINE = Regex("""\*\*SHA-256:\*\*(.*)""")
    private val RAW_CERT_SHA256_LINE = Regex("""\*\*Certificado SHA-256:\*\*(.*)""")
    private val RAW_VERSION_CODE_LINE = Regex("""\*\*versionCode:\*\*(.*)""")
    private val RAW_APP_ID_LINE = Regex("""\*\*Paquete \(applicationId\):\*\*(.*)""")

    private val ANDROID_APP_ID_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$""")

    fun isValidApplicationId(applicationId: String?): Boolean {
        val clean = applicationId?.trim().orEmpty()
        return clean.isNotEmpty() && ANDROID_APP_ID_REGEX.matches(clean)
    }

    fun parse(body: String?): ParsedReleaseMetadata {
        if (body.isNullOrBlank()) return ParsedReleaseMetadata()

        val rawAppIdLine = RAW_APP_ID_LINE.find(body)?.groupValues?.getOrNull(1)?.trim()
        val parsedAppId = APP_ID_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim()
        val appIdError = if (rawAppIdLine != null && !isValidApplicationId(parsedAppId)) {
            "El identificador de paquete de la publicación está vacío o malformado."
        } else {
            null
        }

        val rawVcLine = RAW_VERSION_CODE_LINE.find(body)?.groupValues?.getOrNull(1)?.trim()
        val parsedVc = VERSION_CODE_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val vcError = if (rawVcLine != null && (parsedVc == null || parsedVc <= 0)) {
            "El versionCode de la publicación está vacío o malformado."
        } else {
            null
        }

        val rawShaLine = RAW_SHA256_LINE.find(body)?.groupValues?.getOrNull(1)?.trim()
        val parsedSha = SHA256_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase()
        val shaError = if (rawShaLine != null && parsedSha == null) {
            "El código SHA-256 de la publicación tiene un formato inválido."
        } else {
            null
        }

        val rawCertLine = RAW_CERT_SHA256_LINE.find(body)?.groupValues?.getOrNull(1)?.trim()
        val parsedCert = CERT_SHA256_REGEX.find(body)?.groupValues?.getOrNull(1)?.lowercase()
        val certError = if (rawCertLine != null && parsedCert == null) {
            "La huella del certificado de la publicación tiene un formato inválido."
        } else {
            null
        }

        return ParsedReleaseMetadata(
            apkSha256 = parsedSha,
            versionCode = parsedVc?.takeIf { it > 0 },
            applicationId = parsedAppId?.takeIf { isValidApplicationId(it) },
            certSha256 = parsedCert,
            metadataValidationError = appIdError ?: vcError ?: shaError ?: certError
        )
    }

    /**
     * Valida los metadatos obligatorios antes de considerar elegible una publicación.
     * Devuelve `null` si todos los campos requeridos son válidos y compatibles.
     */
    fun validateRequiredMetadata(
        meta: ParsedReleaseMetadata,
        expectedApplicationId: String
    ): String? {
        if (meta.metadataValidationError != null) {
            return meta.metadataValidationError
        }
        val releaseAppId = meta.applicationId
        if (releaseAppId.isNullOrBlank()) {
            return "La publicación no incluye un identificador de paquete (applicationId) verificable."
        }
        if (!isValidApplicationId(releaseAppId)) {
            return "El identificador de paquete de la publicación tiene un formato inválido."
        }
        if (releaseAppId != expectedApplicationId) {
            return "El paquete de la actualización no coincide con la aplicación instalada."
        }
        if (meta.versionCode == null || meta.versionCode <= 0) {
            return "La publicación no incluye un versionCode válido."
        }
        return null
    }

    fun isAllowedRepositoryUrl(url: String, owner: String, repo: String): Boolean {
        val expectedPrefix = "https://github.com/$owner/$repo/"
        return url.startsWith(expectedPrefix, ignoreCase = true) ||
            url.equals("https://github.com/$owner/$repo", ignoreCase = true)
    }

    fun isAllowedGitHubHttpsHost(url: String): Boolean {
        return try {
            val uri = URI(url)
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            if (uri.rawUserInfo != null) return false
            val host = uri.host?.lowercase() ?: return false
            host == "api.github.com" ||
                host == "github.com" ||
                host.endsWith(".github.com") ||
                host.endsWith(".githubusercontent.com")
        } catch (_: Exception) {
            false
        }
    }

    fun evaluateCompatibilityWarning(
        meta: ParsedReleaseMetadata,
        currentApplicationId: String,
        currentVersionCode: Int,
        installedCertSha256: String? = null
    ): String? {
        val requiredError = validateRequiredMetadata(meta, currentApplicationId)
        if (requiredError != null) {
            return requiredError
        }
        if (meta.versionCode != null && meta.versionCode <= currentVersionCode) {
            return "La versión publicada no es más reciente que la instalada."
        }
        val normInstalled = installedCertSha256?.replace(":", "")?.trim()?.lowercase()
        val normRelease = meta.certSha256?.replace(":", "")?.trim()?.lowercase()
        if (!normInstalled.isNullOrBlank() && !normRelease.isNullOrBlank() && normInstalled != normRelease) {
            return "La firma de esta actualización no coincide con la instalación actual."
        }
        return null
    }
}

/**
 * Interceptor que asegura que las consultas y redirecciones del actualizador
 * permanezcan exclusivamente en HTTPS y dominios oficiales de GitHub.
 */
object GitHubHttpsRedirectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        if (!ReleaseMetadataParser.isAllowedGitHubHttpsHost(req.url.toString())) {
            throw IOException("Destino de actualización no permitido por seguridad.")
        }
        val response = chain.proceed(req)
        if (response.isRedirect) {
            val location = response.header("Location")
            if (!location.isNullOrBlank()) {
                val resolved = req.url.resolve(location)?.toString()
                if (resolved == null || !ReleaseMetadataParser.isAllowedGitHubHttpsHost(resolved)) {
                    response.close()
                    throw IOException("Redirección de actualización no permitida por seguridad.")
                }
            }
        }
        return response
    }
}

/**
 * Cliente público HTTPS para consultar las Releases oficiales de Research Hub
 * sin solicitar, almacenar ni incrustar tokens o credenciales de GitHub.
 */
class GitHubUpdateClient(
    private val owner: String = AppInfo.REPO_OWNER,
    private val repo: String = AppInfo.REPO_NAME,
    private val currentFullVersion: String = AppInfo.FULL_VERSION,
    private val currentVersionCode: Int = AppInfo.VERSION_CODE,
    private val currentApplicationId: String = BuildConfig.APPLICATION_ID,
    private val installedCertSha256: String? = null,
    private val allowPrereleases: Boolean = false,
    private val channel: UpdateChannel = if (allowPrereleases) UpdateChannel.BETA else UpdateChannel.STABLE,
    private val client: OkHttpClient = defaultClient(),
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val releasesAdapter = moshi.adapter<List<GitHubReleaseResponse>>(
        Types.newParameterizedType(List::class.java, GitHubReleaseResponse::class.java)
    )

    private data class ReleaseCandidate(
        val release: GitHubReleaseResponse,
        val metadata: ParsedReleaseMetadata,
        val apkAsset: GitHubReleaseAsset,
        val sha256Asset: GitHubReleaseAsset?
    )

    suspend fun checkForUpdates(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val endpoint = "https://api.github.com/repos/$owner/$repo/releases?per_page=30"
        val request = Request.Builder()
            .url(endpoint)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyStr = readLimitedBodyText(response.body, MAX_RELEASES_JSON_BYTES)
                        if (bodyStr.isNullOrBlank()) {
                            return@withContext UpdateCheckResult.Error(
                                message = "No se pudo leer la información de actualizaciones. Inténtalo más tarde.",
                                kind = UpdateErrorKind.INVALID_RESPONSE
                            )
                        }
                        val parsedReleases = try {
                            releasesAdapter.fromJson(bodyStr)
                        } catch (_: JsonDataException) {
                            return@withContext UpdateCheckResult.Error(
                                message = "No se pudo interpretar la información de actualizaciones. Inténtalo más tarde.",
                                kind = UpdateErrorKind.INVALID_RESPONSE
                            )
                        } catch (_: IOException) {
                            return@withContext UpdateCheckResult.Error(
                                message = "No se pudo interpretar la información de actualizaciones. Inténtalo más tarde.",
                                kind = UpdateErrorKind.INVALID_RESPONSE
                            )
                        } ?: return@withContext UpdateCheckResult.Error(
                            message = "No se pudo interpretar la información de actualizaciones. Inténtalo más tarde.",
                            kind = UpdateErrorKind.INVALID_RESPONSE
                        )

                        val channelReleases = parsedReleases
                            .filter { !it.isDraft }
                            .filter { channel.includesPrereleases || !it.isPrerelease }
                            .filter { VersionComparator.isValidVersionTag(it.tagName) }
                            .filter { ReleaseMetadataParser.isAllowedRepositoryUrl(it.htmlUrl, owner, repo) }

                        if (channelReleases.isEmpty()) {
                            return@withContext UpdateCheckResult.UpToDate(
                                latestTag = null,
                                channel = channel,
                                hasAnyReleaseInChannel = false
                            )
                        }

                        var skippedNewerMissingApk = false
                        var skippedNewerWrongPkg = false
                        var skippedNewerInvalidMetadata = false
                        var highestSeenTag: String? = null
                        var highestSeenVc: Int? = null

                        val eligibleCandidates = mutableListOf<ReleaseCandidate>()
                        for (rel in channelReleases) {
                            val meta = ReleaseMetadataParser.parse(rel.body)
                            val looksNewerByVc = meta.versionCode != null && meta.versionCode > currentVersionCode
                            val looksNewerByTag = meta.versionCode == null &&
                                VersionComparator.compareVersions(rel.tagName, currentFullVersion) > 0
                            val isPotentiallyNewer = looksNewerByVc || looksNewerByTag

                            if (highestSeenTag == null ||
                                compareReleaseOrder(rel, meta, highestSeenTag, highestSeenVc, null) > 0
                            ) {
                                highestSeenTag = rel.tagName
                                highestSeenVc = meta.versionCode
                            }

                            val metadataError = ReleaseMetadataParser.validateRequiredMetadata(meta, currentApplicationId)
                            if (metadataError != null) {
                                if (isPotentiallyNewer) {
                                    if (!meta.applicationId.isNullOrBlank() && meta.applicationId != currentApplicationId) {
                                        skippedNewerWrongPkg = true
                                    } else {
                                        skippedNewerInvalidMetadata = true
                                    }
                                }
                                continue
                            }

                            val apkAsset = selectApkAsset(rel.assets)
                            if (apkAsset == null) {
                                if (isPotentiallyNewer) skippedNewerMissingApk = true
                                continue
                            }

                            val sha256Asset = selectCompanionSha256Asset(rel.assets, apkAsset)
                            if (meta.apkSha256 == null && sha256Asset == null) {
                                if (isPotentiallyNewer) skippedNewerInvalidMetadata = true
                                continue
                            }

                            eligibleCandidates.add(
                                ReleaseCandidate(
                                    release = rel,
                                    metadata = meta,
                                    apkAsset = apkAsset,
                                    sha256Asset = sha256Asset
                                )
                            )
                        }

                        if (eligibleCandidates.isEmpty()) {
                            val reason = when {
                                skippedNewerMissingApk ->
                                    "Se encontró una publicación más reciente, pero no incluye un archivo de instalación válido."
                                skippedNewerWrongPkg ->
                                    "Se encontró una publicación más reciente, pero corresponde a otro paquete."
                                skippedNewerInvalidMetadata ->
                                    "Se encontró una publicación más reciente con metadatos incompletos o inválidos y fue rechazada por seguridad."
                                else -> null
                            }
                            return@withContext UpdateCheckResult.UpToDate(
                                latestTag = highestSeenTag,
                                channel = channel,
                                hasAnyReleaseInChannel = true,
                                latestVersionCode = highestSeenVc,
                                skippedReason = reason
                            )
                        }

                        val bestCandidate = eligibleCandidates.maxWithOrNull { a, b ->
                            compareReleaseOrder(
                                a.release,
                                a.metadata,
                                b.release.tagName,
                                b.metadata.versionCode,
                                b.release.publishedAt
                            )
                        } ?: return@withContext UpdateCheckResult.UpToDate(
                            latestTag = highestSeenTag,
                            channel = channel,
                            hasAnyReleaseInChannel = true,
                            latestVersionCode = highestSeenVc
                        )

                        val best = bestCandidate.release
                        val bestMeta = bestCandidate.metadata
                        val isNewer = isNewerThanCurrent(best.tagName, bestMeta)
                        if (!isNewer) {
                            val reason = when {
                                skippedNewerMissingApk ->
                                    "La publicación más reciente aún no incluye un archivo de instalación válido."
                                skippedNewerWrongPkg ->
                                    "La publicación más reciente no corresponde a esta aplicación."
                                skippedNewerInvalidMetadata ->
                                    "La publicación más reciente tiene metadatos incompletos o inválidos y fue rechazada por seguridad."
                                else -> null
                            }
                            return@withContext UpdateCheckResult.UpToDate(
                                latestTag = best.tagName,
                                channel = channel,
                                hasAnyReleaseInChannel = true,
                                latestVersionCode = bestMeta.versionCode,
                                skippedReason = reason
                            )
                        }

                        val apkAsset = bestCandidate.apkAsset
                        val sha256Asset = bestCandidate.sha256Asset
                        val safeApkUrl = apkAsset.browserDownloadUrl.takeIf {
                            ReleaseMetadataParser.isAllowedGitHubHttpsHost(it)
                        }
                        val safeShaUrl = sha256Asset?.browserDownloadUrl?.takeIf {
                            ReleaseMetadataParser.isAllowedGitHubHttpsHost(it)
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
                                notes = best.body?.trim().orEmpty(),
                                publishedAt = best.publishedAt,
                                htmlUrl = best.htmlUrl,
                                apkAssetName = apkAsset.name,
                                apkSizeBytes = apkAsset.sizeBytes,
                                apkDownloadUrl = safeApkUrl,
                                isNewerThanCurrent = true,
                                apkSha256 = bestMeta.apkSha256,
                                releaseVersionCode = bestMeta.versionCode,
                                releaseApplicationId = bestMeta.applicationId,
                                certSha256 = bestMeta.certSha256,
                                compatibilityWarning = warning,
                                apkAssetId = apkAsset.id,
                                certCompatible = certCompatible,
                                sha256AssetId = sha256Asset?.id,
                                sha256AssetName = sha256Asset?.name,
                                sha256DownloadUrl = safeShaUrl,
                                isPrerelease = best.isPrerelease
                            )
                        )
                    }
                    404 -> UpdateCheckResult.Error(
                        message = "Las actualizaciones automáticas todavía no están disponibles. Inténtalo más tarde.",
                        kind = UpdateErrorKind.NOT_AVAILABLE_YET
                    )
                    403, 429 -> UpdateCheckResult.Error(
                        message = "El servicio de actualizaciones está ocupado en este momento. Inténtalo más tarde.",
                        kind = UpdateErrorKind.RATE_LIMITED
                    )
                    in 500..599 -> UpdateCheckResult.Error(
                        message = "El servicio de actualizaciones no está disponible por ahora. Inténtalo más tarde.",
                        kind = UpdateErrorKind.SERVER_ERROR
                    )
                    else -> UpdateCheckResult.Error(
                        message = "No se pudo comprobar si hay actualizaciones en este momento.",
                        kind = UpdateErrorKind.SERVER_ERROR
                    )
                }
            }
        } catch (_: IOException) {
            UpdateCheckResult.Error(
                message = "No se pudo conectar para buscar actualizaciones. Revisa tu conexión a internet.",
                kind = UpdateErrorKind.NO_CONNECTION
            )
        } catch (_: Exception) {
            UpdateCheckResult.Error(
                message = "No se pudo comprobar si hay actualizaciones en este momento.",
                kind = UpdateErrorKind.SERVER_ERROR
            )
        }
    }

    /**
     * Determina si una publicación supera a la instalada estrictamente mediante
     * `versionCode` válido (> 0). Si falta `versionCode`, la publicación no se considera superior.
     */
    internal fun isNewerThanCurrent(tagName: String, meta: ParsedReleaseMetadata): Boolean {
        val releaseVc = meta.versionCode ?: return false
        if (releaseVc <= 0) return false
        return releaseVc > currentVersionCode
    }

    private fun compareReleaseOrder(
        a: GitHubReleaseResponse,
        aMeta: ParsedReleaseMetadata,
        bTagName: String,
        bVersionCode: Int?,
        bPublishedAt: String?
    ): Int {
        val aVc = aMeta.versionCode
        if (aVc != null && bVersionCode != null && aVc != bVersionCode) {
            return aVc.compareTo(bVersionCode)
        }
        if (aVc != null && bVersionCode == null) return 1
        if (aVc == null && bVersionCode != null) return -1

        val byVersion = VersionComparator.compareVersions(a.tagName, bTagName)
        if (byVersion != 0) return byVersion

        return (a.publishedAt ?: "").compareTo(bPublishedAt ?: "")
    }

    internal fun selectApkAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        val candidates = assets.filter { asset ->
            val lower = asset.name.lowercase()
            lower.endsWith(".apk") &&
                !lower.endsWith(".sha256") &&
                !lower.endsWith(".sha256.txt") &&
                asset.sizeBytes > 0L &&
                ReleaseMetadataParser.isAllowedGitHubHttpsHost(asset.browserDownloadUrl)
        }
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { asset ->
            var score = 0
            if (asset.name.startsWith("ResearchHub", ignoreCase = true)) score += 4
            if (asset.contentType.equals("application/vnd.android.package-archive", ignoreCase = true)) score += 2
            score
        }
    }

    internal fun selectCompanionSha256Asset(
        assets: List<GitHubReleaseAsset>,
        apkAsset: GitHubReleaseAsset?
    ): GitHubReleaseAsset? {
        if (apkAsset != null) {
            val exactNames = setOf(
                "${apkAsset.name}.sha256".lowercase(),
                "${apkAsset.name}.sha256.txt".lowercase()
            )
            assets.firstOrNull {
                it.name.lowercase() in exactNames &&
                    ReleaseMetadataParser.isAllowedGitHubHttpsHost(it.browserDownloadUrl)
            }?.let { return it }

            val stem = apkAsset.name.substringBeforeLast('.').lowercase()
            assets.firstOrNull { asset ->
                val lower = asset.name.lowercase()
                (lower.endsWith(".sha256") || lower.endsWith(".sha256.txt")) &&
                    lower.startsWith(stem) &&
                    ReleaseMetadataParser.isAllowedGitHubHttpsHost(asset.browserDownloadUrl)
            }?.let { return it }
        }

        val apkCount = assets.count { it.name.lowercase().endsWith(".apk") }
        if (apkCount > 1) return null

        return assets.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            (lower.endsWith(".sha256") || lower.endsWith(".sha256.txt")) &&
                ReleaseMetadataParser.isAllowedGitHubHttpsHost(asset.browserDownloadUrl)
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

    companion object {
        const val MAX_RELEASES_JSON_BYTES = 4L * 1024L * 1024L // 4 MB safety cap for releases JSON

        /**
         * Lee un cuerpo HTTP en streaming con límite estricto de bytes para evitar consumo
         * excesivo de memoria. Devuelve `null` si la respuesta supera `maxBytes`.
         */
        internal fun readLimitedBodyText(body: okhttp3.ResponseBody?, maxBytes: Long): String? {
            if (body == null) return ""
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) return null
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buffer, 0, read)
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .addNetworkInterceptor(GitHubHttpsRedirectInterceptor)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }
}
