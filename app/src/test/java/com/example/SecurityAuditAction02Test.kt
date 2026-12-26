package com.example

import com.example.engine.NetworkSecurityGuard
import com.example.engine.UrlExtractor
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import com.example.model.SourceExtractionStatus
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Pruebas de regresión de seguridad para Acción 02:
 * - Cobertura IPv6 completa (NAT64, NAT64 local, 6to4, Teredo, IPv4-compatible, IPv4-translated,
 *   documentación, identificadores de zona) y ausencia de falsos positivos en IPv6 globales legítimas.
 * - Detección y advertencia de degradación HTTPS -> HTTP en redirecciones simples y encadenadas,
 *   manteniendo URLs HTTP directas y bloqueo SSRF intactos.
 */
class SecurityAuditAction02Test {

    @Test
    fun `blocks dangerous ipv6 transition embedded and special ranges`() {
        val blockedUrls = listOf(
            // NAT64 well-known (64:ff9b::/96) con IPv4 embebida no pública
            "http://[64:ff9b::127.0.0.1]/",
            "http://[64:ff9b::7f00:1]/",
            "http://[64:ff9b::10.0.0.1]/",
            "http://[64:ff9b::172.16.5.10]/",
            "http://[64:ff9b::192.168.1.1]/",
            "http://[64:ff9b::169.254.169.254]/",
            "http://[64:ff9b::100.64.0.1]/",
            "http://[64:ff9b::0.0.0.0]/",
            // NAT64 local-use (64:ff9b:1::/48) siempre bloqueado
            "http://[64:ff9b:1::1]/",
            "http://[64:ff9b:1::93.184.216.34]/",
            "http://[64:ff9b:1:abcd::1]/",
            // 6to4 (2002::/16) con IPv4 embebida no pública
            "http://[2002:7f00:0001::1]/",
            "http://[2002:0a00:0001::1]/",
            "http://[2002:ac10:0001::1]/",
            "http://[2002:c0a8:0101::1]/",
            "http://[2002:a9fe:a9fe::1]/",
            "http://[2002:6440:0001::1]/",
            "http://[2002:0000:0000::1]/",
            // Teredo (2001::/32) con servidor o cliente (XOR 0xFF) no público
            "http://[2001:0000:5db8:d822:0000:0000:80ff:fffe]/", // cliente 127.0.0.1 invertido
            "http://[2001:0000:a9fe:a9fe:0000:0000:a247:27dd]/", // servidor 169.254.169.254
            "http://[2001:0000:0a00:0001:0000:0000:f7f7:f7f7]/", // servidor 10.0.0.1
            // IPv4-compatible (::/96, obsoleto)
            "http://[::]/",
            "http://[::1]/",
            "http://[::127.0.0.1]/",
            "http://[::169.254.169.254]/",
            "http://[::10.0.0.1]/",
            "http://[::93.184.216.34]/",
            // IPv4-translated (::ffff:0:0:0/96) con IPv4 no pública
            "http://[::ffff:0:127.0.0.1]/",
            "http://[::ffff:0:169.254.169.254]/",
            // Documentación IPv6 (2001:db8::/32)
            "http://[2001:db8::1]/",
            // Zone ID local en IPv6
            "http://[fe80::1%25eth0]/"
        )

        for (url in blockedUrls) {
            assertNull("Debió bloquearse IPv6: $url", NetworkSecurityGuard.validateExternalUrl(url))
            assertTrue(
                "UrlValidator debió rechazar IPv6: $url",
                UrlValidator.validate(url) is UrlValidationResult.Invalid
            )
        }
    }

    @Test
    fun `allows legitimate public ipv6 and public nat64 without false positives`() {
        val allowedUrls = listOf(
            "https://[2001:4860:4860::8888]/",
            "https://[2606:4700:4700::1111]/",
            "https://[2a00:1450:4001:812::200e]/",
            // NAT64 well-known hacia IPv4 pública (93.184.216.34)
            "https://[64:ff9b::93.184.216.34]/",
            // 6to4 con IPv4 pública (93.184.216.34 = 5db8:d822)
            "https://[2002:5db8:d822::1]/",
            // Teredo con servidor (93.184.216.34) y cliente (8.8.8.8 -> f7f7:f7f7) públicos
            "https://[2001:0000:5db8:d822:0000:0000:f7f7:f7f7]/"
        )

        for (url in allowedUrls) {
            assertNotNull("No debió bloquearse IPv6 pública legítima: $url", NetworkSecurityGuard.validateExternalUrl(url))
            assertTrue(
                "UrlValidator debió aceptar IPv6 pública legítima: $url",
                UrlValidator.validate(url) is UrlValidationResult.Valid
            )
        }
    }

    @Test
    fun `isBlockedAddress handles raw ipv6 byte arrays including ipv4-mapped and teredo`() {
        val rawIpv4MappedLoopback = Inet6Address.getByAddress(
            null,
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 127, 0, 0, 1)
        )
        assertTrue(NetworkSecurityGuard.isBlockedAddress(rawIpv4MappedLoopback))

