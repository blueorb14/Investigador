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
 * - IPv6 ULA (fc00::/7), link-local (fe80::/10), multicast y documentación (2001:db8::/32)
 * - IPv6 de transición o con IPv4 embebida:
 *   - IPv4-mapped (::ffff:0:0/96) e IPv4-translated (::ffff:0:0:0/96): valida la IPv4 embebida
 *   - IPv4-compatible (::/96, obsoleto): bloqueado completamente
 *   - NAT64 local-use (64:ff9b:1::/48): bloqueado completamente
 *   - NAT64 well-known (64:ff9b::/96): valida la IPv4 embebida (evita falsos bloqueos en redes móviles IPv6)
 *   - 6to4 (2002::/16): valida la IPv4 embebida
 *   - Teredo (2001::/32): valida la IPv4 de servidor y la IPv4 de cliente (invertida con XOR)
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
            if (host.contains(':') && host.contains('%')) return null
            val literalIp = parseLiteralIpIfPresent(host)
            if (host.contains(':') && literalIp == null) return null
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
        if (host.contains(':') && host.contains('%')) {
            return "Por seguridad, no se permiten direcciones IPv6 con identificador de zona local."
        }
        val literalIp = parseLiteralIpIfPresent(host)
        if (host.contains(':') && literalIp == null) {
            return "La dirección IPv6 no tiene un formato válido."
        }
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
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        val b4 = b[4].toInt() and 0xFF
        val b5 = b[5].toInt() and 0xFF

        // Unique Local Addresses fc00::/7
        if ((b0 and 0xFE) == 0xFC) return true
        // Link-local fe80::/10
        if (b0 == 0xFE && ((b1 and 0xC0) == 0x80)) return true

        // IPv4-compatible IPv6 ::/96 (obsoleto RFC 4291; incluye :: y ::1)
        val isIpv4Compatible = (0..11).all { b[it] == 0.toByte() }
        if (isIpv4Compatible) return true

        // IPv4-mapped IPv6: ::ffff:a.b.c.d (RFC 4291)
        val isIpv4Mapped = (0..9).all { b[it] == 0.toByte() } &&
            b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            return isBlockedIpv4Bytes(byteArrayOf(b[12], b[13], b[14], b[15]))
        }

        // IPv4-translated IPv6: ::ffff:0:0:0/96 (RFC 2765)
        val isIpv4Translated = (0..7).all { b[it] == 0.toByte() } &&
            b[8] == 0xFF.toByte() && b[9] == 0xFF.toByte() &&
            b[10] == 0.toByte() && b[11] == 0.toByte()
        if (isIpv4Translated) {
            return isBlockedIpv4Bytes(byteArrayOf(b[12], b[13], b[14], b[15]))
        }

        // NAT64 local-use: 64:ff9b:1::/48 (RFC 8215) -> siempre uso interno/local
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B && b4 == 0x00 && b5 == 0x01) {
            return true
        }

        // NAT64 well-known: 64:ff9b::/96 (RFC 6052) -> validar IPv4 embebida (permite IPv4 públicas legítimas)
        val isNat64WellKnown = b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B &&
            (4..11).all { b[it] == 0.toByte() }
        if (isNat64WellKnown) {
            return isBlockedIpv4Bytes(byteArrayOf(b[12], b[13], b[14], b[15]))
        }

        // 6to4: 2002::/16 (RFC 3056) -> validar IPv4 embebida en bytes 2..5
        if (b0 == 0x20 && b1 == 0x02) {
            return isBlockedIpv4Bytes(byteArrayOf(b[2], b[3], b[4], b[5]))
        }

        // Teredo: 2001:0000::/32 (RFC 4380) -> validar IPv4 servidor (4..7) y cliente XOR 0xFF (12..15)
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) {
            val serverIpv4 = byteArrayOf(b[4], b[5], b[6], b[7])
            val clientIpv4 = byteArrayOf(
                (b[12].toInt() xor 0xFF).toByte(),
                (b[13].toInt() xor 0xFF).toByte(),
                (b[14].toInt() xor 0xFF).toByte(),
                (b[15].toInt() xor 0xFF).toByte()
            )
            return isBlockedIpv4Bytes(serverIpv4) || isBlockedIpv4Bytes(clientIpv4)
        }

        // Documentación IPv6: 2001:0db8::/32 (RFC 3849)
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x0D && b3 == 0xB8) {
            return true
        }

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

    data class DowngradeTransition(
        val fromUrl: String,
        val toUrl: String,
        val fromHost: String,
        val toHost: String
    ) {
        fun toUserWarning(): String =
            "Advertencia de seguridad: la conexión pasó de HTTPS a HTTP sin cifrar durante una redirección ($fromHost → $toHost). El contenido recibido podría haber sido alterado en tránsito."
    }

    /**
     * Inspecciona la cadena completa de respuestas previas de OkHttp (de la más antigua a la más reciente)
     * para detectar cualquier transición HTTPS → HTTP en redirecciones simples o encadenadas.
     */
    fun findHttpsToHttpDowngrade(response: Response): DowngradeTransition? {
        val chain = mutableListOf<Response>()
        var current: Response? = response
        while (current != null) {
            chain.add(current)
            current = current.priorResponse
        }
        chain.reverse()
        for (i in 0 until chain.size - 1) {
            val fromReq = chain[i].request.url
            val toReq = chain[i + 1].request.url
            if (fromReq.isHttps && !toReq.isHttps) {
                return DowngradeTransition(
                    fromUrl = fromReq.toString(),
                    toUrl = toReq.toString(),
                    fromHost = fromReq.host,
                    toHost = toReq.host
                )
            }
        }
        return null
    }

    class SafeRedirectInterceptor(
        private val allowLocalAddressesForTesting: Boolean = false,
        private val onHttpsToHttpDowngrade: ((DowngradeTransition) -> Unit)? = null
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
                    val resolvedHttpUrl = req.url.resolve(location)
                    val resolved = resolvedHttpUrl?.toString()
                    if (resolvedHttpUrl == null || resolved == null ||
                        validateExternalUrl(resolved, allowLocalAddressesForTesting) == null
                    ) {
                        response.close()
                        throw IOException("Redirección bloqueada por política de seguridad de red.")
                    }
                    if (req.url.isHttps && !resolvedHttpUrl.isHttps) {
                        onHttpsToHttpDowngrade?.invoke(
                            DowngradeTransition(
                                fromUrl = req.url.toString(),
                                toUrl = resolved,
                                fromHost = req.url.host,
                                toHost = resolvedHttpUrl.host
                            )
                        )
                    }
                }
            }
            return response
        }
    }
}
