package com.example.engine

import com.example.AppInfo
import com.example.model.ExtractionDiagnostics
import com.example.model.SourceExtractionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ExtractionResult(
    val originalUrl: String,
    val finalUrl: String?,
    val title: String,
    val extractedText: String,
    val httpStatusCode: Int?,
    val contentMimeType: String?,
    val status: SourceExtractionStatus,
    val errorDetail: String?,
    val consultedAt: Long = System.currentTimeMillis(),
    val diagnostics: ExtractionDiagnostics? = null
)

class UrlExtractor(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun extract(
        rawUrl: String,
        onProgress: (percent: Int, stepLabel: String) -> Unit = { _, _ -> }
    ): ExtractionResult = withContext(Dispatchers.IO) {
        onProgress(10, "Validando URL…")
        val validation = UrlValidator.validate(rawUrl)
        if (validation is UrlValidationResult.Invalid) {
            return@withContext ExtractionResult(
                originalUrl = rawUrl.trim(),
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.INVALID_URL,
                errorDetail = validation.reason
            )
        }

        val valid = validation as UrlValidationResult.Valid
        onProgress(25, "Conectando con ${valid.host}…")

        val request = Request.Builder()
            .url(valid.normalizedUrl)
            .header(
                "User-Agent",
                "ResearchHub/${AppInfo.PUBLIC_VERSION} (Android; Local Research Client)"
            )
            .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.5")
            .header("Accept-Language", "es-ES,es;q=0.9,en;q=0.8")
            .get()
            .build()

        val call = client.newCall(request)
        try {
            call.awaitResponse().use { response ->
                onProgress(55, "Respuesta HTTP ${response.code} recibida…")
                val finalUrl = response.request.url.toString()
                val code = response.code
                val contentType = response.header("Content-Type")?.lowercase()
                val downgradeWarning = NetworkSecurityGuard.findHttpsToHttpDowngrade(response)?.toUserWarning()

                if (!response.isSuccessful) {
                    val (status, message) = mapHttpError(code, response.message)
                    val fullMessage = if (downgradeWarning != null) "$message\n$downgradeWarning" else message
                    return@withContext ExtractionResult(
                        originalUrl = valid.normalizedUrl,
                        finalUrl = finalUrl,
                        title = "",
                        extractedText = "",
                        httpStatusCode = code,
                        contentMimeType = contentType,
                        status = status,
                        errorDetail = fullMessage
                    )
                }

                onProgress(70, "Leyendo contenido disponible…")
                val body = response.body
                if (body == null) {
                    return@withContext ExtractionResult(
                        originalUrl = valid.normalizedUrl,
                        finalUrl = finalUrl,
                        title = "",
                        extractedText = "",
                        httpStatusCode = code,
                        contentMimeType = contentType,
                        status = SourceExtractionStatus.EMPTY_CONTENT,
                        errorDetail = "El servidor devolvió una respuesta sin cuerpo de contenido."
                    )
                }

                val mimeOnly = contentType?.substringBefore(';')?.trim()
                if (mimeOnly != null && !isSupportedTextMime(mimeOnly)) {
                    return@withContext ExtractionResult(
                        originalUrl = valid.normalizedUrl,
                        finalUrl = finalUrl,
                        title = "",
                        extractedText = "",
                        httpStatusCode = code,
                        contentMimeType = mimeOnly,
                        status = SourceExtractionStatus.EMPTY_CONTENT,
                        errorDetail = "Tipo de contenido no textual ($mimeOnly). Solo se admiten páginas HTML o texto plano."
                    )
                }

                val (bytes, downloadTruncated) = readLimitedBytes(body.byteStream(), MAX_DOWNLOAD_BYTES)
                if (bytes.isEmpty()) {
                    return@withContext ExtractionResult(
                        originalUrl = valid.normalizedUrl,
                        finalUrl = finalUrl,
                        title = "",
                        extractedText = "",
                        httpStatusCode = code,
                        contentMimeType = mimeOnly,
                        status = SourceExtractionStatus.EMPTY_CONTENT,
                        errorDetail = "La página devolvió contenido vacío."
                    )
                }

                val charset = response.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                val rawBody = String(bytes, charset)

                onProgress(85, "Extrayendo título y texto…")
                if (mimeOnly == "text/plain" || mimeOnly == "text/markdown") {
                    val trimmed = rawBody.trim().take(AppInfo.MAX_EXTRACTED_TEXT_CHARS)
                    return@withContext if (trimmed.isEmpty()) {
                        ExtractionResult(
                            originalUrl = valid.normalizedUrl,
                            finalUrl = finalUrl,
                            title = "",
                            extractedText = "",
                            httpStatusCode = code,
                            contentMimeType = mimeOnly,
                            status = SourceExtractionStatus.EMPTY_CONTENT,
                            errorDetail = "El archivo de texto está vacío."
                        )
                    } else {
                        val lineCount = trimmed.lines().count { it.isNotBlank() }
                        ExtractionResult(
                            originalUrl = valid.normalizedUrl,
                            finalUrl = finalUrl,
                            title = trimmed.lineSequence().firstOrNull()?.take(100)?.trim().orEmpty(),
                            extractedText = trimmed,
                            httpStatusCode = code,
                            contentMimeType = mimeOnly,
                            status = SourceExtractionStatus.EXTRACTED,
                            errorDetail = null,
                            diagnostics = ExtractionDiagnostics(
                                contentSourceKind = "Texto plano",
                                selectedContainer = mimeOnly,
                                paragraphsCount = lineCount,
                                extractedChars = trimmed.length,
                                pageAccessible = true,
                                sourceIdentified = true,
                                integrityState = if (rawBody.trim().length > AppInfo.MAX_EXTRACTED_TEXT_CHARS || downloadTruncated) {
                                    "PARCIAL"
                                } else {
                                    "COMPLETA_ESTRUCTURALMENTE"
                                },
                                factualVerificationState = "NO_VERIFICADA",
                                rawBodyBytes = bytes.size,
                                downloadTruncated = downloadTruncated,
                                textTruncated = rawBody.trim().length > AppInfo.MAX_EXTRACTED_TEXT_CHARS,
                                potentiallyIncomplete = rawBody.trim().length > AppInfo.MAX_EXTRACTED_TEXT_CHARS || downloadTruncated,
                                warnings = listOfNotNull(downgradeWarning)
                            )
                        )
                    }
                }

                val parsedResult = parseHtmlDocument(
                    html = rawBody,
                    originalUrl = valid.normalizedUrl,
                    finalUrl = finalUrl,
                    httpStatusCode = code,
                    mimeType = mimeOnly,
                    rawBodyBytes = bytes.size,
                    downloadTruncated = downloadTruncated
                )
                return@withContext if (downgradeWarning != null) {
                    val existingDiag = parsedResult.diagnostics ?: ExtractionDiagnostics()
                    parsedResult.copy(
                        diagnostics = existingDiag.copy(
                            warnings = (listOf(downgradeWarning) + existingDiag.warnings).distinct()
                        )
                    )
                } else {
                    parsedResult
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.CANCELLED,
                errorDetail = "Operación cancelada por el usuario."
            )
        } catch (e: SocketTimeoutException) {
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.TIMEOUT,
                errorDetail = "Tiempo de espera agotado al conectar con ${valid.host}. Comprueba la conexión o intenta más tarde."
            )
        } catch (e: UnknownHostException) {
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.NETWORK_ERROR,
                errorDetail = "No se pudo resolver el dominio '${valid.host}'. Verifica la dirección o tu conexión a internet."
            )
        } catch (e: ConnectException) {
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.NETWORK_ERROR,
                errorDetail = "Conexión rechazada por ${valid.host}."
            )
        } catch (e: SSLException) {
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.NETWORK_ERROR,
                errorDetail = "Error de certificado o conexión segura TLS/SSL: ${e.message ?: "no verificable"}."
            )
        } catch (e: IOException) {
            val detail = if (e.message?.contains("too many follow-up requests", ignoreCase = true) == true) {
                "Demasiadas redirecciones al acceder a la URL."
            } else {
                "Error de red al descargar la página: ${e.message ?: e.javaClass.simpleName}."
            }
            return@withContext ExtractionResult(
                originalUrl = valid.normalizedUrl,
                finalUrl = null,
                title = "",
                extractedText = "",
                httpStatusCode = null,
                contentMimeType = null,
                status = SourceExtractionStatus.NETWORK_ERROR,
                errorDetail = detail
            )
        }
    }

    internal fun parseHtmlDocument(
        html: String,
        originalUrl: String,
        finalUrl: String?,
        httpStatusCode: Int?,
        mimeType: String?,
        rawBodyBytes: Int? = html.toByteArray(Charsets.UTF_8).size,
        downloadTruncated: Boolean = false
    ): ExtractionResult {
        val doc: Document = Jsoup.parse(html, finalUrl ?: originalUrl)
        val rawTitle = doc.title().trim()
            .ifEmpty { doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty() }
            .ifEmpty { doc.selectFirst("h1")?.text()?.trim().orEmpty() }

        val metaDescription = doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?.ifEmpty { doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim().orEmpty() }
            .orEmpty()

        val scriptCount = doc.select("script").size
        val hasSpaMarkers = doc.selectFirst("#root, #app, #__next, [data-reactroot]") != null
        val lowerHtml = html.lowercase()
        val mentionsJsRequired = lowerHtml.contains("enable javascript") ||
            lowerHtml.contains("javascript is required") ||
            lowerHtml.contains("activa javascript") ||
            lowerHtml.contains("habilitar javascript")
        val mentionsCaptchaOrProtection = lowerHtml.contains("cf-browser-verification") ||
            lowerHtml.contains("challenge-platform") ||
            lowerHtml.contains("just a moment...") ||
            lowerHtml.contains("attention required! | cloudflare")
        val hasPasswordForm = doc.select("input[type=password]").isNotEmpty()
        val isJsHint = hasSpaMarkers || mentionsJsRequired

        val selection = ContentContainerSelector.selectAndClean(doc, finalUrl ?: originalUrl)
        val parsed = StructuredContentParser.parse(
            selection = selection,
            baseUrl = finalUrl ?: originalUrl,
            metaDescription = metaDescription,
            requiresDynamicJsHint = isJsHint,
            rawBodyBytes = rawBodyBytes,
            downloadTruncated = downloadTruncated
        )
        val combinedText = parsed.markdown
        val diagnostics = parsed.diagnostics

        if (mentionsCaptchaOrProtection && combinedText.length < 400) {
            return ExtractionResult(
                originalUrl = originalUrl,
                finalUrl = finalUrl,
                title = rawTitle,
                extractedText = "",
                httpStatusCode = httpStatusCode,
                contentMimeType = mimeType,
                status = SourceExtractionStatus.BLOCKED_OR_PROTECTED,
                errorDetail = "La página parece protegida contra extracción automática (verificación o cortafuegos). No se ha eludido ninguna protección.",
                diagnostics = diagnostics.copy(
                    pageAccessible = false,
                    integrityState = "FALLIDA",
                    factualVerificationState = "NO_VERIFICADA",
                    potentiallyIncomplete = true,
                    warnings = diagnostics.warnings + "Se detectó un posible desafío de protección anti-bot."
                )
            )
        }

        if (hasPasswordForm && combinedText.length < 300) {
            return ExtractionResult(
                originalUrl = originalUrl,
                finalUrl = finalUrl,
                title = rawTitle,
                extractedText = "",
                httpStatusCode = httpStatusCode,
                contentMimeType = mimeType,
                status = SourceExtractionStatus.REQUIRES_AUTH,
                errorDetail = "La página parece requerir inicio de sesión o autenticación para consultar su contenido.",
                diagnostics = diagnostics.copy(
                    pageAccessible = false,
                    integrityState = "FALLIDA",
                    factualVerificationState = "NO_VERIFICADA",
                    potentiallyIncomplete = true,
                    warnings = diagnostics.warnings + "Se detectó un formulario de inicio de sesión."
                )
            )
        }

        if (combinedText.isBlank()) {
            val isJsLikely = isJsHint || scriptCount >= 2
            return ExtractionResult(
                originalUrl = originalUrl,
                finalUrl = finalUrl,
                title = rawTitle,
                extractedText = "",
                httpStatusCode = httpStatusCode,
                contentMimeType = mimeType,
                status = if (isJsLikely) {
                    SourceExtractionStatus.JS_REQUIRED
                } else {
                    SourceExtractionStatus.EMPTY_CONTENT
                },
                errorDetail = if (isJsLikely) {
                    "No se encontró texto estático. Es probable que el contenido dependa de JavaScript y requiera un navegador completo."
                } else {
                    "La página se descargó pero no contiene texto extraíble."
                },
                diagnostics = diagnostics.copy(
                    pageAccessible = true,
                    integrityState = "FALLIDA",
                    factualVerificationState = "NO_VERIFICADA",
                    potentiallyIncomplete = true,
                    requiresDynamicJs = isJsLikely,
                    warnings = diagnostics.warnings + if (isJsLikely) {
                        "No se recuperó contenido estático; probable dependencia de JavaScript."
                    } else {
                        "HTTP 200 recibido pero el contenedor principal no contenía texto."
                    }
                )
            )
        }

        if (combinedText.length < 180 && isJsHint) {
            return ExtractionResult(
                originalUrl = originalUrl,
                finalUrl = finalUrl,
                title = rawTitle,
                extractedText = combinedText,
                httpStatusCode = httpStatusCode,
                contentMimeType = mimeType,
                status = SourceExtractionStatus.JS_REQUIRED,
                errorDetail = "Solo se encontró un fragmento mínimo de texto; el contenido principal probablemente depende de JavaScript.",
                diagnostics = diagnostics.copy(
                    pageAccessible = true,
                    integrityState = "PARCIAL",
                    factualVerificationState = "NO_VERIFICADA",
                    potentiallyIncomplete = true,
                    requiresDynamicJs = true,
                    warnings = diagnostics.warnings + "Contenido parcialmente recuperable: se conservó el texto estático disponible, pero faltaría contenido dinámico (JS)."
                )
            )
        }

        return ExtractionResult(
            originalUrl = originalUrl,
            finalUrl = finalUrl,
            title = rawTitle,
            extractedText = combinedText,
            httpStatusCode = httpStatusCode,
            contentMimeType = mimeType,
            status = SourceExtractionStatus.EXTRACTED,
            errorDetail = null,
            diagnostics = diagnostics
        )
    }

    private fun isSupportedTextMime(mime: String): Boolean {
        return mime.startsWith("text/") ||
            mime == "application/xhtml+xml" ||
            mime == "application/xml"
    }

    private fun mapHttpError(code: Int, reason: String?): Pair<SourceExtractionStatus, String> {
        val suffix = reason?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when (code) {
            401 -> SourceExtractionStatus.REQUIRES_AUTH to
                "La página requiere autenticación (HTTP 401)$suffix. No se intenta omitir restricciones de acceso."
            403 -> SourceExtractionStatus.BLOCKED_OR_PROTECTED to
                "Acceso denegado o protegido (HTTP 403)$suffix. El sitio no permite extraer este contenido."
            404 -> SourceExtractionStatus.HTTP_ERROR to
                "Página no encontrada (HTTP 404)$suffix."
            410 -> SourceExtractionStatus.HTTP_ERROR to
                "El recurso ya no está disponible (HTTP 410)$suffix."
            429 -> SourceExtractionStatus.BLOCKED_OR_PROTECTED to
                "Demasiadas solicitudes al servidor (HTTP 429)$suffix. Inténtalo más tarde."
            in 500..599 -> SourceExtractionStatus.HTTP_ERROR to
                "Error interno del servidor remoto (HTTP $code)$suffix."
            else -> SourceExtractionStatus.HTTP_ERROR to
                "Respuesta HTTP no exitosa ($code)$suffix."
        }
    }

    private fun readLimitedBytes(stream: java.io.InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
        val buffer = ByteArray(8 * 1024)
        val output = java.io.ByteArrayOutputStream()
        var total = 0
        var truncated = false
        while (total < maxBytes) {
            val remaining = maxBytes - total
            val read = stream.read(buffer, 0, minOf(buffer.size, remaining))
            if (read == -1) break
            output.write(buffer, 0, read)
            total += read
        }
        if (total >= maxBytes) {
            // Sondear un byte adicional para confirmar si realmente quedó contenido sin leer
            truncated = stream.read() != -1
        }
        return output.toByteArray() to truncated
    }

    private suspend fun Call.awaitResponse(): Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (continuation.isActive) {
                        continuation.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }

    companion object {
        private const val MAX_DOWNLOAD_BYTES = 2 * 1024 * 1024 // 2 MB cap for moderate RAM devices

        fun defaultClient(allowLocalAddressesForTesting: Boolean = false): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .dns(NetworkSecurityGuard.SafeDns(allowLocalAddressesForTesting = allowLocalAddressesForTesting))
            .addNetworkInterceptor(
                NetworkSecurityGuard.SafeRedirectInterceptor(
                    allowLocalAddressesForTesting = allowLocalAddressesForTesting
                )
            )
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
    }
}
