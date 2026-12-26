package com.example

import com.example.updater.ApkInstallerHelper
import com.example.updater.CompatibilityStatus
import com.example.updater.GitHubUpdateClient
import com.example.updater.ReleaseMetadataParser
import com.example.updater.UpdateChannel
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas focalizadas para los hallazgos de la auditoría de ACCIÓN 01:
 * validación estricta de metadatos obligatorios (applicationId, versionCode,
 * integridad y rechazo de campos vacíos/malformados) y segunda barrera APK.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UpdaterAuditFixesTest {

    private val appId = "com.aistudio.researchhub.bhxkrn"
    private val validCert = "19de4a917d35899972830f3905513b1244200d826dcbbd7745b6a71f18ad17a7"
    private val otherCert = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    private val validSha = "a".repeat(64)

    private fun mockHttp(body: String): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

    private fun releasePayload(
        tag: String = "v0.3.0.0.2.0.2026-vc14-audit",
        bodyText: String,
        includeShaAsset: Boolean = true,
        includeApkAsset: Boolean = true
    ): String {
        val assets = buildList {
            if (includeApkAsset) {
                add(
                    """
                    {
                      "id": 301,
                      "name": "ResearchHub-$tag-debug.apk",
                      "size": 22000000,
                      "content_type": "application/vnd.android.package-archive",
                      "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/$tag/ResearchHub-$tag-debug.apk"
                    }
                    """.trimIndent()
                )
            }
            if (includeShaAsset) {
                add(
                    """
                    {
                      "id": 302,
                      "name": "ResearchHub-$tag-debug.apk.sha256",
                      "size": 96,
                      "content_type": "text/plain",
                      "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/$tag/ResearchHub-$tag-debug.apk.sha256"
                    }
                    """.trimIndent()
                )
            }
        }.joinToString(",")

        val escapedBody = bodyText.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """
            [
              {
                "tag_name": "$tag",
                "name": "Research Hub $tag",
                "body": "$escapedBody",
                "draft": false,
                "prerelease": true,
                "published_at": "2026-12-26T16:30:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/$tag",
                "assets": [$assets]
              }
            ]
        """.trimIndent()
    }

    private fun check(payload: String) = GitHubUpdateClient(
        currentFullVersion = "0.3.0.0.1.0.2026",
        currentVersionCode = 13,
        currentApplicationId = appId,
        installedCertSha256 = validCert,
        channel = UpdateChannel.BETA,
        client = mockHttp(payload)
    )

    @Test
    fun `accepts release with valid complete metadata`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `$appId`
            - **SHA-256:** `$validSha`
            - **Certificado SHA-256:** `$validCert`
        """.trimIndent()
        val res = check(releasePayload(bodyText = body)).checkForUpdates()
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        val rel = (res as UpdateCheckResult.UpdateAvailable).release
        assertEquals(appId, rel.releaseApplicationId)
        assertEquals(14, rel.releaseVersionCode)
        assertEquals(true, rel.certCompatible)
        assertNull(rel.compatibilityWarning)
    }

    @Test
    fun `rejects release with different applicationId`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `com.other.application`
            - **SHA-256:** `$validSha`
        """.trimIndent()
        val res = check(releasePayload(bodyText = body)).checkForUpdates()
        assertTrue(res is UpdateCheckResult.UpToDate)
        assertNotNull((res as UpdateCheckResult.UpToDate).skippedReason)
    }

    @Test
    fun `rejects release with missing applicationId`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **SHA-256:** `$validSha`
        """.trimIndent()
        val res = check(releasePayload(bodyText = body)).checkForUpdates()
        assertTrue(res is UpdateCheckResult.UpToDate)
        assertNotNull((res as UpdateCheckResult.UpToDate).skippedReason)
    }

    @Test
    fun `rejects release with empty applicationId`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** ``
            - **SHA-256:** `$validSha`
        """.trimIndent()
        val parsed = ReleaseMetadataParser.parse(body)
        assertNull(parsed.applicationId)
        assertNotNull(parsed.metadataValidationError)

        val res = check(releasePayload(bodyText = body)).checkForUpdates()
        assertTrue(res is UpdateCheckResult.UpToDate)
        assertNotNull((res as UpdateCheckResult.UpToDate).skippedReason)
    }

    @Test
    fun `rejects releases with malformed metadata fields`() = runTest {
        val malformedCases = listOf(
            // applicationId malformado (espacios / sin dominio)
            "- **versionCode:** `14`\n- **Paquete (applicationId):** `invalid package`\n- **SHA-256:** `$validSha`",
            "- **versionCode:** `14`\n- **Paquete (applicationId):** `researchhub`\n- **SHA-256:** `$validSha`",
            // versionCode ausente, 0 o no numérico
            "- **Paquete (applicationId):** `$appId`\n- **SHA-256:** `$validSha`",
            "- **versionCode:** `0`\n- **Paquete (applicationId):** `$appId`\n- **SHA-256:** `$validSha`",
            "- **versionCode:** `catorce`\n- **Paquete (applicationId):** `$appId`\n- **SHA-256:** `$validSha`",
            // SHA-256 truncado o inválido
            "- **versionCode:** `14`\n- **Paquete (applicationId):** `$appId`\n- **SHA-256:** `1234abcd`",
            // Certificado SHA-256 malformado
            "- **versionCode:** `14`\n- **Paquete (applicationId):** `$appId`\n- **SHA-256:** `$validSha`\n- **Certificado SHA-256:** `no-hex`"
        )
        for (body in malformedCases) {
            val res = check(releasePayload(bodyText = body)).checkForUpdates()
            assertTrue("Debe rechazar metadatos malformados: $body", res is UpdateCheckResult.UpToDate)
            assertNotNull("Debe informar motivo de descarte: $body", (res as UpdateCheckResult.UpToDate).skippedReason)
        }
    }

    @Test
    fun `rejects release without any integrity reference`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `$appId`
        """.trimIndent()
        val res = check(releasePayload(bodyText = body, includeShaAsset = false)).checkForUpdates()
        assertTrue(res is UpdateCheckResult.UpToDate)
        assertNotNull((res as UpdateCheckResult.UpToDate).skippedReason)
    }

    @Test
    fun `second barrier rejects incompatible APK even when release metadata is valid`() = runTest {
        val body = """
            - **versionCode:** `14`
            - **Paquete (applicationId):** `$appId`
            - **SHA-256:** `$validSha`
            - **Certificado SHA-256:** `$validCert`
        """.trimIndent()
        val available = check(releasePayload(bodyText = body)).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals(appId, available.release.releaseApplicationId)
        assertEquals(14, available.release.releaseVersionCode)

        // Aunque los metadatos sean válidos, la inspección directa del APK debe bloquear cualquier discrepancia
        val badPkg = ApkInstallerHelper.evaluateCompatibility(appId, 13L, validCert, "com.spoofed.pkg", "0.3.0.0.2", 14L, validCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_PACKAGE, badPkg.status)
        assertFalse(badPkg.isCompatible)

        val badVc = ApkInstallerHelper.evaluateCompatibility(appId, 13L, validCert, appId, "0.3.0.0.2", 13L, validCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_VERSION_CODE, badVc.status)
        assertFalse(badVc.isCompatible)

        val badCert = ApkInstallerHelper.evaluateCompatibility(appId, 13L, validCert, appId, "0.3.0.0.2", 14L, otherCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, badCert.status)
        assertFalse(badCert.isCompatible)
    }
}
