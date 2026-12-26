package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.ImageNotSupported
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.engine.DocumentImageLoader
import com.example.engine.DocumentImageSupport
import com.example.engine.ImageLoadResult
import com.example.model.ExtractedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

private const val BITMAP_CACHE_MAX_BYTES = 16 * 1024 * 1024 // 16 MB
private const val DEFAULT_MAX_DECODE_DIMENSION_PX = 1280

private object DecodedBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(BITMAP_CACHE_MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun put(key: String, bitmap: Bitmap) {
        if (bitmap.allocationByteCount <= BITMAP_CACHE_MAX_BYTES / 2) {
            cache.put(key, bitmap)
        }
    }
}

sealed class DocumentImageUiState {
    data object Loading : DocumentImageUiState()
    data class Ready(
        val bitmap: ImageBitmap,
        val widthPx: Int,
        val heightPx: Int
    ) : DocumentImageUiState()
    data class Unsupported(val reason: String) : DocumentImageUiState()
    data class Error(val reason: String, val canRetry: Boolean) : DocumentImageUiState()
}

/**
 * Decodifica una imagen raster desde bytes con muestreo (`inSampleSize`) para evitar OOM
 * y aplica orientación EXIF si está disponible.
 */
fun decodeSampledImageBitmapFromBytes(
    bytes: ByteArray,
    maxDimensionPx: Int = DEFAULT_MAX_DECODE_DIMENSION_PX
): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var inSampleSize = 1
    while (bounds.outWidth / inSampleSize > maxDimensionPx ||
        bounds.outHeight / inSampleSize > maxDimensionPx
    ) {
        inSampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply {
        this.inSampleSize = inSampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return null
    return applyExifOrientationIfNeeded(bytes, decoded)
}

private fun applyExifOrientationIfNeeded(bytes: ByteArray, bitmap: Bitmap): Bitmap {
    val orientation = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        else -> return bitmap
    }

    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

/**
 * Componente visual de imagen para documentos de investigación.
 *
 * - Carga local (prioritaria) y respaldo remoto HTTP/HTTPS seguro via [DocumentImageLoader].
 * - Mantiene proporciones naturales y límites razonables en móvil.
 * - Usa `alt` como `contentDescription` accesible, no como texto sustituto permanente.
 * - No expone rutas locales, nombres de archivo ni URLs crudas como contenido principal.
 */
@Composable
fun DocumentImageBlock(
    image: ExtractedImage?,
    fallbackAlt: String,
    fallbackRef: String,
    baseUrl: String? = null,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    imageLoader: DocumentImageLoader = DocumentImageLoader.shared
) {
    val accessibleDesc = remember(image, fallbackAlt) {
        DocumentImageSupport.accessibleImageDescription(image, fallbackAlt)
    }
    val remoteUrl = remember(image, fallbackRef, baseUrl) {
        DocumentImageSupport.resolveRemoteHttpUrl(image, fallbackRef, baseUrl)
    }
    val caption = remember(image) {
        image?.caption?.trim()?.takeIf { it.isNotEmpty() }
    }
    val requestKey = remember(image?.localPath, image?.url, fallbackRef, baseUrl) {
        "${image?.localPath.orEmpty()}|${image?.url.orEmpty()}|$fallbackRef|${baseUrl.orEmpty()}"
    }
    var retryCount by remember(requestKey) { mutableIntStateOf(0) }

    val uiState by produceState<DocumentImageUiState>(
        initialValue = DocumentImageUiState.Loading,
        key1 = requestKey,
        key2 = retryCount
    ) {
        value = DocumentImageUiState.Loading
        val loaded = imageLoader.load(
            image = image,
            fallbackReference = fallbackRef,
            baseUrl = baseUrl,
            bypassCache = retryCount > 0
        )
        value = when (loaded) {
            is ImageLoadResult.Loaded -> withContext(Dispatchers.Default) {
                val bitmapKey = "${loaded.cacheKey}@$DEFAULT_MAX_DECODE_DIMENSION_PX"
                val cachedBitmap = if (retryCount == 0) DecodedBitmapCache.get(bitmapKey) else null
                val bitmap = cachedBitmap ?: decodeSampledImageBitmapFromBytes(loaded.bytes)?.also {
                    DecodedBitmapCache.put(bitmapKey, it)
                }
                if (bitmap != null) {
                    DocumentImageUiState.Ready(
                        bitmap = bitmap.asImageBitmap(),
                        widthPx = bitmap.width,
                        heightPx = bitmap.height
                    )
                } else {
                    DocumentImageUiState.Error(
                        reason = "El archivo no pudo decodificarse como imagen válida.",
                        canRetry = remoteUrl != null
                    )
                }
            }
            is ImageLoadResult.UnsupportedFormat -> DocumentImageUiState.Unsupported(loaded.reason)
            is ImageLoadResult.Failed -> DocumentImageUiState.Error(
                reason = loaded.reason,
                canRetry = loaded.canRetry || (remoteUrl != null && !DocumentImageSupport.isSvgReference(remoteUrl, image))
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("document_image_block"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (val state = uiState) {
            DocumentImageUiState.Loading -> Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .semantics { contentDescription = "Cargando imagen: $accessibleDesc" }
                    .testTag("document_image_loading")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            is DocumentImageUiState.Ready -> {
                val isSmallGraphic = state.widthPx < 140 && state.heightPx < 140

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(if (isSmallGraphic) 12.dp else 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val imageModifier = if (isSmallGraphic) {
                            Modifier
                                .widthIn(max = 220.dp)
                                .heightIn(min = 24.dp, max = 160.dp)
                        } else {
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp, max = 360.dp)
                        }
                        Image(
                            bitmap = state.bitmap,
                            contentDescription = accessibleDesc,
                            contentScale = ContentScale.Fit,
                            modifier = imageModifier
                                .clip(MaterialTheme.shapes.small)
                                .testTag("document_image_rendered")
                        )
                    }
                }
            }

            is DocumentImageUiState.Unsupported -> ImageFallbackCard(
                icon = Icons.Outlined.ImageNotSupported,
                title = "Formato no compatible",
                message = state.reason,
                isError = false,
                remoteUrl = remoteUrl,
                onRetry = null,
                onOpenUrl = onOpenUrl
            )

            is DocumentImageUiState.Error -> ImageFallbackCard(
                icon = Icons.Outlined.BrokenImage,
                title = "No se pudo mostrar la imagen",
                message = state.reason,
                isError = true,
                remoteUrl = remoteUrl,
                onRetry = if (state.canRetry) {
                    { retryCount++ }
                } else {
                    null
                },
                onOpenUrl = onOpenUrl
            )
        }

        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

@Composable
private fun ImageFallbackCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    isError: Boolean,
    remoteUrl: String?,
    onRetry: (() -> Unit)?,
    onOpenUrl: (String) -> Unit
) {
    val accentColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            1.dp,
            if (isError) MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("document_image_error")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = accentColor
                    )
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (onRetry != null || remoteUrl != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onRetry != null) {
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag("document_image_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reintentar")
                        }
                    }
                    if (remoteUrl != null) {
                        TextButton(
                            onClick = { onOpenUrl(remoteUrl) },
                            modifier = Modifier.testTag("open_image_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.OpenInBrowser,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Abrir original")
                        }
                    }
                }
            }
        }
    }
}
