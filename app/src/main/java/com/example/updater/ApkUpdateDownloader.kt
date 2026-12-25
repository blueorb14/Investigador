package com.example.updater

import com.example.AppInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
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
 * Descarga autenticada y verificada de APK desde GitHub Releases (repositorios privados/públicos).
 *
 * Características:
 * - Usa el endpoint de asset de la API de GitHub (`Accept: application/octet-stream`) con Bearer token.
 * - OkHttp retira automáticamente `Authorization` en redirecciones cross-origin (p. ej. S3).
 * - Soporta reanudación por `Range: bytes=<offset>-` sobre archivo `.part` cuando el servidor devuelve 206.
 * - Descarga y valida el `.sha256` complementario (con respaldo al hash publicado en notas de release).
 * - Elimina el APK temporal si el hash no coincide o si el archivo resulta inválido.
 */
class ApkUpdateDownloader(
    private val updatesDir: File,
    private val owner: String = AppInfo.REPO_OWNER,
    private val repo: String = AppInfo.REPO_NAME,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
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
        token: String,
        allowResume: Boolean = true,
        onProgress: (bytesDownloaded: Long, totalBytes: Long, isResumed: Boolean) -> Unit,
        onVerifying: (stepLabel: String) -> Unit
    ): ApkDownloadOutcome = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext ApkDownloadOutcome(
                errorMessage = "Falta el token personal de GitHub para descargar desde el repositorio privado."
            )
        }

        val apkUrl = resolveAssetUrl(
            assetId = release.apkAssetId,
            browserUrl = release.apkDownloadUrl
        ) ?: return@withContext ApkDownloadOutcome(
            errorMessage = "Esta release no contiene un archivo APK descargable."
        )

        if (!isAllowedDownloadUrl(apkUrl)) {
            return@withContext ApkDownloadOutcome(
                errorMessage = "URL de descarga rechazada por seguridad (dominio no permitido)."
            )
        }

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return@withContext ApkDownloadOutcome(
                errorMessage = "No se pudo crear la carpeta temporal de actualizaciones."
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

        val expectedSize = release.apkSizeBytes ?: -1L
        var bytesOnDisk = if (allowResume && partFile.exists()) partFile.length() else 0L
        if (expectedSize > 0L && bytesOnDisk > expectedSize) {
            partFile.delete()
            bytesOnDisk = 0L
        }

        val downloadResult = try {
            performDownloadWithOptionalRetry(
                url = apkUrl,
                token = cleanToken,
                useOctetStreamAccept = release.apkAssetId != null,
                partFile = partFile,
                initialOffset = bytesOnDisk,
                fallbackTotalBytes = expectedSize,
                onProgress = onProgress
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (ioe: IOException) {
            val savedBytes = if (partFile.exists()) partFile.length() else 0L
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = savedBytes,
                totalBytes = expectedSize.coerceAtLeast(0L),
                errorMessage = "Descarga interrumpida: ${ioe.message ?: "error de red"}.",
                wasInterrupted = true,
                canResume = savedBytes > 0L
            )
        } catch (e: Exception) {
            val savedBytes = if (partFile.exists()) partFile.length() else 0L
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = savedBytes,
                totalBytes = expectedSize.coerceAtLeast(0L),
                errorMessage = "Error durante la descarga: ${e.message ?: e.javaClass.simpleName}.",
                wasInterrupted = false,
                canResume = savedBytes > 0L
            )
        }

        if (downloadResult.errorMessage != null) {
            return@withContext downloadResult
        }

        // Verificación de integridad SHA-256
        onVerifying("Verificando firma SHA-256…")
        val computedSha = try {
            computeFileSha256(partFile)
        } catch (e: Exception) {
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                errorMessage = "No se pudo calcular el hash SHA-256 local: ${e.message}."
            )
        }

        val expectedRef = resolveExpectedSha256(release, cleanToken)
        if (expectedRef == null) {
            // Sin referencia verificable, no permitimos instalar a ciegas
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = downloadResult.bytesDownloaded,
                totalBytes = downloadResult.totalBytes,
                sha256Result = Sha256VerificationResult.MissingReference(
                    computedSha256 = computedSha,
                    reason = "La release no incluye archivo .sha256 ni hash SHA-256 válido en sus notas."
                ),
                errorMessage = "Verificación SHA-256 omitida: la release no publica un hash verificable. Por seguridad, el APK temporal fue eliminado."
            )
        }

        val (expectedHash, sourceLabel) = expectedRef
        if (!computedSha.equals(expectedHash, ignoreCase = true)) {
            partFile.delete()
            return@withContext ApkDownloadOutcome(
                bytesDownloaded = downloadResult.bytesDownloaded,
                totalBytes = downloadResult.totalBytes,
                sha256Result = Sha256VerificationResult.Mismatch(
                    computedSha256 = computedSha,
                    expectedSha256 = expectedHash,
                    sourceLabel = sourceLabel
                ),
                errorMessage = "El hash SHA-256 no coincide con $sourceLabel. El archivo fue descartado por seguridad."
            )
        }

        if (!partFile.renameTo(finalApk)) {
            partFile.copyTo(finalApk, overwrite = true)
            partFile.delete()
        }

        cleanupOldUpdates(keepFileName = finalApk.name)

        ApkDownloadOutcome(
            apkFile = finalApk,
            bytesDownloaded = finalApk.length(),
            totalBytes = finalApk.length(),
            sha256Result = Sha256VerificationResult.Match(
                computedSha256 = computedSha,
                expectedSha256 = expectedHash,
                sourceLabel = sourceLabel
            )
        )
    }

    private suspend fun performDownloadWithOptionalRetry(
        url: String,
        token: String,
        useOctetStreamAccept: Boolean,
        partFile: File,
        initialOffset: Long,
        fallbackTotalBytes: Long,
        onProgress: (Long, Long, Boolean) -> Unit
    ): ApkDownloadOutcome {
        var offset = initialOffset
        var retriedAfter416 = false

        while (true) {
            currentCoroutineContext().ensureActive()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("X-GitHub-Api-Version", "2022-11-28")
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
                                errorMessage = "No se pudo reanudar la descarga (HTTP 416)."
                            )
                        }
                        401 -> return ApkDownloadOutcome(
                            errorMessage = "Token de GitHub inválido o expirado al descargar el APK (HTTP 401)."
                        )
                        403 -> return ApkDownloadOutcome(
                            errorMessage = "Acceso denegado al asset de GitHub (HTTP 403). Verifica los permisos de contenido del token."
                        )
                        404 -> return ApkDownloadOutcome(
                            errorMessage = "No se encontró el archivo APK en la release (HTTP 404)."
                        )
                        in 200..299 -> {
                            val body = response.body ?: return ApkDownloadOutcome(
                                errorMessage = "GitHub devolvió una respuesta vacía al descargar el APK."
                            )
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
                                    errorMessage = "El archivo descargado está vacío (0 bytes)."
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
                            errorMessage = "Error al descargar el APK desde GitHub (HTTP ${response.code}).",
                            canResume = partFile.exists() && partFile.length() > 0L
                        )
                    }
                }
            } catch (ce: CancellationException) {
                call.cancel()
                throw ce
            }
        }
    }

    private fun resolveExpectedSha256(
        release: AvailableReleaseInfo,
        token: String
    ): Pair<String, String>? {
        // 1. Priorizar el archivo .sha256 oficial adjunto a la Release
        val shaUrl = resolveAssetUrl(release.sha256AssetId, release.sha256DownloadUrl)
        if (shaUrl != null && isAllowedDownloadUrl(shaUrl)) {
            val fetchedHash = fetchSha256File(
                url = shaUrl,
                token = token,
                useOctetStreamAccept = release.sha256AssetId != null
            )
            if (fetchedHash != null) {
                val label = release.sha256AssetName ?: "archivo .sha256"
                return fetchedHash to label
            }
        }

        // 2. Respaldo al hash publicado en las notas dinámicas de CI
        val metaHash = release.apkSha256?.trim()?.lowercase()
        if (metaHash != null && metaHash.matches(Regex("^[0-9a-f]{64}$"))) {
            return metaHash to "notas de la release"
        }

        return null
    }

    private fun fetchSha256File(
        url: String,
        token: String,
        useOctetStreamAccept: Boolean
    ): String? {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .header("Accept", if (useOctetStreamAccept) "application/octet-stream" else "text/plain")
            .get()
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val content = response.body?.string().orEmpty()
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

    internal fun resolveAssetUrl(assetId: Long?, browserUrl: String?): String? {
        if (assetId != null && assetId > 0L) {
            return "https://api.github.com/repos/$owner/$repo/releases/assets/$assetId"
        }
        return browserUrl?.takeIf { it.isNotBlank() }
    }

    internal fun isAllowedDownloadUrl(url: String): Boolean {
        return try {
            val uri = URI(url)
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase() ?: return false
            host == "api.github.com" ||
                host == "github.com" ||
                host.endsWith(".github.com") ||
                host.endsWith(".githubusercontent.com")
        } catch (_: Exception) {
            false
        }
    }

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
