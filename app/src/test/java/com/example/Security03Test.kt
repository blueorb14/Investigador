package com.example

import com.example.engine.ImageAssetManager
import com.example.engine.NetworkSecurityGuard
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import com.example.io.RhubFormatManager
import com.example.io.ShareHelper
import com.example.io.TextImportManager
import com.example.model.ExtractedImage
import com.example.model.ExtractionDiagnostics
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import com.example.updater.GitHubHttpsRedirectInterceptor
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pruebas de regresión de seguridad para Research Hub 0.3:
 * - Protección SSRF (loopback, privadas RFC1918, CGNAT, link-local/metadata, IPv6 ULA, IPv4-mapped IPv6).
 * - Rechazo de credenciales embebidas, hostnames numéricos y redirecciones a redes internas.
 * - Confinamiento canónico de rutas de imágenes locales.
 * - Lectura acotada en TextImportManager contra OOM.
 * - Eliminación de localPath arbitrario y protección Zip Slip en RhubFormatManager.
 * - Validación de esquemas en ShareHelper.openExternalUrl.
 * - Bloqueo de degradación HTTP/host ajeno en redirecciones del actualizador.
 */
class Security03Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `blocks loopback private metadata cgnat multicast ula and ipv4-mapped ipv6 urls`() {
        val blocked = listOf(
            "http://localhost/admin",
            "http://sub.localhost/secret",
            "http://service.local/api",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://127.0.0.1/",
            "http://127.0.0.2:8080/internal",
            "http://0.0.0.0/",
            "http://10.0.0.1/",
            "http://172.16.5.10/",
            "http://192.168.1.1/",
            "http://169.254.169.254/latest/meta-data/",
            "http://100.64.0.1/",
            "http://224.0.0.1/",
            "http://[::1]/",
            "http://[fe80::1]/",
            "http://[fc00::1]/",
            "http://[::ffff:127.0.0.1]/",
            "http://[::ffff:169.254.169.254]/",
            "http://2130706433/",
            "http://0x7f000001/",
            "https://user:pass@example.com/private",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/html,<h1>x</h1>"
        )
        for (url in blocked) {
            assertNull("Debió bloquearse: $url", NetworkSecurityGuard.validateExternalUrl(url))
            assertTrue("UrlValidator debió rechazar: $url", UrlValidator.validate(url) is UrlValidationResult.Invalid)
        }

