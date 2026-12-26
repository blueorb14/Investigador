package com.example.engine

import com.example.AppInfo
import com.example.model.ExtractedImage
import com.example.model.ImageDownloadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Descarga, valida, almacena en disco local y limpia imágenes reales de una investigación.
 *
 * Seguridad y límites (dispositivo Android físico):
 * - Solo admite URLs HTTP/HTTPS válidas y públicas (bloquea loopback, privadas, link-local y metadatos).
 * - Valida Content-Type permitido Y firma de bytes (magic bytes) para impedir HTML camuflado.
 * - Rechaza archivos SVG como formato raster no ejecutable (conserva metadatos/URL).
 * - Aplica límite por imagen (3 MB) y por investigación (12 MB).
 * - Deduplica por URL normalizada para evitar descargas redundantes.
 */
class ImageAssetManager(
    private val imagesRootDir: File,
    private val allowLocalAddressesForTesting: Boolean = false,
    private val client: OkHttpClient = defaultClient(allowLocalAddressesForTesting),
    private val maxImageBytes: Long = MAX_IMAGE_BYTES,
    private val maxTotalBytesPerResearch: Long = MAX_TOTAL_IMAGES_BYTES
) {

    suspend fun downloadImagesForResearch(
        researchId: String,
        images: List<ExtractedImage>,
        refererUrl: String? = null
    ): List<ExtractedImage> = withContext(Dispatchers.IO) {
        if (images.isEmpty()) return@withContext emptyList()

        val researchDir = File(imagesRootDir, sanitizeSegment(researchId)).apply { mkdirs() }
        val urlCache = LinkedHashMap<String, ExtractedImage>()
        var totalStoredBytes = 0L

        images.map { img ->
            val normalizedUrl = img.url.trim()
            if (img.isSvg || normalizedUrl.substringBefore('?').lowercase(Locale.ROOT).endsWith(".svg")) {
                return@map img.copy(
                    isSvg = true,
                    downloadStatus = ImageDownloadStatus.UNSUPPORTED_FORMAT,
                    mimeType = img.mimeType ?: "image/svg+xml",
                    errorReason = "Imagen vectorial SVG: no se renderiza con decodificador raster nativo; URL conservada."
                )
            }

            if (!isAllowedHttpUrl(normalizedUrl, allowLocalAddressesForTesting)) {
                return@map img.copy(
                    downloadStatus = ImageDownloadStatus.FAILED,
                    errorReason = "URL de imagen no permitida por seguridad."
                )
            }

            val cached = urlCache[normalizedUrl]
            if (cached != null) {
                return@map img.copy(
                    mimeType = cached.mimeType,
                    byteSize = cached.byteSize,
                    localPath = cached.localPath,
                    downloadStatus = cached.downloadStatus,
                    errorReason = cached.errorReason
                )
            }

            // Reutilizar archivo local solo si permanece dentro de researchDir y supera validación de firma gráfica
            val existingLocal = img.localPath?.let { File(it) }
            val existingMagic = if (
                existingLocal != null &&
                isInsideDirectory(existingLocal, researchDir) &&
                existingLocal.isFile &&
                existingLocal.length() > 0L
            ) {
                hasValidImageMagic(existingLocal)
            } else {
                null
            }
            if (existingLocal != null && existingMagic != null) {
                totalStoredBytes += existingLocal.length()
                val kept = img.copy(
                    mimeType = existingMagic.mimeType,
                    downloadStatus = ImageDownloadStatus.DOWNLOADED,
                    byteSize = existingLocal.length(),
                    errorReason = null
                )
                urlCache[normalizedUrl] = kept
                return@map kept
            }

            if (totalStoredBytes >= maxTotalBytesPerResearch) {
                val skipped = img.copy(
                    downloadStatus = ImageDownloadStatus.SKIPPED_LIMIT,
                    errorReason = "Límite total de imágenes por investigación alcanzado (${maxTotalBytesPerResearch / (1024 * 1024)} MB)."
                )
                urlCache[normalizedUrl] = skipped
                return@map skipped
            }

            val remainingBudget = maxTotalBytesPerResearch - totalStoredBytes
            val effectiveCap = minOf(maxImageBytes, remainingBudget)
            val downloaded = fetchAndStoreSingle(img, normalizedUrl, researchDir, effectiveCap, refererUrl)
            if (downloaded.downloadStatus == ImageDownloadStatus.DOWNLOADED && downloaded.byteSize != null) {
                totalStoredBytes += downloaded.byteSize
            }
            urlCache[normalizedUrl] = downloaded
            downloaded
        }
    }

    private fun fetchAndStoreSingle(
        img: ExtractedImage,
        normalizedUrl: String,
        researchDir: File,
        maxBytes: Long,
        refererUrl: String?
    ): ExtractedImage {
        val reqBuilder = Request.Builder()
            .url(normalizedUrl)
            .header("Accept", "image/png,image/jpeg,image/webp,image/gif,image/bmp;q=0.9,*/*;q=0.1")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION} (Android; Local Image Cache)")
            .get()
        if (!refererUrl.isNullOrBlank() && isAllowedHttpUrl(refererUrl, allowLocalAddressesForTesting)) {
            reqBuilder.header("Referer", refererUrl)
        }

        return try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return img.copy(
                        downloadStatus = ImageDownloadStatus.FAILED,
                        errorReason = "Servidor respondió HTTP ${response.code}."
                    )
                }

                val rawMime = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
                if (rawMime == "image/svg+xml") {
                    return img.copy(
                        isSvg = true,
                        mimeType = rawMime,
                        downloadStatus = ImageDownloadStatus.UNSUPPORTED_FORMAT,
                        errorReason = "Imagen vectorial SVG: no ejecutable ni renderizable con decodificador raster nativo."
                    )
                }
                if (rawMime != null && rawMime !in ALLOWED_RASTER_MIMES && rawMime != "application/octet-stream") {
                    return img.copy(
                        mimeType = rawMime,
                        downloadStatus = ImageDownloadStatus.UNSUPPORTED_FORMAT,
                        errorReason = "Tipo de contenido no permitido o no gráfico ($rawMime)."
                    )
                }

                val contentLength = response.header("Content-Length")?.toLongOrNull()
                if (contentLength != null && contentLength > maxBytes) {
                    return img.copy(
                        mimeType = rawMime,
                        downloadStatus = ImageDownloadStatus.SKIPPED_LIMIT,
                        errorReason = "La imagen ($contentLength bytes) supera el límite permitido ($maxBytes bytes)."
                    )
                }

                val body = response.body ?: return img.copy(
                    downloadStatus = ImageDownloadStatus.FAILED,
                    errorReason = "Respuesta vacía sin datos de imagen."
                )

                val (bytes, exceeded) = readLimitedBytes(body.byteStream(), maxBytes)
                if (exceeded) {
                    return img.copy(
                        mimeType = rawMime,
                        downloadStatus = ImageDownloadStatus.SKIPPED_LIMIT,
                        errorReason = "La descarga superó el límite de seguridad (${maxBytes / 1024} KB)."
                    )
                }
                if (bytes.isEmpty()) {
                    return img.copy(
                        downloadStatus = ImageDownloadStatus.FAILED,
                        errorReason = "El archivo de imagen está vacío (0 bytes)."
                    )
                }

                val detectedFormat = detectImageMagic(bytes) ?: return img.copy(
                    mimeType = rawMime,
                    downloadStatus = ImageDownloadStatus.FAILED,
                    errorReason = "Los bytes descargados no corresponden a una imagen raster válida."
                )

                val hashPrefix = sha256Hex(normalizedUrl.toByteArray(Charsets.UTF_8)).take(16)
                val targetFile = File(researchDir, "$hashPrefix.${detectedFormat.extension}")
                val tempFile = File(researchDir, "$hashPrefix.${detectedFormat.extension}.tmp")
                tempFile.writeBytes(bytes)
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                img.copy(
                    mimeType = detectedFormat.mimeType,
                    byteSize = bytes.size.toLong(),
                    localPath = targetFile.absolutePath,
                    downloadStatus = ImageDownloadStatus.DOWNLOADED,
                    errorReason = null
                )
            }
        } catch (e: Exception) {
            img.copy(
                downloadStatus = ImageDownloadStatus.FAILED,
                errorReason = "No se pudo descargar la imagen: ${e.message ?: e.javaClass.simpleName}."
            )
        }
    }

    fun cleanupResearchImages(researchId: String) {
        val dir = File(imagesRootDir, sanitizeSegment(researchId))
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    fun cleanupTempFiles() {
        if (!imagesRootDir.exists()) return
        imagesRootDir.walkTopDown()
            .filter { it.isFile && (it.name.endsWith(".tmp") || it.name.endsWith(".part")) }
            .forEach { it.delete() }
    }

    internal data class ImageMagic(val mimeType: String, val extension: String)

    companion object {
        const val MAX_IMAGE_BYTES = 3L * 1024L * 1024L // 3 MB
        const val MAX_TOTAL_IMAGES_BYTES = 12L * 1024L * 1024L // 12 MB
        const val RHUB_IMAGES_DIR_NAME = "research_images"

        private val ALLOWED_RASTER_MIMES = setOf(
            "image/png",
            "image/jpeg",
            "image/jpg",
            "image/webp",
            "image/gif",
            "image/bmp",
            "image/x-ms-bmp"
        )

        internal fun readLimitedBytes(stream: InputStream, maxBytes: Long): Pair<ByteArray, Boolean> {
            val buffer = ByteArray(8 * 1024)
            val out = ByteArrayOutputStream()
            var total = 0L
            while (total < maxBytes) {
                val remaining = minOf(buffer.size.toLong(), maxBytes - total).toInt()
                val read = stream.read(buffer, 0, remaining)
                if (read == -1) break
                out.write(buffer, 0, read)
                total += read
            }
            val exceeded = if (total >= maxBytes) stream.read() != -1 else false
            return out.toByteArray() to exceeded
        }

        internal fun hasValidImageMagic(file: File): ImageMagic? = try {
            file.inputStream().use { stream ->
                val header = ByteArray(16)
                val read = stream.read(header)
                if (read <= 0) null else detectImageMagic(header.copyOf(read))
            }
        } catch (_: Exception) {
            null
        }

        fun isInsideDirectory(file: File, directory: File): Boolean = try {
            val dirPath = directory.canonicalFile.toPath()
            val filePath = file.canonicalFile.toPath()
            filePath.startsWith(dirPath)
        } catch (_: Exception) {
            false
        }

        fun isAllowedHttpUrl(url: String, allowLocalAddressesForTesting: Boolean = false): Boolean =
            NetworkSecurityGuard.validateExternalUrl(url, allowLocalAddressesForTesting) != null

        internal fun detectImageMagic(bytes: ByteArray): ImageMagic? {
            if (bytes.size < 4) return null
            // PNG: 89 50 4E 47 0D 0A 1A 0A
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
            ) return ImageMagic("image/png", "png")
            // JPEG: FF D8 FF
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
                return ImageMagic("image/jpeg", "jpg")
            }
            // GIF: GIF87a / GIF89a
            if (bytes.size >= 6 &&
                bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()
            ) return ImageMagic("image/gif", "gif")
            // WebP: RIFF....WEBP
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            ) return ImageMagic("image/webp", "webp")
            // BMP: BM
            if (bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
                return ImageMagic("image/bmp", "bmp")
            }
            return null
        }

        fun sanitizeSegment(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifEmpty { "default" }

        fun sha256Hex(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-256")
            return md.digest(bytes).joinToString("") { "%02x".format(it) }
        }

        fun defaultClient(allowLocalAddressesForTesting: Boolean = false): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .dns(NetworkSecurityGuard.SafeDns(allowLocalAddressesForTesting = allowLocalAddressesForTesting))
            .addNetworkInterceptor(
                NetworkSecurityGuard.SafeRedirectInterceptor(
                    allowLocalAddressesForTesting = allowLocalAddressesForTesting
                )
            )
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