        val rawIpv4MappedPublic = Inet6Address.getByAddress(
            null,
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 93, 184.toByte(), 216.toByte(), 34)
        )
        assertFalse(NetworkSecurityGuard.isBlockedAddress(rawIpv4MappedPublic))

        val rawNat64Local = Inet6Address.getByAddress(
            null,
            byteArrayOf(0, 0x64, 0xFF.toByte(), 0x9B.toByte(), 0, 1, 0, 0, 0, 0, 0, 0, 93, 184.toByte(), 216.toByte(), 34)
        )
        assertTrue(NetworkSecurityGuard.isBlockedAddress(rawNat64Local))
    }

    @Test(expected = UnknownHostException::class)
    fun `safe dns blocks hostname resolving to nat64 local or teredo internal address`() {
        val fakeDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByName("64:ff9b::169.254.169.254"))
        }
        NetworkSecurityGuard.SafeDns(delegate = fakeDns).lookup("rebind6.example.org")
    }

    @Test
    fun `safe redirect interceptor reports https to http downgrade and still blocks ssrf`() {
        val downgrades = mutableListOf<NetworkSecurityGuard.DowngradeTransition>()
        val interceptor = NetworkSecurityGuard.SafeRedirectInterceptor(
            onHttpsToHttpDowngrade = { downgrades.add(it) }
        )
        val client = OkHttpClient.Builder().build()

        // 1) HTTPS -> HTTP público: se advierte sin bloquear
        val publicReq = Request.Builder().url("https://example.org/start").build()
        val resp = interceptor.intercept(fakeChain(client, publicReq, 302, "http://plain.example.com/article"))
        assertEquals(302, resp.code)
        assertEquals(1, downgrades.size)
        assertEquals("example.org", downgrades[0].fromHost)
        assertEquals("plain.example.com", downgrades[0].toHost)

        // 2) HTTPS -> HTTP hacia IPv6 NAT64 privada: debe bloquearse antes de seguir
        var blocked = false
        try {
            interceptor.intercept(fakeChain(client, publicReq, 302, "http://[64:ff9b::127.0.0.1]/secret"))
        } catch (_: IOException) {
            blocked = true
        }
        assertTrue("Debe bloquear redirección HTTPS->HTTP hacia NAT64 loopback", blocked)
    }

    @Test
    fun `url extractor warns on chained https to https to http redirect`() = runTest {
        val hop1Req = Request.Builder().url("https://a.example.org/1").build()
        val hop2Req = Request.Builder().url("https://b.example.org/2").build()
        val finalReq = Request.Builder().url("http://c.example.com/final").build()

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor {
                val hop1Resp = Response.Builder()
                    .request(hop1Req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .build()
                val hop2Resp = Response.Builder()
                    .request(hop2Req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .priorResponse(hop1Resp)
                    .build()
                Response.Builder()
                    .request(finalReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .priorResponse(hop2Resp)
                    .body("<html><head><title>Prueba</title></head><body><p>Contenido degradado a HTTP.</p></body></html>"
                        .toResponseBody("text/html; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val result = UrlExtractor(client = fakeClient).extract("https://a.example.org/1")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        assertNotNull(result.diagnostics)
        assertTrue(
            "Debe incluir advertencia HTTPS->HTTP",
            result.diagnostics!!.warnings.any { it.contains("HTTPS a HTTP") && it.contains("b.example.org → c.example.com") }
        )
    }

    @Test
    fun `url extractor allows direct http url without downgrade warning`() = runTest {
        val req = Request.Builder().url("http://example.com/direct").build()
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor {
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("<html><head><title>Directo</title></head><body><p>Texto directo por HTTP.</p></body></html>"
                        .toResponseBody("text/html; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val result = UrlExtractor(client = fakeClient).extract("http://example.com/direct")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        assertFalse(
            "No debe emitir advertencia de degradación para HTTP directo",
            result.diagnostics!!.warnings.any { it.contains("HTTPS a HTTP") }
        )
    }

    @Test
    fun `url extractor warns on transient downgrade even when chain returns to https`() = runTest {
        val hop1Req = Request.Builder().url("https://a.example.org/1").build()
        val hop2Req = Request.Builder().url("http://b.example.org/2").build()
        val finalReq = Request.Builder().url("https://c.example.com/final").build()

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor {
                val hop1Resp = Response.Builder().request(hop1Req).protocol(Protocol.HTTP_1_1).code(302).message("Found").build()
                val hop2Resp = Response.Builder().request(hop2Req).protocol(Protocol.HTTP_1_1).code(302).message("Found").priorResponse(hop1Resp).build()
                Response.Builder()
                    .request(finalReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .priorResponse(hop2Resp)
                    .body("Texto plano tras salto inseguro.".toResponseBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
            }
            .build()

        val result = UrlExtractor(client = fakeClient).extract("https://a.example.org/1")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        assertTrue(
            "Debe detectar salto intermedio HTTPS->HTTP en texto plano",
            result.diagnostics!!.warnings.any { it.contains("HTTPS a HTTP") && it.contains("a.example.org → b.example.org") }
        )
    }

    private fun fakeChain(
        client: OkHttpClient,
        req: Request,
        statusCode: Int,
        location: String
    ): Interceptor.Chain = object : Interceptor.Chain {
        override fun request() = req
        override fun proceed(request: Request): Response = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(statusCode)
            .message("Found")
            .header("Location", location)
            .body("".toResponseBody(null))
            .build()
        override fun connection() = null
        override fun call() = client.newCall(req)
        override fun connectTimeoutMillis() = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis() = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis() = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
    }
}
