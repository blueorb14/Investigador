package com.example.engine.discovery

import com.example.engine.NetworkSecurityGuard
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Utilidades de transporte HTTPS seguro para proveedores académicos.
 *
 * Exige HTTPS sin degradación a HTTP, aplica [NetworkSecurityGuard.SafeDns] y
 * [NetworkSecurityGuard.SafeRedirectInterceptor], acota el tamaño de respuesta
 * y bloquea redirecciones fuera del host esperado cuando se envían credenciales.
 */
object DiscoveryHttpClient {

    const val MAX_API_RESPONSE_BYTES: Int = 4 * 1024 * 1024

    fun createClient(
        allowLocalAddressesForTesting: Boolean = false,
        enforceHttps: Boolean = true,
        allowedHostForCredentials: String? = null
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .dns(NetworkSecurityGuard.SafeDns(allowLocalAddressesForTesting = allowLocalAddressesForTesting))
            .addNetworkInterceptor(
                NetworkSecurityGuard.SafeRedirectInterceptor(
                    allowLocalAddressesForTesting = allowLocalAddressesForTesting
                )
            )
            .addNetworkInterceptor(
                Interceptor { chain ->
                    val request = chain.request()
                    if (enforceHttps && !request.url.scheme.equals("https", ignoreCase = true)) {
                        throw IOException("Se exige HTTPS para las consultas académicas.")
                    }
                    if (allowedHostForCredentials != null &&
                        !request.url.host.equals(allowedHostForCredentials, ignoreCase = true)
                    ) {
                        throw IOException("Redirección bloqueada: el destino no coincide con el host autorizado del proveedor.")
                    }
                    chain.proceed(request)
                }
            )
            .followRedirects(allowedHostForCredentials == null)
            .followSslRedirects(allowedHostForCredentials == null)
            .retryOnConnectionFailure(false)

        return builder.build()
    }

    suspend fun Call.awaitResponse(): Response =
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

    fun readLimitedBodyBytes(
        stream: InputStream,
        maxBytes: Int = MAX_API_RESPONSE_BYTES
    ): Pair<ByteArray, Boolean> {
        val buffer = ByteArray(8 * 1024)
        val output = ByteArrayOutputStream()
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
            truncated = stream.read() != -1
        }
        return output.toByteArray() to truncated
    }

    fun parseRetryAfterSeconds(rawHeader: String?): Long? {
        if (rawHeader.isNullOrBlank()) return null
        val trimmed = rawHeader.trim()
        return trimmed.toLongOrNull()?.takeIf { it >= 0L }
    }

    fun sanitizeHostForError(url: String): String = try {
        val lower = url.lowercase(Locale.ROOT)
        lower.substringAfter("://", lower).substringBefore('/').substringBefore('?')
    } catch (_: Exception) {
        "proveedor académico"
    }
}
