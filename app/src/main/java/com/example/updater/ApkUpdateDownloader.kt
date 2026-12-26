package com.example.updater

import com.example.AppInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ApkDownloadOutcome(
    val apkFile: File? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val sha256Result: Sha256VerificationResult? = null,
    val errorMessage: String? = null,
    val wasInterrupted: Boolean = false,
    val canResume: Boolean = false
)

/**
 * Descarga pública HTTPS y verificada de APK desde GitHub Releases oficiales
 * sin requerir, almacenar ni incrustar tokens o credenciales.
 *
 * Seguridad:
 * - Solo admite dominios oficiales de GitHub por HTTPS (también en redirecciones).
 * - Soporta reanudación por `Range` cuando el servidor la permite.
 * - Comprueba el tamaño esperado si la Release lo informa y rechaza archivos incompletos.
 * - Exige verificación SHA-256 mediante archivo `.sha256` o metadatos de la Release.
 * - Elimina archivos temporales si la verificación falla.
 */
class ApkUpdateDownloader(
    private val updatesDir: File,
    private val owner: String = AppInfo.REPO_OWNER,
    private val repo: String = AppInfo.REPO_NAME,
    private val client: OkHttpClient = defaultClient(),
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS
) {
    private val sha256LineRegex = Regex("""^\s*([0-9a-fA-F]{64})\b""")

    fun cleanupOldUpdates(keepFileName: String? = null) {
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name != keepFileName) {
                file.delete()
            }
        }
    }

    fun getPartialBytes(release: AvailableReleaseInfo): Long {
        val partFile = File(updatesDir, "${safeApkFileName(release)}.part")
        return if (partFile.exists()) partFile.length() else 0L
    }

    fun safeApkFileName(release: AvailableReleaseInfo): String {
        val raw = release.apkAssetName?.takeIf { it.isNotBlank() }
            ?: "ResearchHub-${release.tagName}.apk"
        val sanitized = raw
            .replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
            .trim('_')
        return if (sanitized.endsWith(".apk", ignoreCase = true)) sanitized else "$sanitized.apk"
    }

    suspend fun downloadAndVerify(
        release: AvailableReleaseInfo,
        allowResume: Boolean = true,
        onProgress: (bytesDownloaded: Long, totalBytes: Long, isResumed: Boolean) -> Unit,
        onVerifying: (stepLabel: String) -> Unit
    ): ApkDownloadOutcome = withContext(Dispatchers.IO) {
        val apkUrl = resolveAssetUrl(
            browserUrl = release.apkDownloadUrl,
            assetId = release.apkAssetId
        ) ?: return@withContext ApkDownloadOutcome(
            errorMessage = "Esta actualización no incluye un archivo de instalación disponible."
        )

        if (!isAllowedDownloadUrl(apkUrl)) {
            return@withContext ApkDownloadOutcome(
                errorMessage = "La descarga fue bloqueada porque el origen no es confiable."
            )
        }

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return@withContext ApkDownloadOutcome(
                errorMessage = "No se pudo preparar el espacio temporal para la actualización."
            )
        }

        val fileName = safeApkFileName(release)
        val finalApk = File(updatesDir, fileName)
        val partFile = File(updatesDir, "$fileName.part")

        if (!allowResume && partFile.exists()) {
            partFile.delete()
        }
        if (finalApk.exists()) {
            finalApk.delete()
        }

        val expectedSize = release.apkSizeBytes?.takeIf { it > 0L } ?: -1L
        var bytesOnDisk = if (allowResume && partFile.exists()) partFile.length() else 0L
        if (expectedSize > 0L && bytesOnDisk > expectedSize) {
            partFile.delete()
            bytesOnDisk = 0L
        }

        val downloadResult = try {
            performDownloadWithOptionalRetry(
                url = apkUrl,
                useOctetStreamAccept = apkUrl.contains("api.github.com/"),
                partFile = partFile,
                initialOffset = bytesOnDisk,
                fallbackTotalBytes = expectedSize,
                onProgress = onProgress
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            val savedBytes = if (partFile.exists()) partFile.length() else 0L
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = savedBytes,
                totalBytes = expectedSize.coerceAtLeast(0L),
                errorMessage = "Se perdió la conexión durante la descarga. Puedes reanudarla cuando tengas internet.",
                wasInterrupted = true,
                canResume = savedBytes > 0L
            )
        } catch (_: Exception) {
            val savedBytes = if (partFile.exists()) partFile.length() else 0L
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = savedBytes,
                totalBytes = expectedSize.coerceAtLeast(0L),
                errorMessage = "No se pudo completar la descarga. Inténtalo de nuevo.",
                wasInterrupted = false,
                canResume = savedBytes > 0L
            )
        }

        if (downloadResult.errorMessage != null) {
            return@withContext downloadResult
        }

        // Rechazar páginas HTML disfrazadas de respuesta HTTP 200
        if (looksLikeHtmlPayload(partFile)) {
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                errorMessage = "El servidor no entregó un archivo de instalación válido. Inténtalo más tarde."
            )
        }

        // Comprobar integridad de tamaño si la Release informa un tamaño esperado
        val downloadedLength = partFile.length()
        if (expectedSize > 0L && downloadedLength != expectedSize) {
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = downloadedLength,
                totalBytes = expectedSize,
                errorMessage = "La descarga quedó incompleta y fue descartada. Intenta descargarla de nuevo."
            )
        }

        // Verificación obligatoria de integridad SHA-256
        onVerifying("Verificando la integridad del archivo…")
        val computedSha = try {
            computeFileSha256(partFile)
        } catch (_: Exception) {
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                errorMessage = "No se pudo verificar el archivo descargado. Inténtalo de nuevo."
            )
        }

        val expectedRef = resolveExpectedSha256(release)
        when (expectedRef) {
            is ExpectedSha256.Conflict -> {
                partFile.delete()
                return@withContext ApkDownloadOutcome(
                    bytesDownloaded = downloadResult.bytesDownloaded,
                    totalBytes = downloadResult.totalBytes,
                    sha256Result = Sha256VerificationResult.Mismatch(
                        computedSha256 = computedSha,
                        expectedSha256 = expectedRef.assetSha256,
                        sourceLabel = "archivo de verificación frente a metadatos"
                    ),
                    errorMessage = "Los códigos de integridad de la publicación no coinciden y el archivo fue descartado por seguridad."
                )
            }
            ExpectedSha256.Missing -> {
                partFile.delete()
                return@withContext ApkDownloadOutcome(
                    bytesDownloaded = downloadResult.bytesDownloaded,
                    totalBytes = downloadResult.totalBytes,
                    sha256Result = Sha256VerificationResult.MissingReference(
                        computedSha256 = computedSha,
                        reason = "La publicación no incluye un código de verificación confiable."
                    ),
                    errorMessage = "Por seguridad, no se instaló la actualización porque no incluye verificación de integridad."
                )
            }
            is ExpectedSha256.Resolved -> {
                if (!computedSha.equals(expectedRef.sha256, ignoreCase = true)) {
                    partFile.delete()
                    return@withContext ApkDownloadOutcome(
                        bytesDownloaded = downloadResult.bytesDownloaded,
                        totalBytes = downloadResult.totalBytes,
                        sha256Result = Sha256VerificationResult.Mismatch(
                            computedSha256 = computedSha,
                            expectedSha256 = expectedRef.sha256,
                            sourceLabel = expectedRef.sourceLabel
                        ),
                        errorMessage = "El archivo descargado no superó la comprobación de seguridad y fue eliminado. Puedes reintentar la descarga."
                    )
                }

                if (!partFile.renameTo(finalApk)) {
                    partFile.copyTo(finalApk, overwrite = true)
                    runCatching { partFile.delete() }
                }

                cleanupOldUpdates(keepFileName = finalApk.name)

                ApkDownloadOutcome(
                    apkFile = finalApk,
                    bytesDownloaded = finalApk.length(),
                    totalBytes = finalApk.length(),
                    sha256Result = Sha256VerificationResult.Match(
                        computedSha256 = computedSha,
                        expectedSha256 = expectedRef.sha256,
                        sourceLabel = expectedRef.sourceLabel
                    )
                )
            }
        }
    }

    private suspend fun performDownloadWithOptionalRetry(
        url: String,
        useOctetStreamAccept: Boolean,
        partFile: File,
        initialOffset: Long,
        fallbackTotalBytes: Long,
        onProgress: (Long, Long, Boolean) -> Unit
    ): ApkDownloadOutcome {
        var offset = initialOffset
        var retriedAfter416 = false
        var transientAttempt = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
                .header("Accept", if (useOctetStreamAccept) "application/octet-stream" else "*/*")

            if (offset > 0L) {
                reqBuilder.header("Range", "bytes=$offset-")
            }

            val call = client.newCall(reqBuilder.build())
            try {
                call.execute().use { response ->
                    when (response.code) {
                        416 -> {
                            if (!retriedAfter416 && offset > 0L) {
                                retriedAfter416 = true
                                partFile.delete()
                                offset = 0L
                                return@use
                            }
                            return ApkDownloadOutcome(
                                errorMessage = "No se pudo reanudar la descarga. Inténtala desde cero."
                            )
                        }
                        404 -> return ApkDownloadOutcome(
                            errorMessage = "El archivo de actualización ya no está disponible."
                        )
                        403, 429 -> return ApkDownloadOutcome(
                            errorMessage = "El servidor está ocupado. Intenta descargar la actualización más tarde."
                        )
                        in 500..599 -> {
                            if (transientAttempt < maxRetries) {
                                transientAttempt++
                                offset = if (partFile.exists()) partFile.length() else 0L
                                if (retryDelayMs > 0L) delay(retryDelayMs * transientAttempt)
                                return@use
                            }
                            val savedBytes = if (partFile.exists()) partFile.length() else 0L
                            return ApkDownloadOutcome(
                                bytesDownloaded = savedBytes,
                                totalBytes = fallbackTotalBytes.coerceAtLeast(0L),
                                errorMessage = "El servidor no respondió correctamente. Puedes reintentar la descarga más tarde.",
                                wasInterrupted = savedBytes > 0L,
                                canResume = savedBytes > 0L
                            )
                        }
                        in 200..299 -> {
                            val body = response.body ?: return ApkDownloadOutcome(
                                errorMessage = "La descarga no recibió datos válidos. Inténtalo de nuevo."
                            )
                            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                            if (contentType.startsWith("text/html") || contentType.startsWith("application/xhtml")) {
                                return ApkDownloadOutcome(
                                    errorMessage = "El servidor no entregó un archivo de instalación válido. Inténtalo más tarde."
                                )
                            }
                            val isPartial = response.code == 206 &&
                                offset > 0L &&
                                contentRangeMatchesOffset(response.header("Content-Range"), offset)

                            val append = isPartial
                            if (!append && offset > 0L) {
                                partFile.delete()
                                offset = 0L
                            }

                            val totalBytes = parseTotalBytes(
                                contentRange = response.header("Content-Range"),
                                contentLength = body.contentLength(),
                                offset = if (append) offset else 0L,
                                fallbackTotal = fallbackTotalBytes
                            )

                            var downloaded = if (append) offset else 0L
                            onProgress(downloaded, totalBytes, append)

                            val buffer = ByteArray(16 * 1024)
                            var lastEmitTime = 0L
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, append).use { output ->
                                    while (true) {
                                        currentCoroutineContext().ensureActive()
                                        val read = input.read(buffer)
                                        if (read == -1) break
                                        output.write(buffer, 0, read)
                                        downloaded += read
                                        if (downloaded > MAX_APK_BYTES) {
                                            output.flush()
                                            partFile.delete()
                                            return ApkDownloadOutcome(
                                                errorMessage = "El archivo de actualización supera el tamaño máximo permitido."
                                            )
                                        }
                                        val now = System.currentTimeMillis()
                                        if (now - lastEmitTime >= 120L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                            lastEmitTime = now
                                            onProgress(downloaded, totalBytes, append)
                                        }
                                    }
                                    output.flush()
                                }
                            }

                            if (downloaded <= 0L) {
                                partFile.delete()
                                return ApkDownloadOutcome(
                                    errorMessage = "El archivo descargado está vacío. Inténtalo de nuevo."
                                )
                            }

                            return ApkDownloadOutcome(
                                bytesDownloaded = downloaded,
                                totalBytes = if (totalBytes > 0L) totalBytes else downloaded
                            )
                        }
                        else -> return ApkDownloadOutcome(
                            bytesDownloaded = if (partFile.exists()) partFile.length() else 0L,
                            totalBytes = fallbackTotalBytes.coerceAtLeast(0L),
                            errorMessage = "No se pudo descargar la actualización en este momento. Inténtalo más tarde.",
                            canResume = partFile.exists() && partFile.length() > 0L
                        )
                    }
                }
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            } catch (ioe: IOException) {
                if (transientAttempt < maxRetries) {
                    transientAttempt++
                    offset = if (partFile.exists()) partFile.length() else 0L
                    if (retryDelayMs > 0L) delay(retryDelayMs * transientAttempt)
                } else {
                    throw ioe
                }
            }
        }
    }

    private sealed class ExpectedSha256 {
        data class Resolved(val sha256: String, val sourceLabel: String) : ExpectedSha256()
        data class Conflict(val assetSha256: String, val metadataSha256: String) : ExpectedSha256()
        data object Missing : ExpectedSha256()
    }

    private fun resolveExpectedSha256(release: AvailableReleaseInfo): ExpectedSha256 {
        val metaHash = release.apkSha256?.trim()?.lowercase()
            ?.takeIf { it.matches(Regex("^[0-9a-f]{64}$")) }

        val shaUrl = resolveAssetUrl(release.sha256DownloadUrl, release.sha256AssetId)
        val assetHash = if (shaUrl != null && isAllowedDownloadUrl(shaUrl)) {
            fetchSha256File(
                url = shaUrl,
                useOctetStreamAccept = shaUrl.contains("api.github.com/")
            )
        } else {
            null
        }

        if (assetHash != null && metaHash != null && !assetHash.equals(metaHash, ignoreCase = true)) {
            return ExpectedSha256.Conflict(assetSha256 = assetHash, metadataSha256 = metaHash)
        }

        if (assetHash != null) {
            return ExpectedSha256.Resolved(assetHash, "archivo de verificación")
        }

        if (metaHash != null) {
            return ExpectedSha256.Resolved(metaHash, "metadatos de la publicación")
        }

        return ExpectedSha256.Missing
    }

    private fun looksLikeHtmlPayload(file: File): Boolean {
        if (!file.exists() || file.length() < 6L) return false
        return try {
            val head = ByteArray(minOf(64L, file.length()).toInt())
            FileInputStream(file).use { it.read(head) }
            val prefix = head.toString(Charsets.UTF_8).trimStart().lowercase()
            prefix.startsWith("<!doctype html") || prefix.startsWith("<html")
        } catch (_: Exception) {
            false
        }
    }

    private fun fetchSha256File(url: String, useOctetStreamAccept: Boolean): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .header("Accept", if (useOctetStreamAccept) "application/octet-stream" else "text/plain")
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val content = GitHubUpdateClient.readLimitedBodyText(response.body, MAX_SHA256_BYTES)
                    ?: return null
                parseSha256Content(content)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseSha256Content(content: String): String? {
        return content.lineSequence()
            .mapNotNull { line -> sha256LineRegex.find(line)?.groupValues?.getOrNull(1)?.lowercase() }
            .firstOrNull()
    }

    internal fun resolveAssetUrl(browserUrl: String?, assetId: Long?): String? {
        val cleanBrowser = browserUrl?.takeIf { it.isNotBlank() }
        if (cleanBrowser != null) return cleanBrowser
        if (assetId != null && assetId > 0L) {
            return "https://api.github.com/repos/$owner/$repo/releases/assets/$assetId"
        }
        return null
    }

    internal fun isAllowedDownloadUrl(url: String): Boolean =
        ReleaseMetadataParser.isAllowedGitHubHttpsHost(url)

    private fun contentRangeMatchesOffset(contentRange: String?, offset: Long): Boolean {
        if (contentRange.isNullOrBlank()) return false
        val match = Regex("""bytes\s+(\d+)-""").find(contentRange) ?: return false
        return match.groupValues[1].toLongOrNull() == offset
    }

    private fun parseTotalBytes(
        contentRange: String?,
        contentLength: Long,
        offset: Long,
        fallbackTotal: Long
    ): Long {
        if (!contentRange.isNullOrBlank()) {
            val totalFromRange = Regex("""bytes\s+\d+-\d+/(\d+)""").find(contentRange)
                ?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (totalFromRange != null && totalFromRange > 0L) return totalFromRange
        }
        if (contentLength > 0L) return offset + contentLength
        return fallbackTotal.coerceAtLeast(0L)
    }

    companion object {
        const val MAX_APK_BYTES = 150L * 1024L * 1024L // 150 MB safety cap
        const val MAX_SHA256_BYTES = 64L * 1024L // 64 KB safety cap for companion .sha256 files
        const val DEFAULT_MAX_RETRIES = 2
        const val DEFAULT_RETRY_DELAY_MS = 350L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.MINUTES)
            .addNetworkInterceptor(GitHubHttpsRedirectInterceptor)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()

        fun computeFileSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(16 * 1024)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
