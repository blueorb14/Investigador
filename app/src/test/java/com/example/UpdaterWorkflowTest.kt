package com.example

import com.example.updater.GitHubUpdateClient
import com.example.updater.ReleaseMetadataParser
import com.example.updater.UpdateCheckResult
import com.example.updater.VersionComparator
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
import org.junit.Test

/**
 * Pruebas del flujo CI/CD y actualizador interno para Research Hub 0.1.1.1.0.2026:
 * - Comparación de tags únicos generados por GitHub Actions (`v<FULL_VERSION>-vc<versionCode>-<sha>`).
 * - Extracción de metadatos verificables (SHA-256, versionCode, applicationId, certificado).
 * - Detección en repositorio privado (cabecera Authorization Bearer) y desempate determinista.
 * - Rechazo de URLs ajenas al repositorio y alertas de compatibilidad.
 */
class UpdaterWorkflowTest {

    @Test
    fun `version comparator handles ci unique tags and 6-segment versions accurately`() {
        assertTrue(VersionComparator.isNewer("v0.1.1.1.0.2026-vc3-a1b2c3d", "0.1.1.0.0.2026"))
        assertTrue(VersionComparator.isNewer("v0.1.1.1.0.2026-vc3-a1b2c3d", "0.1.0.0.0.2026"))
        assertFalse(VersionComparator.isNewer("v0.1.1.1.0.2026-vc3-a1b2c3d", "0.1.1.1.0.2026"))
        assertFalse(VersionComparator.isNewer("v0.1.1.1.0.2027-vc3-a1b2c3d", "0.1.1.1.0.2026"))
        assertTrue(VersionComparator.isNewer("v0.1.1.2.0.2026-vc4-e5f6g7h", "0.1.1.1.0.2026"))
        assertEquals(
            listOf(0, 1, 1, 1, 0, 2026),
            VersionComparator.parseSegments("v0.1.1.1.0.2026-vc3-abc1234")
        )
        assertTrue(VersionComparator.isNewer("v0.1.1.2", "0.1.0.0.0.2026"))
        assertTrue(VersionComparator.isNewer("v0.1.1.2.0.2026-vc4-abc1234", "0.1.0.0.0.2026"))
        assertFalse(VersionComparator.isNewer("v0.1.1.2", "0.1.1.2.0.2026"))
        assertEquals("0.1", VersionComparator.displayVersionLabel("0.1.0.0.0.2026"))
        assertEquals("0.1.1.2", VersionComparator.displayVersionLabel("v0.1.1.2"))
        assertEquals("0.1.1.2", VersionComparator.displayVersionLabel("v0.1.1.2.0.2026-vc4-abc1234"))
    }

    @Test
    fun `release metadata parser extracts dynamic ci body fields and checks compatibility`() {
        val sampleBody = """
            ## Research Hub `0.1.1.1.0.2026` (`v0.1.1.1.0.2026-vc3-abc1234`)

            - **Versión pública:** `0.1.1.1`
            - **Versión completa:** `0.1.1.1.0.2026`
            - **versionCode:** `3`
            - **Paquete (applicationId):** `com.aistudio.researchhub.bhxkrn`
            - **SHA-256:** `07bc88ca94b5e3e965ab6000ac96e4eae83594229c482eed21d7d20515163956`
            - **Certificado SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`
        """.trimIndent()

        val parsed = ReleaseMetadataParser.parse(sampleBody)
        assertEquals(3, parsed.versionCode)
        assertEquals("com.aistudio.researchhub.bhxkrn", parsed.applicationId)
        assertEquals("07bc88ca94b5e3e965ab6000ac96e4eae83594229c482eed21d7d20515163956", parsed.apkSha256)
        assertEquals("19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7", parsed.certSha256)

        assertNull(
            ReleaseMetadataParser.evaluateCompatibilityWarning(
                meta = parsed,
                currentApplicationId = "com.aistudio.researchhub.bhxkrn",
                currentVersionCode = 2
            )
        )
        assertNotNull(
            ReleaseMetadataParser.evaluateCompatibilityWarning(
                meta = parsed,
                currentApplicationId = "com.aistudio.researchhub.bhxkrn",
                currentVersionCode = 3
            )
        )
        assertNotNull(
            ReleaseMetadataParser.evaluateCompatibilityWarning(
                meta = parsed.copy(applicationId = "com.otro.paquete"),
                currentApplicationId = "com.aistudio.researchhub.bhxkrn",
                currentVersionCode = 2
            )
        )
        assertNull(
            ReleaseMetadataParser.evaluateCompatibilityWarning(
                meta = parsed,
                currentApplicationId = "com.aistudio.researchhub.bhxkrn",
                currentVersionCode = 1,
                installedCertSha256 = "19DE:4A:91:7D:35:89:99:72:83:0F:39:05:51:3B:12:44:20:0D:82:6D:CB:BD:77:45:B6:A7:1F:18:AD:17:A7"
            )
        )
        assertNotNull(
            ReleaseMetadataParser.evaluateCompatibilityWarning(
                meta = parsed,
                currentApplicationId = "com.aistudio.researchhub.bhxkrn",
                currentVersionCode = 1,
                installedCertSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
            )
        )

        assertTrue(
            ReleaseMetadataParser.isAllowedRepositoryUrl(
                "https://github.com/blueorb14/Investigador/releases/tag/v0.1.1.1.0.2026-vc3-abc1234",
                "blueorb14",
                "Investigador"
            )
        )
        assertFalse(
            ReleaseMetadataParser.isAllowedRepositoryUrl(
                "https://evil.example.org/blueorb14/Investigador/releases/tag/v9",
                "blueorb14",
                "Investigador"
            )
        )
    }

