package com.example

import com.example.ui.UpdaterUiState
import com.example.updater.ApkInstallerHelper
import com.example.updater.CompatibilityStatus
import com.example.updater.GitHubHttpsRedirectInterceptor
import com.example.updater.GitHubUpdateClient
import com.example.updater.ReleaseMetadataParser
import com.example.updater.UpdateChannel
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateErrorKind
import kotlinx.coroutines.test.runTest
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Pruebas complementarias de cierre técnico de Acción 02 para el actualizador:
 * - Exclusión estricta de prereleases en canal Estable y detección Beta/Estable coherente.
 * - Lista de Releases vacía, errores HTTP (403/404/429/500/502/503) y errores de red.
 * - Ausencia total de cabeceras de autenticación o credenciales en consultas públicas.
 * - Rechazo de espacios intercalados en SHA-256 / Certificado SHA-256 en metadatos.
 * - Redirecciones válidas HTTPS de GitHub y bloqueo de destinos inseguros.
 * - Simulación aislada de transición versionCode 13 -> 14 (no equivale a prueba en dispositivo).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdaterAuditAction02Test {

    private val appId = "com.aistudio.researchhub.bhxkrn"
    private val currentCert = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7"
    private val otherCert = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
    private val validSha = "d".repeat(64)

    private fun mockHttp(code: Int, body: String, onRequest: ((Request) -> Unit)? = null): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                onRequest?.invoke(chain.request())
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    private fun releaseJson(
        tag: String,
        vc: Int,
        prerelease: Boolean,
        draft: Boolean = false,
        pkg: String = appId,
        sha: String = validSha,
        cert: String = currentCert,
        htmlUrl: String = "https://github.com/blueorb14/Investigador/releases/tag/$tag",
        apkUrl: String = "https://github.com/blueorb14/Investigador/releases/download/$tag/ResearchHub-$tag-debug.apk"
    ): String = """
        {
          "tag_name": "$tag",
          "name": "Research Hub $tag",
          "body": "- **versionCode:** `$vc`\n- **Paquete (applicationId):** `$pkg`\n- **SHA-256:** `$sha`\n- **Certificado SHA-256:** `$cert`",
          "draft": $draft,
          "prerelease": $prerelease,
          "published_at": "2026-12-26T16:45:00Z",
          "html_url": "$htmlUrl",
          "assets": [
            {
              "id": 401,
              "name": "ResearchHub-$tag-debug.apk",
              "size": 22000000,
              "content_type": "application/vnd.android.package-archive",
              "browser_download_url": "$apkUrl"
            },
            {
              "id": 402,
              "name": "ResearchHub-$tag-debug.apk.sha256",
              "size": 96,
              "content_type": "text/plain",
              "browser_download_url": "$apkUrl.sha256"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `beta policy is active by default and updater ui starts on beta`() {
        assertTrue(AppInfo.IS_BETA_CHANNEL)
        assertEquals(UpdateChannel.BETA, UpdaterUiState().selectedChannel)
    }

    @Test
    fun `public releases query uses https api github without auth headers cookies or tokens`() = runTest {
        var captured: Request? = null
        val client = mockHttp(200, "[]") { captured = it }

        val res = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = currentCert,
            channel = UpdateChannel.BETA,
            client = client
        ).checkForUpdates()

        assertTrue(res is UpdateCheckResult.UpToDate)
        val upToDate = res as UpdateCheckResult.UpToDate
        assertFalse(upToDate.hasAnyReleaseInChannel)
        assertEquals(UpdateChannel.BETA, upToDate.channel)

        assertNotNull(captured)
        assertEquals("https", captured!!.url.scheme)
        assertEquals("api.github.com", captured!!.url.host)
        assertNull(captured!!.header("Authorization"))
        assertNull(captured!!.header("Cookie"))
        assertNull(captured!!.url.queryParameter("access_token"))
        assertNull(captured!!.url.queryParameter("token"))
    }

    @Test
    fun `empty releases list reports no releases in both beta and stable channels`() = runTest {
        val beta = GitHubUpdateClient(
            channel = UpdateChannel.BETA,
            client = mockHttp(200, "[]")
        ).checkForUpdates() as UpdateCheckResult.UpToDate
        assertFalse(beta.hasAnyReleaseInChannel)
        assertEquals(UpdateChannel.BETA, beta.channel)

        val stable = GitHubUpdateClient(
            channel = UpdateChannel.STABLE,
            client = mockHttp(200, "[]")
        ).checkForUpdates() as UpdateCheckResult.UpToDate
        assertFalse(stable.hasAnyReleaseInChannel)
        assertEquals(UpdateChannel.STABLE, stable.channel)
    }

    @Test
    fun `stable excludes prereleases even with higher versionCode while beta accepts newer beta`() = runTest {
        val payload = "[" +
            releaseJson(tag = "v0.3.0.0.2.0.2026-vc99-beta", vc = 99, prerelease = true) + "," +
            releaseJson(tag = "v0.3.0.0.2.0.2026-vc14-stable", vc = 14, prerelease = false) +
            "]"

        val stableRes = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = currentCert,
            channel = UpdateChannel.STABLE,
            client = mockHttp(200, payload)
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals(14, stableRes.release.releaseVersionCode)
        assertFalse(stableRes.release.isPrerelease)

        val betaRes = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = currentCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, payload)
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals(99, betaRes.release.releaseVersionCode)
        assertTrue(betaRes.release.isPrerelease)
    }

    @Test
    fun `rejects whitespace inside sha256 and cert sha256 release metadata`() {
        val spacedSha = validSha.substring(0, 32) + " " + validSha.substring(32)
        val bodyWithSpacedSha = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `$appId`
            - **SHA-256:** `$spacedSha`
            - **Certificado SHA-256:** `$currentCert`
        """.trimIndent()
        val parsedSha = ReleaseMetadataParser.parse(bodyWithSpacedSha)
        assertNull(parsedSha.apkSha256)
        assertNotNull(parsedSha.metadataValidationError)

        val spacedCert = currentCert.substring(0, 32) + " " + currentCert.substring(32)
        val bodyWithSpacedCert = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `$appId`
            - **SHA-256:** `$validSha`
            - **Certificado SHA-256:** `$spacedCert`
        """.trimIndent()
        val parsedCert = ReleaseMetadataParser.parse(bodyWithSpacedCert)
        assertNull(parsedCert.certSha256)
        assertNotNull(parsedCert.metadataValidationError)
    }

    @Test
    fun `maps additional http errors 502 and 503 and malformed json safely`() = runTest {
        for (code in listOf(500, 502, 503)) {
            val err = GitHubUpdateClient(
                channel = UpdateChannel.BETA,
                client = mockHttp(code, "{\"message\":\"upstream\"}")
            ).checkForUpdates() as UpdateCheckResult.Error
            assertEquals(UpdateErrorKind.SERVER_ERROR, err.kind)
        }

        val ioErr = GitHubUpdateClient(
            channel = UpdateChannel.BETA,
            client = OkHttpClient.Builder().addInterceptor { throw IOException("timeout") }.build()
        ).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.NO_CONNECTION, ioErr.kind)

        val badJson = GitHubUpdateClient(
            channel = UpdateChannel.BETA,
            client = mockHttp(200, "not-json")
        ).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.INVALID_RESPONSE, badJson.kind)
    }

    @Test
    fun `redirect interceptor allows official github https redirect and blocks unsafe targets`() {
        val req = Request.Builder()
            .url("https://github.com/blueorb14/Investigador/releases/download/v14/app.apk")
            .build()
        val client = OkHttpClient.Builder().build()

        // Válida: HTTPS github.com -> objects.githubusercontent.com
        val okResp = GitHubHttpsRedirectInterceptor.intercept(
            redirectChain(client, req, "https://objects.githubusercontent.com/github-production-release-asset/12345")
        )
        assertEquals(302, okResp.code)

        // Bloqueadas: degradación HTTP, dominio externo, credenciales embebidas
        for (bad in listOf(
            "http://objects.githubusercontent.com/asset",
            "https://evil.example.org/asset.apk",
            "https://token:secret@github.com/asset.apk"
        )) {
            var blocked = false
            try {
                GitHubHttpsRedirectInterceptor.intercept(redirectChain(client, req, bad))
            } catch (_: IOException) {
                blocked = true
            }
            assertTrue("Debió bloquear redirección insegura: $bad", blocked)
        }
    }

    @Test
    fun `simulated isolated vc13 to vc14 beta upgrade validates metadata and compatibility`() = runTest {
        // Prueba unitaria aislada (no modifica app/build.gradle.kts ni sustituye prueba en dispositivo real)
        val payload = "[${releaseJson(tag = "v0.3.0.0.2.0.2026-vc14-sim", vc = 14, prerelease = true)}]"
        val res = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = currentCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, payload)
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable

        assertEquals(14, res.release.releaseVersionCode)
        assertEquals(true, res.release.certCompatible)
        assertTrue(res.release.isPrerelease)
        assertNull(res.release.compatibilityWarning)

        val compatOk = ApkInstallerHelper.evaluateCompatibility(appId, 13L, currentCert, appId, "0.3.0.0.2", 14L, currentCert)
        assertEquals(CompatibilityStatus.COMPATIBLE, compatOk.status)
        assertTrue(compatOk.isCompatible)

        val compatBadSig = ApkInstallerHelper.evaluateCompatibility(appId, 13L, currentCert, appId, "0.3.0.0.2", 14L, otherCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, compatBadSig.status)
        assertFalse(compatBadSig.isCompatible)

        val compatSameVc = ApkInstallerHelper.evaluateCompatibility(appId, 13L, currentCert, appId, "0.3.0.0.2", 13L, currentCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_VERSION_CODE, compatSameVc.status)
        assertFalse(compatSameVc.isCompatible)

        val compatWrongPkg = ApkInstallerHelper.evaluateCompatibility(appId, 13L, currentCert, "com.other.app", "0.3.0.0.2", 14L, currentCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_PACKAGE, compatWrongPkg.status)
        assertFalse(compatWrongPkg.isCompatible)
    }

    private fun redirectChain(client: OkHttpClient, req: Request, location: String): Interceptor.Chain =
        object : Interceptor.Chain {
            override fun request() = req
            override fun proceed(request: Request): Response = Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(302)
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
