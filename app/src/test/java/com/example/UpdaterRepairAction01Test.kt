package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.updater.ApkInstallerHelper
import com.example.updater.ApkUpdateDownloader
import com.example.updater.AvailableReleaseInfo
import com.example.updater.CompatibilityStatus
import com.example.updater.GitHubUpdateClient
import com.example.updater.Sha256VerificationResult
import com.example.updater.UpdateChannel
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdatePreferences
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pruebas específicas de ACCIÓN 01 — Reparación integral del sistema de actualizaciones.
 * Cubre los 10 criterios de aceptación: comparación por versionCode, rechazo de versiones
 * iguales o inferiores, canales Estable vs Beta, selección de APK/SHA-256 válidos,
 * descarga íntegra, rechazo de hash/firma/metadatos inconsistentes, reintento acotado
 * con reanudación, bloqueo de HTML falso y reproducción del estado real de 16 prereleases.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdaterRepairAction01Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val appId = "com.aistudio.researchhub.bhxkrn"
    private val validCert = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7"
    private val otherCert = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun mockHttp(code: Int, body: String, contentType: String = "application/json"): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "ERR")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            })
            .build()

    private fun releaseJson(
        tag: String,
        vc: Int?,
        pkg: String = appId,
        cert: String = validCert,
        sha: String = "a".repeat(64),
        draft: Boolean = false,
        prerelease: Boolean = true,
        publishedAt: String = "2026-12-26T15:56:26Z",
        includeApk: Boolean = true,
        apkSize: Long = 22_543_643L,
        apkName: String = "ResearchHub-$tag-debug.apk",
        apkUrl: String = "https://github.com/blueorb14/Investigador/releases/download/$tag/$apkName",
        includeCompanionSha: Boolean = true,
        shaName: String = "$apkName.sha256"
    ): String {
        val vcLine = if (vc != null) "- **versionCode:** `$vc`\\n" else ""
        val assetsJson = if (includeApk) {
            val shaAsset = if (includeCompanionSha) {
                """,
                {
                  "id": 202,
                  "name": "$shaName",
                  "size": 96,
                  "content_type": "text/plain",
                  "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/$tag/$shaName"
                }"""
            } else {
                ""
            }
            """
            [
              {
                "id": 201,
                "name": "$apkName",
                "size": $apkSize,
                "content_type": "application/vnd.android.package-archive",
                "browser_download_url": "$apkUrl"
              }$shaAsset
            ]
            """.trimIndent()
        } else {
            "[]"
        }
        return """
            {
              "tag_name": "$tag",
              "name": "Research Hub $tag",
              "body": "## Research Hub `$tag`\n${vcLine}- **Paquete (applicationId):** `$pkg`\n- **SHA-256:** `$sha`\n- **Certificado SHA-256:** `$cert`",
              "draft": $draft,
              "prerelease": $prerelease,
              "published_at": "$publishedAt",
              "html_url": "https://github.com/blueorb14/Investigador/releases/tag/$tag",
              "assets": $assetsJson
            }
        """.trimIndent()
    }

    @Test
    fun `1 and 2 - compares by versionCode first and rejects equal or lower versionCode even with higher tag`() = runTest {
        // Caso real de riesgo: tag más alto (0.3.0.0.2) pero mismo versionCode=13 -> debe rechazarse
        val sameVcHigherTag = "[${releaseJson(tag = "v0.3.0.0.2.0.2026-vc13-aaa1111", vc = 13, prerelease = true)}]"
        val resEqual = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            installedCertSha256 = validCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, sameVcHigherTag)
        ).checkForUpdates()
        assertTrue(resEqual is UpdateCheckResult.UpToDate)

        // Downgrade de versionCode=12 con tag aparentemente superior -> debe rechazarse
        val lowerVcHigherTag = "[${releaseJson(tag = "v0.4.0.0.0.2026-vc12-bbb2222", vc = 12, prerelease = true)}]"
        val resLower = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            installedCertSha256 = validCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, lowerVcHigherTag)
        ).checkForUpdates()
        assertTrue(resLower is UpdateCheckResult.UpToDate)

        // Selección correcta entre dos releases: vc=14 gana sobre vc=12 aunque el tag de vc=12 parezca mayor
        val both = "[" +
            releaseJson(tag = "v0.9.0.0.0.2026-vc12-old", vc = 12, prerelease = true) + "," +
            releaseJson(tag = "v0.3.0.0.1.0.2026-vc14-new", vc = 14, prerelease = true) +
            "]"
        val resHigher = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            installedCertSha256 = validCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, both)
        ).checkForUpdates()
        assertTrue(resHigher is UpdateCheckResult.UpdateAvailable)
        assertEquals(14, (resHigher as UpdateCheckResult.UpdateAvailable).release.releaseVersionCode)
    }

    @Test
    fun `3 - distinguishes empty stable channel from up to date beta channel and persists preference`() = runTest {
        val allPrereleases = "[" +
            releaseJson(tag = "v0.3.0.0.2.0.2026-vc14-beta", vc = 14, prerelease = true) +
            "]"
        val stableResult = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            channel = UpdateChannel.STABLE,
            client = mockHttp(200, allPrereleases)
        ).checkForUpdates() as UpdateCheckResult.UpToDate
        assertEquals(UpdateChannel.STABLE, stableResult.channel)
        assertFalse(stableResult.hasAnyReleaseInChannel)

        val betaResult = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, allPrereleases)
        ).checkForUpdates()
        assertTrue(betaResult is UpdateCheckResult.UpdateAvailable)
        assertTrue((betaResult as UpdateCheckResult.UpdateAvailable).release.isPrerelease)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UpdatePreferences(ctx, "test_channel_prefs_action01")
        assertEquals(UpdateChannel.BETA, prefs.selectedChannel(UpdateChannel.BETA))
        prefs.setSelectedChannel(UpdateChannel.STABLE)
        assertEquals(UpdateChannel.STABLE, prefs.selectedChannel(UpdateChannel.BETA))
    }

    @Test
    fun `4 - skips zero-byte apk, non-github apk url, wrong applicationId and picks valid fallback release`() = runTest {
        val payload = "[" +
            releaseJson(tag = "v0.3.0.0.5-vc17-noapk", vc = 17, includeApk = false) + "," +
            releaseJson(tag = "v0.3.0.0.4-vc16-empty", vc = 16, apkSize = 0L) + "," +
            releaseJson(tag = "v0.3.0.0.3-vc15-evil", vc = 15, apkUrl = "https://evil.example.org/app.apk") + "," +
            releaseJson(tag = "v0.3.0.0.2-vc14-wrongpkg", vc = 14, pkg = "com.other.app") + "," +
            releaseJson(tag = "v0.3.0.0.2-vc14-good", vc = 14, pkg = appId, apkSize = 20_000_000L) +
            "]"
        val result = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = validCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, payload)
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable

        assertEquals("v0.3.0.0.2-vc14-good", result.release.tagName)
        assertEquals(14, result.release.releaseVersionCode)
    }

    @Test
    fun `4 - does not pair unrelated sha256 file when multiple apks exist`() {
        val client = GitHubUpdateClient()
        val assets = listOf(
            com.example.updater.GitHubReleaseAsset(
                id = 1,
                name = "ResearchHub-v14-debug.apk",
                sizeBytes = 1000L,
                browserDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v14/ResearchHub-v14-debug.apk"
            ),
            com.example.updater.GitHubReleaseAsset(
                id = 2,
                name = "other-tool.apk",
                sizeBytes = 1000L,
                browserDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v14/other-tool.apk"
            ),
            com.example.updater.GitHubReleaseAsset(
                id = 3,
                name = "other-tool.apk.sha256",
                sizeBytes = 90L,
                browserDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v14/other-tool.apk.sha256"
            )
        )
        val apk = client.selectApkAsset(assets)
        assertEquals("ResearchHub-v14-debug.apk", apk?.name)
        assertNull(client.selectCompanionSha256Asset(assets, apk))
    }

    @Test
    fun `5 and 6 - rejects conflicting sha256 between companion file and release metadata`() = runTest {
        val dir = tempFolder.newFolder("upd_conflict_sha")
        val apkBytes = "PK\u0003\u0004FAKE_VALID_BYTES".toByteArray()
        val shaAssetHash = sha256Of(apkBytes)
        val bodyHash = "f".repeat(64)

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = if (url.endsWith(".sha256")) {
                    "$shaAssetHash  ResearchHub-v14-debug.apk".toResponseBody("text/plain".toMediaType())
                } else {
                    apkBytes.toResponseBody("application/octet-stream".toMediaType())
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            })
            .build()

        val release = AvailableReleaseInfo(
            tagName = "v0.3.1-vc14-test",
            title = "Research Hub 0.3.1",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.3.1-vc14-test",
            apkAssetName = "ResearchHub-v14-debug.apk",
            apkSizeBytes = apkBytes.size.toLong(),
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1-vc14-test/ResearchHub-v14-debug.apk",
            isNewerThanCurrent = true,
            apkSha256 = bodyHash,
            releaseVersionCode = 14,
            sha256DownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1-vc14-test/ResearchHub-v14-debug.apk.sha256"
        )

        val outcome = ApkUpdateDownloader(dir, client = http, retryDelayMs = 0L)
            .downloadAndVerify(release, allowResume = false, onProgress = { _, _, _ -> }, onVerifying = {})
        assertNull(outcome.apkFile)
        assertTrue(outcome.sha256Result is Sha256VerificationResult.Mismatch)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun `7 - compatibility check fails closed when apk versionCode or installed cert is missing`() {
        val missingApkVc = ApkInstallerHelper.evaluateCompatibility(appId, 13L, validCert, appId, "0.3.1", null, validCert)
        assertEquals(CompatibilityStatus.UNKNOWN, missingApkVc.status)
        assertFalse(missingApkVc.isCompatible)

        val missingInstalledCert = ApkInstallerHelper.evaluateCompatibility(appId, 13L, null, appId, "0.3.1", 14L, validCert)
        assertEquals(CompatibilityStatus.UNKNOWN, missingInstalledCert.status)
        assertFalse(missingInstalledCert.isCompatible)

        val badSig = ApkInstallerHelper.evaluateCompatibility(appId, 13L, validCert, appId, "0.3.1", 14L, otherCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, badSig.status)
        assertFalse(badSig.isCompatible)
    }

    @Test
    fun `8 - retries transient network and 5xx failures and recovers cleanly`() = runTest {
        val dir = tempFolder.newFolder("upd_retry_ok")
        val payload = "PK\u0003\u0004RETRY_PAYLOAD_DATA".repeat(10).toByteArray()
        val expectedSha = sha256Of(payload)
        val attempts = AtomicInteger(0)

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val attempt = attempts.incrementAndGet()
                when (attempt) {
                    1 -> throw IOException("temporary disconnect")
                    2 -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                    else -> Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
            })
            .build()

        val release = AvailableReleaseInfo(
            tagName = "v0.3.1-vc14-retry",
            title = "Research Hub 0.3.1",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.3.1-vc14-retry",
            apkAssetName = "ResearchHub-v14-retry.apk",
            apkSizeBytes = payload.size.toLong(),
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1-vc14-retry/ResearchHub-v14-retry.apk",
            isNewerThanCurrent = true,
            apkSha256 = expectedSha,
            releaseVersionCode = 14
        )

        val outcome = ApkUpdateDownloader(dir, client = http, maxRetries = 2, retryDelayMs = 0L)
            .downloadAndVerify(release, allowResume = true, onProgress = { _, _, _ -> }, onVerifying = {})
        assertEquals(3, attempts.get())
        assertNull(outcome.errorMessage)
        assertNotNull(outcome.apkFile)
        assertEquals(expectedSha, sha256Of(outcome.apkFile!!.readBytes()))
    }

    @Test
    fun `8 - rejects html error page disguised as http 200 ok`() = runTest {
        val dir = tempFolder.newFolder("upd_html_fake")
        val html = "<!DOCTYPE html><html><body>Login required</body></html>".toByteArray()
        val release = AvailableReleaseInfo(
            tagName = "v0.3.1-vc14-html",
            title = "Research Hub 0.3.1",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.3.1-vc14-html",
            apkAssetName = "ResearchHub-v14-html.apk",
            apkSizeBytes = html.size.toLong(),
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1-vc14-html/ResearchHub-v14-html.apk",
            isNewerThanCurrent = true,
            apkSha256 = sha256Of(html),
            releaseVersionCode = 14
        )

        val outcome = ApkUpdateDownloader(dir, client = mockHttp(200, String(html), "text/html"))
            .downloadAndVerify(release, allowResume = false, onProgress = { _, _, _ -> }, onVerifying = {})
        assertNull(outcome.apkFile)
        assertNotNull(outcome.errorMessage)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    @Test
    fun `9 - live snapshot of 16 prereleases up to vc13 reports up to date with no false update`() = runTest {
        val entries = listOf(
            "v0.3.0.0.1.0.2026-vc13-986d9dc" to 13,
            "v0.3.0.0.1.0.2026-vc13-fbcb83a" to 13,
            "v0.3.0.0.1.0.2026-vc13-ce0e1b8" to 13,
            "v0.3.0.0.1.0.2026-vc13-31da9c2" to 13,
            "v0.3.0.0.1.0.2026-vc13-bb2159b" to 13,
            "v0.3.0.0.1.0.2026-vc13-9ea17c3" to 13,
            "v0.3.0.0.1.0.2026-vc13-4f92e9d" to 13,
            "v0.3.0.0.1.0.2026-vc13-0869293" to 13,
            "v0.2.1.4.1.0.2026-vc12-abc0000" to 12,
            "v0.2.1.4.0.2026-vc10-f98b0f2" to 10,
            "v0.2.1.4.0.2026-vc10-a2bf448" to 10,
            "v0.2.1.3.0.2026-vc7-0000001" to 7,
            "v0.2.1.2.0.2026-vc6-0000002" to 6,
            "v0.2.1.1.0.2026-vc5-0000003" to 5,
            "v0.1.1.2-vc4-0000004" to 4,
            "v0.1" to null
        ).joinToString(",") { (tag, vc) ->
            releaseJson(
                tag = tag,
                vc = vc,
                prerelease = true,
                includeCompanionSha = vc != null
            )
        }

        val betaRes = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = validCert,
            channel = UpdateChannel.BETA,
            client = mockHttp(200, "[$entries]")
        ).checkForUpdates() as UpdateCheckResult.UpToDate
        assertTrue(betaRes.hasAnyReleaseInChannel)
        assertEquals(13, betaRes.latestVersionCode)
        assertNull(betaRes.skippedReason)

        val stableRes = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            currentApplicationId = appId,
            installedCertSha256 = validCert,
            channel = UpdateChannel.STABLE,
            client = mockHttp(200, "[$entries]")
        ).checkForUpdates() as UpdateCheckResult.UpToDate
        assertFalse(stableRes.hasAnyReleaseInChannel)
    }

    @Test
    fun `10 - partial file cleanup removes stale temp files after discard`() {
        val dir = tempFolder.newFolder("upd_cleanup")
        val f1 = File(dir, "old.apk").apply { writeText("stale") }
        val f2 = File(dir, "old.apk.part").apply { writeText("partial") }
        assertTrue(f1.exists() && f2.exists())
        ApkUpdateDownloader(dir).cleanupOldUpdates()
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }
}
