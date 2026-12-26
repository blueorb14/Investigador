package com.example.engine

import com.example.AppInfo
import com.example.io.DocumentFormatter
import com.example.model.ExtractedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

sealed class ImageLoadResult {
    data class Loaded(
        val bytes: ByteArray,
        val mimeType: String,
        val fromCache: Boolean,
        val isLocal: Boolean,
        val cacheKey: String
    ) : ImageLoadResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Loaded) return false
            return bytes.contentEquals(other.bytes) &&
                mimeType == other.mimeType &&
                fromCache == other.fromCache &&
                isLocal == other.isLocal &&
                cacheKey == other.cacheKey
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + fromCache.hashCode()
            result = 31 * result + isLocal.hashCode()
            result = 31 * result + cacheKey.hashCode()
            return result
        }
    }

    data class UnsupportedFormat(val reason: String) : ImageLoadResult()
    data class Failed(val reason: String, val canRetry: Boolean = false) : ImageLoadResult()
}

data class ImageLoaderStats(
    val cacheHits: Int,
    val localReads: Int,
    val networkFetches: Int,
    val cachedEntries: Int,
    val cachedBytes: Long
)

/**
 * Cargador unificado de bytes de imagen para la vista de detalle.
 *
 * Orden de resolución:
 * 1. Rechaza explícitamente SVG (sin decodificador raster nativo).
 * 2. Intenta el archivo local guardado (`localPath`) si existe y supera magic bytes,
 *    independientemente de un `downloadStatus` antiguo/desactualizado.
 * 3. Si no hay archivo local válido, descarga de forma segura la URL HTTP/HTTPS resuelta
 *    mediante [NetworkSecurityGuard], con límite de tamaño y validación de magic bytes.
 * 4. Mantiene caché LRU acotada en memoria para evitar descargas y lecturas repetidas.
 */
