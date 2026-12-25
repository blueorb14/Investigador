package com.example.engine

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.Locale

/**
 * Guardia central de seguridad de red (0.3) contra SSRF, redirecciones hacia redes internas,
 * credenciales embebidas en URLs y esquemas peligrosos.
 *
 * Bloquea por defecto:
 * - Loopback (127.0.0.0/8, ::1, localhost, *.localhost)
 * - Direcciones no especificadas (0.0.0.0/8, ::)
 * - Redes privadas RFC 1918 (10/8, 172.16/12, 192.168/16)
 * - CGNAT (100.64.0.0/10)
 * - Link-local y metadatos cloud (169.254.0.0/16, fe80::/10)
 * - IPv6 ULA (fc00::/7) y multicast
 * - Direcciones IPv4 mapeadas en IPv6 (::ffff:a.b.c.d) cuando la IPv4 interna está bloqueada
 */
object NetworkSecurityGuard {

    fun validateExternalUrl(
        rawUrl: String,
        allowLocalAddressesForTesting: Boolean = false
    ): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null) return null
        val rawHost = uri.host?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (rawHost.isEmpty()) return null

        val host = rawHost.removePrefix("[").removeSuffix("]").trimEnd('.')
        if (host.isEmpty()) return null

        if (!allowLocalAddressesForTesting) {
            if (isBlockedHostname(host)) return null
            val literalIp = parseLiteralIpIfPresent(host)
            if (literalIp != null && isBlockedAddress(literalIp)) return null
        }
        return uri.toString()
    }

    fun hasBlockedReason(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "La URL está vacía."
        if (trimmed.any { it.isWhitespace() }) return "La URL no debe contener espacios."
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return "Formato de URL no válido."
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
            ?: return "La URL debe incluir el esquema http:// o https://."
        if (scheme != "http" && scheme != "https") {
            return "Esquema no permitido ($scheme). Solo se admiten URLs HTTP o HTTPS."
        }
        if (uri.rawUserInfo != null) {
            return "Por seguridad, no se permiten URLs con credenciales embebidas."
        }
        val rawHost = uri.host?.trim()?.lowercase(Locale.ROOT)
        if (rawHost.isNullOrBlank()) {
            return "La URL no contiene un dominio o host válido."
        }
        val host = rawHost.removePrefix("[").removeSuffix("]").trimEnd('.')
        if (isBlockedHostname(host)) {
            return "Por seguridad, no se permiten conexiones a direcciones locales o internas."
        }
        val literalIp = parseLiteralIpIfPresent(host)
        if (literalIp != null && isBlockedAddress(literalIp)) {
            return "Por seguridad, no se permiten conexiones a redes privadas, loopback o metadatos internos."
        }
        return null
    }

    fun isBlockedHostname(host: String): Boolean {
        val h = host.trim().lowercase(Locale.ROOT).trimEnd('.')
        return h == "localhost" ||
            h.endsWith(".localhost") ||
            h.endsWith(".local") ||
            h == "metadata.google.internal" ||
            h == "metadata" ||
            // Formas numéricas enteras u octales/hexadecimales comunes para ofuscar 127.0.0.1 / 169.254.169.254
            h.matches(Regex("^\\d+$")) ||
            h.matches(Regex("^0x[0-9a-f]+$"))
    }

    fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress ||
            address.isAnyLocalAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        return when {
            address is Inet4Address && bytes.size == 4 -> isBlockedIpv4Bytes(bytes)
            address is Inet6Address && bytes.size == 16 -> isBlockedIpv6Bytes(bytes)
            else -> true
        }
    }

    private fun isBlockedIpv4Bytes(b: ByteArray): Boolean {
        val o0 = b[0].toInt() and 0xFF
        val o1 = b[1].toInt() and 0xFF
        return when {
            o0 == 0 -> true // 0.0.0.0/8
            o0 == 10 -> true // 10.0.0.0/8
            o0 == 100 && o1 in 64..127 -> true // 100.64.0.0/10 CGNAT
            o0 == 127 -> true // 127.0.0.0/8 loopback
            o0 == 169 && o1 == 254 -> true // 169.254.0.0/16 link-local / cloud metadata
            o0 == 172 && o1 in 16..31 -> true // 172.16.0.0/12
            o0 == 192 && o1 == 168 -> true // 192.168.0.0/16
            o0 == 192 && o1 == 0 && (b[2].toInt() and 0xFF) == 0 -> true // 192.0.0.0/24
            o0 == 198 && (o1 == 18 || o1 == 19) -> true // 198.18.0.0/15 benchmarking
            o0 >= 224 -> true // multicast + reserved
            else -> false
        }
    }

    private fun isBlockedIpv6Bytes(b: ByteArray): Boolean {
        // IPv4-mapped IPv6: ::ffff:a.b.c.d
        val isIpv4Mapped = (0..9).all { b[it] == 0.toByte() } &&
            b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            return isBlockedIpv4Bytes(byteArrayOf(b[12], b[13], b[14], b[15]))
        }
        val b0 = b[0].toInt() and 0xFF
        // Unique Local Addresses fc00::/7
        if ((b0 and 0xFE) == 0xFC) return true
        // Link-local fe80::/10
        if (b0 == 0xFE && ((b[1].toInt() and 0xC0) == 0x80)) return true
        return false
    }

    private fun parseLiteralIpIfPresent(host: String): InetAddress? {
        val isIpv6 = host.contains(':')
        val isIpv4Literal = host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))
        if (!isIpv6 && !isIpv4Literal) return null
        return try {
            InetAddress.getByName(host)
        } catch (_: Exception) {
            null
        }
    }

    class SafeDns(
        private val delegate: Dns = Dns.SYSTEM,
        private val allowLocalAddressesForTesting: Boolean = false
    ) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val clean = hostname.trim().lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]").trimEnd('.')
            if (!allowLocalAddressesForTesting && isBlockedHostname(clean)) {
                throw UnknownHostException("Destino local o interno bloqueado por seguridad.")
            }
            val addresses = delegate.lookup(hostname)
            if (allowLocalAddressesForTesting) return addresses
            if (addresses.isEmpty() || addresses.any { isBlockedAddress(it) }) {
                throw UnknownHostException("Dirección de destino bloqueada por política de seguridad de red.")
            }
            return addresses
        }
    }

    class SafeRedirectInterceptor(
        private val allowLocalAddressesForTesting: Boolean = false
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            if (validateExternalUrl(req.url.toString(), allowLocalAddressesForTesting) == null) {
                throw IOException("URL bloqueada por política de seguridad de red.")
            }
            val response = chain.proceed(req)
            if (response.isRedirect) {
                val location = response.header("Location")
                if (!location.isNullOrBlank()) {
                    val resolved = req.url.resolve(location)?.toString()
                    if (resolved == null || validateExternalUrl(resolved, allowLocalAddressesForTesting) == null) {
                        response.close()
                        throw IOException("Redirección bloqueada por política de seguridad de red.")
                    }
                }
            }
            return response
        }
    }
}