        val allowed = listOf(
            "https://example.org/article",
            "http://example.com/research",
            "https://en.wikipedia.org/wiki/Cryptography"
        )
        for (url in allowed) {
            assertEquals(url, NetworkSecurityGuard.validateExternalUrl(url))
            assertTrue(UrlValidator.validate(url) is UrlValidationResult.Valid)
        }
    }

    @Test(expected = UnknownHostException::class)
    fun `safe dns rejects hostname resolving to private or metadata address`() {
        val fakeDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByName("169.254.169.254"))
        }
        NetworkSecurityGuard.SafeDns(delegate = fakeDns).lookup("rebind.example.org")
    }

    @Test
    fun `safe redirect interceptor blocks redirect from public host to loopback or metadata`() {
        val interceptor = NetworkSecurityGuard.SafeRedirectInterceptor()
        val req = Request.Builder().url("https://example.org/start").build()
        val client = OkHttpClient.Builder().build()

        var threw = false
        try {
            interceptor.intercept(object : Interceptor.Chain {
                override fun request() = req
                override fun proceed(request: Request): Response = Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://127.0.0.1:8080/internal")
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
            })
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Debe bloquear redirección hacia loopback", threw)
    }

    @Test
    fun `image asset manager enforces canonical confinement and blocks ssrf urls`() = runTest {
        val rootDir = tempFolder.newFolder("img_root")
        val outsideSecret = tempFolder.newFile("secret_outside.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01))
        }
        val manager = ImageAssetManager(imagesRootDir = rootDir)
        val out = manager.downloadImagesForResearch(
            researchId = "res_sec",
            images = listOf(
                ExtractedImage(
                    id = "img_ssrf",
                    alt = "Metadata",
                    url = "http://169.254.169.254/latest/meta-data/"
                ),
                ExtractedImage(
                    id = "img_escape",
                    alt = "Escape",
                    url = "https://example.org/ok.png",
                    localPath = outsideSecret.absolutePath,
                    downloadStatus = ImageDownloadStatus.DOWNLOADED
                )
            )
        )
        assertEquals(ImageDownloadStatus.FAILED, out[0].downloadStatus)
        assertNull(out[0].localPath)

        // isInsideDirectory debe rechazar cualquier ruta fuera de researchDir
        val researchDir = File(rootDir, "res_sec")
        assertFalse(ImageAssetManager.isInsideDirectory(outsideSecret, researchDir))
        assertTrue(ImageAssetManager.isInsideDirectory(File(researchDir, "abc.png"), researchDir))
    }

    @Test
    fun `text import manager rejects oversized stream incrementally without loading full body`() {
        var bytesRead = 0L
        val limit = 5L * 1024L * 1024L
        val endlessStream = object : InputStream() {
            override fun read(): Int {
                bytesRead++
                return 'a'.code
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                bytesRead += len
                for (i in off until off + len) b[i] = 'a'.code.toByte()
                return len
            }
        }
        val result = TextImportManager().importByExtension(endlessStream, "huge.txt", "text/plain")
        assertTrue(result.isFailure)
        // Debe abortar poco después del límite de 5 MB, no consumir indefinidamente
        assertTrue("Leyó demasiado: $bytesRead bytes", bytesRead < limit + 64 * 1024)
    }

    @Test
    fun `rhub import strips arbitrary non-zip localPath even when local file exists`() {
        val localSecret = tempFolder.newFile("local_device_file.png").apply {
            writeBytes("SECRET".toByteArray())
        }
        val rhub = RhubFormatManager()
        val maliciousPath = localSecret.absolutePath.replace("\\", "\\\\")
        val manifestJson = """{"format":"RHUB","formatVersion":"1.0","appVersion":"0.3.0.0.0.2026","appPublicVersion":"0.3","researchId":"res-sec","title":"Malicioso","queryDescription":"test","expectedResults":"","createdAt":100,"updatedAt":200,"exportedAt":200,"sourceCount":1,"status":"COMPLETED","progressPercent":100,"summary":"s","development":"d","supplementaryMaterial":"","provisionalSynthesis":""}"""
        val sourcesJson = """{"formatVersion":"1.0","sources":[{"id":"src-1","inputType":"URL","originalUrl":"https://example.org","finalUrl":"https://example.org","title":"Ejemplo","consultedAt":100,"httpStatusCode":200,"extractedContent":"Texto","extractionStatus":"EXTRACTED","verificationStatus":"UNVERIFIED","diagnostics":{"extractedImages":[{"id":"img_fake","alt":"Inyectada","url":"https://example.org/x.png","localPath":"$maliciousPath","downloadStatus":"DOWNLOADED"}]}}]}"""
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("sources.json"))
            zos.write(sourcesJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val imported = rhub.importFromStream(
            ByteArrayInputStream(baos.toByteArray()),
            "sec_test.rhub",
            targetImagesDir = tempFolder.newFolder("rhub_imgs_out")
        ).getOrThrow()

        val importedImg = imported.sources.first().diagnostics!!.extractedImages.first()
        assertNull("Nunca debe conservar un localPath arbitrario del archivo externo", importedImg.localPath)
        assertEquals(ImageDownloadStatus.DETECTED, importedImg.downloadStatus)
    }

    @Test
    fun `rhub import rejects zip slip path traversal entries`() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("pwn".toByteArray())
            zos.closeEntry()
        }
        val result = RhubFormatManager().importFromStream(ByteArrayInputStream(baos.toByteArray()), "slip.rhub")
        assertTrue(result.isFailure)
    }

    @Test
    fun `share helper allows only http and https external schemes`() {
        assertTrue(ShareHelper.isAllowedExternalScheme("https://github.com/blueorb14/Investigador"))
        assertTrue(ShareHelper.isAllowedExternalScheme("http://example.org"))
        assertFalse(ShareHelper.isAllowedExternalScheme("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(ShareHelper.isAllowedExternalScheme("file:///etc/passwd"))
        assertFalse(ShareHelper.isAllowedExternalScheme("javascript:alert(1)"))
        assertFalse(ShareHelper.isAllowedExternalScheme("content://com.android.contacts/data"))
        assertFalse(ShareHelper.isAllowedExternalScheme(""))
    }

    @Test
    fun `updater redirect interceptor blocks downgrade to http and non-github hosts`() {
        val req = Request.Builder()
            .url("https://api.github.com/repos/blueorb14/Investigador/releases")
            .build()
        val client = OkHttpClient.Builder().build()

        for (target in listOf(
            "http://github.com/blueorb14/Investigador/releases",
            "https://evil.example.org/app.apk",
            "https://user:pass@github.com/app.apk"
        )) {
            var blocked = false
            try {
                GitHubHttpsRedirectInterceptor.intercept(object : Interceptor.Chain {
                    override fun request() = req
                    override fun proceed(request: Request): Response = Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", target)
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
                })
            } catch (_: IOException) {
                blocked = true
            }
            assertTrue("Debió bloquear redirección a: $target", blocked)
        }
    }
}