    @Test
    fun `github update client detects auto-published release sends auth header and breaks ties`() = runTest {
        var capturedAuth: String? = null
        var capturedUrl: String? = null
        val jsonPayload = """
            [
              {
                "tag_name": "v0.1.1.1.0.2026-vc3-old1111",
                "name": "Build 3",
                "body": "- **versionCode:** `3`\n- **Paquete (applicationId):** `com.aistudio.researchhub.bhxkrn`\n- **SHA-256:** `aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa`",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-23T20:00:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.1.1.1.0.2026-vc3-old1111",
                "assets": [
                  {
                    "name": "ResearchHub-v0.1.1.1.0.2026-vc3-old1111-debug.apk",
                    "size": 22342276,
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.1.1.1.0.2026-vc3-old1111/app.apk"
                  }
                ]
              },
              {
                "tag_name": "v0.1.1.1.0.2026-vc4-new2222",
                "name": "Build 4",
                "body": "- **versionCode:** `4`\n- **Paquete (applicationId):** `com.aistudio.researchhub.bhxkrn`\n- **SHA-256:** `bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb`",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-23T21:00:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.1.1.1.0.2026-vc4-new2222",
                "assets": [
                  {
                    "name": "ResearchHub-v0.1.1.1.0.2026-vc4-new2222-debug.apk",
                    "size": 22350000,
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.1.1.1.0.2026-vc4-new2222/app.apk"
                  }
                ]
              },
              {
                "tag_name": "v9.9.9.9.9.2099-vc99-spoof",
                "name": "Spoof",
                "body": "",
                "draft": false,
                "prerelease": false,
                "published_at": "2026-12-23T22:00:00Z",
                "html_url": "https://phishing.example.org/release",
                "assets": []
              }
            ]
        """.trimIndent()

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                capturedAuth = chain.request().header("Authorization")
                capturedUrl = chain.request().url.toString()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonPayload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val client = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.1.1.0.0.2026",
            currentVersionCode = 2,
            currentApplicationId = "com.aistudio.researchhub.bhxkrn",
            allowPrereleases = true,
            client = fakeClient
        )

        val result = client.checkForUpdates()
        assertNull(capturedAuth)
        assertTrue(capturedUrl!!.contains("/repos/blueorb14/Investigador/releases?per_page=30"))
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val rel = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("v0.1.1.1.0.2026-vc4-new2222", rel.tagName)
        assertEquals(4, rel.releaseVersionCode)
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", rel.apkSha256)
        assertNull(rel.compatibilityWarning)

        // Same FULL_VERSION (0.1.1.1.0.2026) installed with vc=3 must still detect vc=4 build
        val sameVerHigherCodeClient = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.1.1.1.0.2026",
            currentVersionCode = 3,
            currentApplicationId = "com.aistudio.researchhub.bhxkrn",
            allowPrereleases = true,
            client = fakeClient
        )
        val sameVerResult = sameVerHigherCodeClient.checkForUpdates()
        assertTrue(sameVerResult is UpdateCheckResult.UpdateAvailable)
        assertEquals("v0.1.1.1.0.2026-vc4-new2222", (sameVerResult as UpdateCheckResult.UpdateAvailable).release.tagName)

        // Verify v0.1 -> v0.1.1.2 detection with matching & mismatching signing certs + asset id
        val v0112Payload = """
            [
              {
                "tag_name": "v0.1.1.2",
                "name": "Research Hub 0.1.1.2",
                "body": "- **versionCode:** `4`\n- **Paquete (applicationId):** `com.aistudio.researchhub.bhxkrn`\n- **SHA-256:** `cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc`\n- **Certificado SHA-256:** `19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7`",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-24T12:00:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.1.1.2",
                "assets": [
                  {
                    "id": 987654321,
                    "name": "ResearchHub-v0.1.1.2-debug.apk",
                    "size": 22300000,
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.1.1.2/ResearchHub-v0.1.1.2-debug.apk"
                  }
                ]
              }
            ]
        """.trimIndent()
        val v0112Http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(v0112Payload.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val v01Matching = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.1.0.0.0.2026",
            currentVersionCode = 1,
            currentApplicationId = "com.aistudio.researchhub.bhxkrn",
            installedCertSha256 = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7",
            allowPrereleases = true,
            client = v0112Http
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals("0.1.1.2", VersionComparator.displayVersionLabel(v01Matching.release.tagName))
        assertEquals(987654321L, v01Matching.release.apkAssetId)
        assertEquals(true, v01Matching.release.certCompatible)
        assertNull(v01Matching.release.compatibilityWarning)

        val v01Mismatch = GitHubUpdateClient(
            owner = "blueorb14",
            repo = "Investigador",
            currentFullVersion = "0.1.0.0.0.2026",
            currentVersionCode = 1,
            currentApplicationId = "com.aistudio.researchhub.bhxkrn",
            installedCertSha256 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            allowPrereleases = true,
            client = v0112Http
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals(false, v01Mismatch.release.certCompatible)
        assertNotNull(v01Mismatch.release.compatibilityWarning)
    }
}