class DocumentImageLoader(
    private val allowLocalAddressesForTesting: Boolean = false,
    private val client: OkHttpClient = ImageAssetManager.defaultClient(allowLocalAddressesForTesting),
    private val maxImageBytes: Long = ImageAssetManager.MAX_IMAGE_BYTES,
    private val maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES
) {
    private data class CachedEntry(val bytes: ByteArray, val mimeType: String, val isLocal: Boolean)

    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, CachedEntry>(16, 0.75f, true) {}
    private var cachedBytes: Long = 0L

    private val cacheHitsCount = AtomicInteger(0)
    private val localReadsCount = AtomicInteger(0)
    private val networkFetchesCount = AtomicInteger(0)

    suspend fun load(
        image: ExtractedImage?,
        fallbackReference: String,
        baseUrl: String? = null,
        bypassCache: Boolean = false
    ): ImageLoadResult = withContext(Dispatchers.IO) {
        val remoteUrl = DocumentImageSupport.resolveRemoteHttpUrl(image, fallbackReference, baseUrl)

        if (DocumentImageSupport.isSvgReference(remoteUrl ?: fallbackReference, image)) {
            return@withContext ImageLoadResult.UnsupportedFormat(
                "Imagen vectorial SVG no compatible con el visor integrado."
            )
        }

        // 1. Intentar carga local primero si existe una ruta almacenada
        val localPath = image?.localPath?.trim()?.takeIf { it.isNotEmpty() }
        var localFailureReason: String? = null
        if (localPath != null) {
            val localKey = "local:$localPath"
            if (!bypassCache) {
                getFromCache(localKey)?.let { hit ->
                    cacheHitsCount.incrementAndGet()
                    return@withContext ImageLoadResult.Loaded(
                        bytes = hit.bytes,
                        mimeType = hit.mimeType,
                        fromCache = true,
                        isLocal = true,
                        cacheKey = localKey
                    )
                }
            }

            when (val localResult = readLocalFile(localPath, localKey)) {
                is ImageLoadResult.Loaded -> {
                    putInCache(localKey, localResult.bytes, localResult.mimeType, isLocal = true)
                    return@withContext localResult
                }
                is ImageLoadResult.Failed -> {
                    localFailureReason = localResult.reason
                }
                is ImageLoadResult.UnsupportedFormat -> {
                    return@withContext localResult
                }
            }
        }

        // 2. Respaldo remoto seguro (para registros antiguos, archivos eliminados o imágenes importadas por URL)
        if (remoteUrl != null) {
            val urlKey = "url:$remoteUrl"
            if (!bypassCache) {
                getFromCache(urlKey)?.let { hit ->
                    cacheHitsCount.incrementAndGet()
                    return@withContext ImageLoadResult.Loaded(
                        bytes = hit.bytes,
                        mimeType = hit.mimeType,
                        fromCache = true,
                        isLocal = false,
                        cacheKey = urlKey
                    )
                }
            }

            val remoteResult = fetchRemoteImage(remoteUrl, urlKey, baseUrl)
            if (remoteResult is ImageLoadResult.Loaded) {
                putInCache(urlKey, remoteResult.bytes, remoteResult.mimeType, isLocal = false)
            }
            return@withContext remoteResult
        }

        // 3. Sin archivo local válido ni URL HTTP/HTTPS utilizable
        if (fallbackReference.startsWith(DocumentFormatter.RHUB_IMAGE_SCHEME) && image == null) {
            return@withContext ImageLoadResult.Failed(
                reason = "No se encontró el recurso asociado a esta imagen.",
                canRetry = false
            )
        }

        return@withContext ImageLoadResult.Failed(
            reason = localFailureReason ?: "Imagen no disponible para visualización.",
            canRetry = false
        )
    }

    fun stats(): ImageLoaderStats = synchronized(cacheLock) {
        ImageLoaderStats(
            cacheHits = cacheHitsCount.get(),
            localReads = localReadsCount.get(),
            networkFetches = networkFetchesCount.get(),
            cachedEntries = cache.size,
            cachedBytes = cachedBytes
        )
    }

    fun clearCache() {
        synchronized(cacheLock) {
            cache.clear()
            cachedBytes = 0L
        }
    }

    private fun readLocalFile(path: String, cacheKey: String): ImageLoadResult {
        val file = File(path)
        if (!file.isFile) {
            return ImageLoadResult.Failed(
                reason = "El archivo local de la imagen no existe.",
                canRetry = false
            )
        }
        val length = file.length()
        if (length <= 0L) {
            return ImageLoadResult.Failed(
                reason = "El archivo local de la imagen está vacío.",
                canRetry = false
            )
        }
        if (length > maxImageBytes) {
            return ImageLoadResult.Failed(
                reason = "La imagen local supera el límite máximo permitido.",
                canRetry = false
            )
        }
        return try {
            localReadsCount.incrementAndGet()
            val bytes = file.readBytes()
            val magic = ImageAssetManager.detectImageMagic(bytes)
                ?: return ImageLoadResult.Failed(
                    reason = "El archivo local no corresponde a una imagen válida.",
                    canRetry = false
                )
            ImageLoadResult.Loaded(
                bytes = bytes,
                mimeType = magic.mimeType,
                fromCache = false,
                isLocal = true,
                cacheKey = cacheKey
            )
        } catch (_: Exception) {
            ImageLoadResult.Failed(
                reason = "No se pudo leer el archivo local de la imagen.",
                canRetry = false
            )
        }
    }

    private fun fetchRemoteImage(
        remoteUrl: String,
        cacheKey: String,
        refererUrl: String?
    ): ImageLoadResult {
        if (!ImageAssetManager.isAllowedHttpUrl(remoteUrl, allowLocalAddressesForTesting)) {
            return ImageLoadResult.Failed(
                reason = "URL de imagen no permitida por política de seguridad.",
                canRetry = false
            )
        }

        val reqBuilder = Request.Builder()
            .url(remoteUrl)
            .header("Accept", "image/png,image/jpeg,image/webp,image/gif,image/bmp;q=0.9,*/*;q=0.1")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION} (Android; Image Viewer)")
            .get()
        if (!refererUrl.isNullOrBlank() &&
            ImageAssetManager.isAllowedHttpUrl(refererUrl, allowLocalAddressesForTesting)
        ) {
            reqBuilder.header("Referer", refererUrl)
        }

        return try {
            networkFetchesCount.incrementAndGet()
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return ImageLoadResult.Failed(
                        reason = "No se pudo cargar la imagen (HTTP ${response.code}).",
                        canRetry = response.code >= 500 || response.code == 429 || response.code == 408
                    )
                }

                val rawMime = response.header("Content-Type")
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase(Locale.ROOT)
                if (rawMime == "image/svg+xml") {
                    return ImageLoadResult.UnsupportedFormat(
                        "Imagen vectorial SVG no compatible con el visor integrado."
                    )
                }
                if (rawMime != null && rawMime !in ALLOWED_MIME_TYPES && rawMime != "application/octet-stream") {
                    return ImageLoadResult.UnsupportedFormat(
                        "Formato no compatible ($rawMime)."
                    )
                }

                val contentLength = response.header("Content-Length")?.toLongOrNull()
                if (contentLength != null && contentLength > maxImageBytes) {
                    return ImageLoadResult.Failed(
                        reason = "La imagen supera el límite máximo permitido.",
                        canRetry = false
                    )
                }

                val body = response.body ?: return ImageLoadResult.Failed(
                    reason = "El servidor devolvió una respuesta vacía.",
                    canRetry = true
                )

                val (bytes, exceeded) = ImageAssetManager.readLimitedBytes(body.byteStream(), maxImageBytes)
                if (exceeded) {
                    return ImageLoadResult.Failed(
                        reason = "La imagen supera el límite máximo de descarga.",
                        canRetry = false
                    )
                }
                if (bytes.isEmpty()) {
                    return ImageLoadResult.Failed(
                        reason = "La imagen descargada está vacía.",
                        canRetry = true
                    )
                }

                val magic = ImageAssetManager.detectImageMagic(bytes)
                    ?: return ImageLoadResult.Failed(
                        reason = "El contenido recibido no es una imagen raster válida.",
                        canRetry = false
                    )

                ImageLoadResult.Loaded(
                    bytes = bytes,
                    mimeType = magic.mimeType,
                    fromCache = false,
                    isLocal = false,
                    cacheKey = cacheKey
                )
            }
        } catch (_: Exception) {
            ImageLoadResult.Failed(
                reason = "No se pudo descargar la imagen. Comprueba tu conexión.",
                canRetry = true
            )
        }
    }

    private fun getFromCache(key: String): CachedEntry? = synchronized(cacheLock) {
        cache[key]
    }

    private fun putInCache(key: String, bytes: ByteArray, mimeType: String, isLocal: Boolean) {
        val entrySize = bytes.size.toLong()
        if (entrySize <= 0L || entrySize > maxCacheBytes) return
        synchronized(cacheLock) {
            cache.remove(key)?.let { prev -> cachedBytes -= prev.bytes.size.toLong() }
            val iter = cache.entries.iterator()
            while (cachedBytes + entrySize > maxCacheBytes && iter.hasNext()) {
                val evicted = iter.next()
                cachedBytes -= evicted.value.bytes.size.toLong()
                iter.remove()
            }
            cache[key] = CachedEntry(bytes, mimeType, isLocal)
            cachedBytes += entrySize
        }
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES = 16L * 1024L * 1024L // 16 MB acotados

        private val ALLOWED_MIME_TYPES = setOf(
            "image/png",
            "image/jpeg",
            "image/jpg",
            "image/webp",
            "image/gif",
            "image/bmp",
            "image/x-ms-bmp"
        )

        val shared: DocumentImageLoader by lazy { DocumentImageLoader() }
    }
}
