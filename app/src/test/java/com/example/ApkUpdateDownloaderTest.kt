package com.example

import com.example.updater.ApkInstallerHelper
import com.example.updater.ApkUpdateDownloader
import com.example.updater.AvailableReleaseInfo
import com.example.updater.CompatibilityStatus
import com.example.updater.GitHubUpdateClient
import com.example.updater.Sha256VerificationResult
import com.example.updater.UpdateCheckResult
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
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class ApkUpdateDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha256Of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sampleRelease(
        apkBytes: ByteArray,
        apkSha256InBody: String? = null,
        shaAssetId: Long? = 200L,
        shaAssetName: String? = "ResearchHub-v0.1.2-debug.apk.sha256"
    ): AvailableReleaseInfo = AvailableReleaseInfo(
        tagName = "v0.1.2",
        title = "Research Hub 0.1.2",
        notes = "Actualizador verificado",
        publishedAt = "2026-12-24T16:00:00Z",
        htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.1.2",
        apkAssetName = "ResearchHub-v0.1.2-debug.apk",
        apkSizeBytes = apkBytes.size.toLong(),
        apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.1.2/ResearchHub-v0.1.2-debug.apk",
        isNewerThanCurrent = true,
        apkSha256 = apkSha256InBody,
        releaseVersionCode = 5,
        releaseApplicationId = "com.aistudio.researchhub.bhxkrn",
        certSha256 = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7",
        apkAssetId = 100L,
        certCompatible = true,
        sha256AssetId = shaAssetId,
        sha256AssetName = shaAssetName,
        sha256DownloadUrl = if (shaAssetId != null) {
            "https://github.com/blueorb14/Investigador/releases/download/v0.1.2/ResearchHub-v0.1.2-debug.apk.sha256"
        } else {
            null
        }
    )

    @Test
    fun `downloads private release apk and verifies companion sha256 asset`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_ok")
        val stale = File(updatesDir, "old.apk").apply { writeText("obsolete") }
        val payload = "APK_FAKE_BINARY_CONTENT_RESEARCH_HUB_012".repeat(50).toByteArray()
        val expectedSha = sha256Of(payload)
        var capturedApkAuth: String? = null
        var capturedApkAccept: String? = null

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                when {
                    url.endsWith("/releases/assets/100") -> {
                        capturedApkAuth = chain.request().header("Authorization")
                        capturedApkAccept = chain.request().header("Accept")
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                            .build()
                    }
                    url.endsWith("/releases/assets/200") -> {
                        val shaFile = "$expectedSha  ResearchHub-v0.1.2-debug.apk\n"
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(shaFile.toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected URL: $url")
                }
            })
            .build()

        val downloader = ApkUpdateDownloader(updatesDir = updatesDir, client = http)
        val progressEvents = mutableListOf<Pair<Long, Long>>()
        var verifyLabel: String? = null

        val outcome = downloader.downloadAndVerify(
            release = sampleRelease(payload),
            token = "ghp_private_token",
            allowResume = true,
            onProgress = { d, t, _ -> progressEvents.add(d to t) },
            onVerifying = { verifyLabel = it }
        )

        assertEquals("Bearer ghp_private_token", capturedApkAuth)
        assertEquals("application/octet-stream", capturedApkAccept)
        assertNotNull(verifyLabel)
        assertTrue(progressEvents.isNotEmpty())
        assertNull(outcome.errorMessage)
        assertNotNull(outcome.apkFile)
        assertTrue(outcome.apkFile!!.exists())
        assertFalse(stale.exists())
        assertEquals(payload.size.toLong(), outcome.apkFile!!.length())
        assertTrue(outcome.sha256Result is Sha256VerificationResult.Match)
        assertEquals(expectedSha, (outcome.sha256Result as Sha256VerificationResult.Match).computedSha256)
    }

    @Test
    fun `rejects and deletes apk on sha256 mismatch`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_mismatch")
        val payload = "CORRUPTED_APK_BYTES".toByteArray()
        val wrongHash = "0".repeat(64)

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = if (url.endsWith("/100")) {
                    payload.toResponseBody("application/octet-stream".toMediaType())
                } else {
                    "$wrongHash  ResearchHub-v0.1.2-debug.apk".toResponseBody("text/plain".toMediaType())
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

        val downloader = ApkUpdateDownloader(updatesDir = updatesDir, client = http)
        val outcome = downloader.downloadAndVerify(
            release = sampleRelease(payload),
            token = "ghp_token",
            allowResume = true,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )

        assertNull(outcome.apkFile)
        assertNotNull(outcome.errorMessage)
        assertTrue(outcome.sha256Result is Sha256VerificationResult.Mismatch)
        assertEquals(0, updatesDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `rejects apk when neither sha256 asset nor release metadata provides hash`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_no_sha")
        val payload = "APK_WITHOUT_HASH".toByteArray()

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val downloader = ApkUpdateDownloader(updatesDir = updatesDir, client = http)
        val outcome = downloader.downloadAndVerify(
            release = sampleRelease(payload, apkSha256InBody = null, shaAssetId = null, shaAssetName = null),
            token = "ghp_token",
            allowResume = true,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )

        assertNull(outcome.apkFile)
        assertTrue(outcome.sha256Result is Sha256VerificationResult.MissingReference)
        assertEquals(0, updatesDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `resumes interrupted download using Range 206 and passes sha256 check`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_resume")
        val fullPayload = "0123456789ABCDEF".repeat(20).toByteArray()
        val splitPoint = 120
        val expectedSha = sha256Of(fullPayload)
        val release = sampleRelease(fullPayload, apkSha256InBody = expectedSha, shaAssetId = null, shaAssetName = null)

        // Simula descarga parcial previa guardada antes de un corte de red
        val partFile = File(updatesDir, "${ApkUpdateDownloader(updatesDir).safeApkFileName(release)}.part")
        partFile.writeBytes(fullPayload.copyOfRange(0, splitPoint))

        var capturedRangeHeader: String? = null
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                capturedRangeHeader = chain.request().header("Range")
                val remaining = fullPayload.copyOfRange(splitPoint, fullPayload.size)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes $splitPoint-${fullPayload.size - 1}/${fullPayload.size}")
                    .body(remaining.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val downloader = ApkUpdateDownloader(updatesDir = updatesDir, client = http)
        val outcome = downloader.downloadAndVerify(
            release = release,
            token = "ghp_token",
            allowResume = true,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )

        assertEquals("bytes=$splitPoint-", capturedRangeHeader)
        assertNull(outcome.errorMessage)
        assertNotNull(outcome.apkFile)
        assertEquals(expectedSha, sha256Of(outcome.apkFile!!.readBytes()))
        assertTrue(outcome.sha256Result is Sha256VerificationResult.Match)
    }

    @Test
    fun `handles server ignoring Range header with 200 OK without duplicating bytes`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_200_fallback")
        val fullPayload = "FULL_CLEAN_APK_CONTENT_V012".toByteArray()
        val expectedSha = sha256Of(fullPayload)
        val release = sampleRelease(fullPayload, apkSha256InBody = expectedSha, shaAssetId = null, shaAssetName = null)

        val partFile = File(updatesDir, "${ApkUpdateDownloader(updatesDir).safeApkFileName(release)}.part")
        partFile.writeBytes("STALE_PREFIX_".toByteArray())

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(fullPayload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            })
            .build()

        val downloader = ApkUpdateDownloader(updatesDir = updatesDir, client = http)
        val outcome = downloader.downloadAndVerify(
            release = release,
            token = "ghp_token",
            allowResume = true,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )

        assertNull(outcome.errorMessage)
        assertEquals(expectedSha, sha256Of(outcome.apkFile!!.readBytes()))
    }

    @Test
    fun `network failure marks download interrupted and keeps partial data for retry`() = runTest {
        val updatesDir = tempFolder.newFolder("updates_net_err")
        val payload = "X".repeat(64).toByteArray()
        val release = sampleRelease(payload)
        val partFile = File(updatesDir, "${ApkUpdateDownloader(updatesDir).safeApkFileName(release)}.part")
        partFile.writeBytes(payload.copyOfRange(0, 16))

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw IOException("connection reset") })
            .build()

        val outcome = ApkUpdateDownloader(updatesDir = updatesDir, client = http).downloadAndVerify(
            release = release,
            token = "ghp_token",
            allowResume = true,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )

        assertTrue(outcome.wasInterrupted)
        assertTrue(outcome.canResume)
        assertEquals(16L, outcome.bytesDownloaded)
        assertTrue(partFile.exists())
    }

    @Test
    fun `rejects non-github or insecure http download urls`() {
        val downloader = ApkUpdateDownloader(tempFolder.newFolder("updates_urls"))
        assertTrue(downloader.isAllowedDownloadUrl("https://api.github.com/repos/blueorb14/Investigador/releases/assets/1"))
        assertTrue(downloader.isAllowedDownloadUrl("https://github.com/blueorb14/Investigador/releases/download/v0.1.2/app.apk"))
        assertTrue(downloader.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/abc"))
        assertFalse(downloader.isAllowedDownloadUrl("http://api.github.com/repos/blueorb14/Investigador/releases/assets/1"))
        assertFalse(downloader.isAllowedDownloadUrl("https://evil.example.org/app.apk"))
    }

    @Test
    fun `compatibility evaluator diagnoses package versionCode and signature conflicts`() {
        val pkg = "com.aistudio.researchhub.bhxkrn"
        val certOk = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7"
        val certOther = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

        val ok = ApkInstallerHelper.evaluateCompatibility(pkg, 4L, certOk, pkg, "0.1.2", 5L, certOk)
        assertEquals(CompatibilityStatus.COMPATIBLE, ok.status)
        assertTrue(ok.isCompatible)

        val badPkg = ApkInstallerHelper.evaluateCompatibility(pkg, 4L, certOk, "com.other.app", "0.1.2", 5L, certOk)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_PACKAGE, badPkg.status)

        val sameVc = ApkInstallerHelper.evaluateCompatibility(pkg, 5L, certOk, pkg, "0.1.2", 5L, certOk)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_VERSION_CODE, sameVc.status)

        val badCert = ApkInstallerHelper.evaluateCompatibility(pkg, 4L, certOk, pkg, "0.1.2", 5L, certOther)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, badCert.status)
        assertTrue(badCert.message.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE"))

        val unknownCert = ApkInstallerHelper.evaluateCompatibility(pkg, 4L, certOk, pkg, "0.1.2", 5L, null)
        assertEquals(CompatibilityStatus.UNKNOWN, unknownCert.status)
    }

    @Test
    fun `github update client exposes companion sha256 asset metadata`() = runTest {
        val jsonPayload = """
            [
              {
                "tag_name": "v0.1.2",
                "name": "Research Hub 0.1.2",
                "body": "- **versionCode:** `5`\n- **Paquete (applicationId):** `com.aistudio.researchhub.bhxkrn`",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-24T16:00:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.1.2",
                "assets": [
                  {
                    "id": 1001,
                    "name": "ResearchHub-v0.1.2-debug.apk",
                    "size": 22350000,
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.1.2/ResearchHub-v0.1.2-debug.apk"
                  },
                  {
                    "id": 1002,
                    "name": "ResearchHub-v0.1.2-debug.apk.sha256",
                    "size": 95,
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.1.2/ResearchHub-v0.1.2-debug.apk.sha256"
                  }
                ]
              }
            ]
        """.trimIndent()

        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val result = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.1.1.2.0.2026",
            currentVersionCode = 4,
            currentApplicationId = "com.aistudio.researchhub.bhxkrn",
            client = http
        ).checkForUpdates("ghp_token") as UpdateCheckResult.UpdateAvailable

        assertEquals(1001L, result.release.apkAssetId)
        assertEquals(1002L, result.release.sha256AssetId)
        assertEquals("ResearchHub-v0.1.2-debug.apk.sha256", result.release.sha256AssetName)
    }
}
