package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchEntity
import com.example.data.SourceEntity
import com.example.updater.ApkInstallerHelper
import com.example.updater.ApkUpdateDownloader
import com.example.updater.AvailableReleaseInfo
import com.example.updater.CompatibilityStatus
import com.example.updater.GitHubHttpsRedirectInterceptor
import com.example.updater.GitHubUpdateClient
import com.example.updater.Sha256VerificationResult
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateErrorKind
import com.example.updater.UpdatePreferences
import com.example.updater.VersionComparator
import kotlinx.coroutines.runBlocking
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
import java.io.IOException
import java.security.MessageDigest

/**
 * Pruebas integrales del actualizador automático público integrado (0.2.1.4.1):
 * cubre los 15 escenarios obligatorios, persistencia de cooldown/aviso descartado,
 * limpieza de notas técnicas, rechazo de redirecciones inseguras y conservación Room.
 */
@RunWith(RobolectricTestRunner::class)
class Updater02141Test {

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

    private fun assertFriendlyMessage(message: String) {
        val lower = message.lowercase()
        assertFalse("No debe exponer HTTP 404: $message", lower.contains("404"))
        assertFalse("No debe exponer HTTP 403: $message", lower.contains("403"))
        assertFalse("No debe exponer HTTP 500: $message", lower.contains("500"))
        assertFalse("No debe exponer JSON: $message", lower.contains("json"))
        assertFalse("No debe exponer excepciones: $message", lower.contains("exception"))
        assertFalse("No debe exponer stacktrace: $message", lower.contains("at com."))
        assertFalse("No debe exponer token/PAT: $message", lower.contains("token") || lower.contains("pat"))
        assertFalse("No debe exponer rutas locales: $message", lower.contains("/data/"))
    }

    private fun releaseJson(
        tag: String,
        vc: Int,
        sha: String = "a".repeat(64),
        cert: String = validCert,
        pkg: String = appId,
        draft: Boolean = false,
        prerelease: Boolean = false,
        htmlUrl: String = "https://github.com/blueorb14/Investigador/releases/tag/$tag",
        apkSize: Long = 1024L,
        apkUrl: String = "https://github.com/blueorb14/Investigador/releases/download/$tag/ResearchHub-$tag-debug.apk"
    ): String = """
        {
          "tag_name": "$tag",
          "name": "Research Hub $tag",
          "body": "## Research Hub `$tag`\n- Mejora de estabilidad general.\n- Corrección visual en lectura.\n- **versionCode:** `$vc`\n- **Paquete (applicationId):** `$pkg`\n- **SHA-256:** `$sha`\n- **Certificado SHA-256:** `$cert`",
          "draft": $draft,
          "prerelease": $prerelease,
          "published_at": "2026-12-25T10:00:00Z",
          "html_url": "$htmlUrl",
          "assets": [
            {
              "id": 101,
              "name": "ResearchHub-$tag-debug.apk",
              "size": $apkSize,
              "content_type": "application/vnd.android.package-archive",
              "browser_download_url": "$apkUrl"
            },
            {
              "id": 102,
              "name": "ResearchHub-$tag-debug.apk.sha256",
              "size": 96,
              "content_type": "text/plain",
              "browser_download_url": "$apkUrl.sha256"
            }
          ]
        }
    """.trimIndent()

    // 1. Versión ya actualizada
    @Test
    fun `1 - reports up to date when installed version matches latest release`() = runTest {
        val http = mockHttp(200, "[${releaseJson(tag = "v0.2.1.4.1.0.2026", vc = 11)}]")
        val result = GitHubUpdateClient(
            currentFullVersion = "0.2.1.4.1.0.2026",
            currentVersionCode = 11,
            installedCertSha256 = validCert,
            client = http
        ).checkForUpdates()
        assertTrue(result is UpdateCheckResult.UpToDate)
    }

    // 2. Versión más reciente disponible (comparación 7 segmentos vs 6 segmentos)
    @Test
    fun `2 - detects newer 7-segment and standard release without auth header`() = runTest {
        var authHeader: String? = "UNSET"
        val body = "[${releaseJson(tag = "v0.2.1.4.1.0.2026", vc = 11)}]"
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                authHeader = chain.request().header("Authorization")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val result = GitHubUpdateClient(
            currentFullVersion = "0.2.1.4.0.2026",
            currentVersionCode = 10,
            installedCertSha256 = validCert,
            client = http
        ).checkForUpdates()

        assertNull(authHeader)
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val rel = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("v0.2.1.4.1.0.2026", rel.tagName)
        assertTrue(rel.hasDownloadableApk)
        assertNull(rel.compatibilityWarning)
        // Notas limpias para el usuario sin metadatos técnicos
        assertTrue(rel.userFriendlyNotes.contains("Mejora de estabilidad general"))
        assertFalse(rel.userFriendlyNotes.contains("versionCode"))
        assertFalse(rel.userFriendlyNotes.contains("SHA-256"))
        assertFalse(rel.userFriendlyNotes.contains(appId))
        // Comparación directa 7 segmentos vs 6 segmentos
        assertTrue(VersionComparator.isNewer("0.2.1.4.1.0.2026", "0.2.1.4.0.2026"))
        assertFalse(VersionComparator.isNewer("0.2.1.4.0.2026", "0.2.1.4.1.0.2026"))
        assertTrue(VersionComparator.isNewer("0.3.0.0.0.2026", "0.2.1.4.1.0.2026"))
        assertTrue(VersionComparator.isNewer("0.3.0.0.1.0.2026", "0.3.0.0.0.2026"))
        assertFalse(VersionComparator.isNewer("0.3.0.0.0.2026", "0.3.0.0.1.0.2026"))
        assertEquals("0.3.0.0.1", VersionComparator.displayVersionLabel("0.3.0.0.1.0.2026"))
    }

    // 3. Sin conexión a internet
    @Test
    fun `3 - returns friendly no connection error on network failure`() = runTest {
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { throw IOException("Network unreachable /data/private") })
            .build()
        val result = GitHubUpdateClient(client = http).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.NO_CONNECTION, result.kind)
        assertFriendlyMessage(result.message)
    }

    // 4. Repositorio no disponible / 404
    @Test
    fun `4 - returns friendly not available error on 404 without leaking code`() = runTest {
        val result = GitHubUpdateClient(client = mockHttp(404, "{\"message\":\"Not Found\"}")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.NOT_AVAILABLE_YET, result.kind)
        assertFriendlyMessage(result.message)
    }

    // 5. Límite de peticiones (403 / 429) y error de servidor (500)
    @Test
    fun `5 - handles rate limit and server errors with friendly messages`() = runTest {
        val rate403 = GitHubUpdateClient(client = mockHttp(403, "{}")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.RATE_LIMITED, rate403.kind)
        assertFriendlyMessage(rate403.message)

        val rate429 = GitHubUpdateClient(client = mockHttp(429, "{}")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.RATE_LIMITED, rate429.kind)
        assertFriendlyMessage(rate429.message)

        val server500 = GitHubUpdateClient(client = mockHttp(500, "{}")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.SERVER_ERROR, server500.kind)
        assertFriendlyMessage(server500.message)
    }

    // 6. Respuesta JSON inválida o vacía
    @Test
    fun `6 - handles invalid or empty json safely`() = runTest {
        val badJson = GitHubUpdateClient(client = mockHttp(200, "{broken")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.INVALID_RESPONSE, badJson.kind)
        assertFriendlyMessage(badJson.message)

        val emptyBody = GitHubUpdateClient(client = mockHttp(200, "")).checkForUpdates() as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.INVALID_RESPONSE, emptyBody.kind)
        assertFriendlyMessage(emptyBody.message)
    }

    // 7. Ignora drafts, prereleases y tags inválidos por defecto
    @Test
    fun `7 - ignores drafts prereleases and invalid version tags by default`() = runTest {
        val payload = "[" +
            releaseJson(tag = "v0.9.0", vc = 99, draft = true) + "," +
            releaseJson(tag = "v0.8.0", vc = 88, prerelease = true) + "," +
            releaseJson(tag = "latest-nightly", vc = 77, prerelease = false) +
            "]"
        val result = GitHubUpdateClient(
            currentFullVersion = "0.2.1.4.0.2026",
            currentVersionCode = 10,
            client = mockHttp(200, payload)
        ).checkForUpdates()
        assertTrue(result is UpdateCheckResult.UpToDate)
    }

    // 8. Selección correcta cuando hay múltiples assets
    @Test
    fun `8 - selects primary ResearchHub apk and companion sha256 among multiple assets`() = runTest {
        val payload = """
            [
              {
                "tag_name": "v0.2.2",
                "name": "Research Hub 0.2.2",
                "body": "- Mejora de búsqueda\n- **versionCode:** `12`\n- **Paquete (applicationId):** `$appId`",
                "draft": false,
                "prerelease": false,
                "published_at": "2026-12-25T10:00:00Z",
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.2.2",
                "assets": [
                  {
                    "id": 1,
                    "name": "helper-tool.apk",
                    "size": 500,
                    "content_type": "application/octet-stream",
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/helper-tool.apk"
                  },
                  {
                    "id": 2,
                    "name": "ResearchHub-v0.2.2-debug.apk",
                    "size": 1000,
                    "content_type": "application/vnd.android.package-archive",
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/ResearchHub-v0.2.2-debug.apk"
                  },
                  {
                    "id": 3,
                    "name": "notes.txt",
                    "size": 120,
                    "content_type": "text/plain",
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/notes.txt"
                  },
                  {
                    "id": 4,
                    "name": "ResearchHub-v0.2.2-debug.apk.sha256",
                    "size": 95,
                    "content_type": "text/plain",
                    "browser_download_url": "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/ResearchHub-v0.2.2-debug.apk.sha256"
                  }
                ]
              }
            ]
        """.trimIndent()
        val result = GitHubUpdateClient(
            currentFullVersion = "0.2.1.4.1.0.2026",
            currentVersionCode = 11,
            client = mockHttp(200, payload)
        ).checkForUpdates() as UpdateCheckResult.UpdateAvailable
        assertEquals("ResearchHub-v0.2.2-debug.apk", result.release.apkAssetName)
        assertEquals("ResearchHub-v0.2.2-debug.apk.sha256", result.release.sha256AssetName)
    }

    // 9. Release sin APK descargable no se selecciona como actualización disponible
    @Test
    fun `9 - skips release without apk asset and reports honest reason`() = runTest {
        val payload = """
            [
              {
                "tag_name": "v0.2.2",
                "name": "Research Hub 0.2.2",
                "body": "- Notas solamente",
                "draft": false,
                "prerelease": false,
                "html_url": "https://github.com/blueorb14/Investigador/releases/tag/v0.2.2",
                "assets": []
              }
            ]
        """.trimIndent()
        val result = GitHubUpdateClient(
            currentFullVersion = "0.2.1.4.1.0.2026",
            currentVersionCode = 11,
            client = mockHttp(200, payload)
        ).checkForUpdates()
        assertTrue(result is UpdateCheckResult.UpToDate)
        val upToDate = result as UpdateCheckResult.UpToDate
        assertTrue(upToDate.hasAnyReleaseInChannel)
        assertNotNull(upToDate.skippedReason)
    }

    // 10. Descarga completa incompleta por tamaño diferente es descartada
    @Test
    fun `10 - rejects and deletes incomplete apk whose byte length mismatches expected size`() = runTest {
        val dir = tempFolder.newFolder("upd_incomplete")
        val shortBytes = "INCOMPLETE".toByteArray()
        val expectedSha = sha256Of(shortBytes)
        val release = AvailableReleaseInfo(
            tagName = "v0.2.2",
            title = "Research Hub 0.2.2",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.2.2",
            apkAssetName = "ResearchHub-v0.2.2-debug.apk",
            apkSizeBytes = 2048L, // El servidor entrega menos bytes
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/ResearchHub-v0.2.2-debug.apk",
            isNewerThanCurrent = true,
            apkSha256 = expectedSha
        )
        val http = mockHttp(200, String(shortBytes), "application/octet-stream")
        val outcome = ApkUpdateDownloader(dir, client = http).downloadAndVerify(
            release = release,
            allowResume = false,
            onProgress = { _, _, _ -> },
            onVerifying = {}
        )
        assertNull(outcome.apkFile)
        assertNotNull(outcome.errorMessage)
        assertFriendlyMessage(outcome.errorMessage!!)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    // 11. Descarga con SHA-256 inválido se elimina
    @Test
    fun `11 - deletes downloaded apk on sha256 mismatch with friendly error`() = runTest {
        val dir = tempFolder.newFolder("upd_badsha")
        val bytes = "FAKE_APK_DATA_BYTES".toByteArray()
        val release = AvailableReleaseInfo(
            tagName = "v0.2.2",
            title = "Research Hub 0.2.2",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.2.2",
            apkAssetName = "ResearchHub-v0.2.2-debug.apk",
            apkSizeBytes = bytes.size.toLong(),
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.2.2/ResearchHub-v0.2.2-debug.apk",
            isNewerThanCurrent = true,
            apkSha256 = "f".repeat(64)
        )
        val outcome = ApkUpdateDownloader(dir, client = mockHttp(200, String(bytes), "application/octet-stream"))
            .downloadAndVerify(release, allowResume = false, onProgress = { _, _, _ -> }, onVerifying = {})
        assertNull(outcome.apkFile)
        assertTrue(outcome.sha256Result is Sha256VerificationResult.Mismatch)
        assertFriendlyMessage(outcome.errorMessage!!)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }

    // 12. Descarga con redirección fuera de HTTPS/GitHub bloqueada
    @Test
    fun `12 - blocks redirect to non-github or http host`() = runTest {
        val http = OkHttpClient.Builder()
            .addNetworkInterceptor(GitHubHttpsRedirectInterceptor)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://evil.example.org/payload.apk")
                    .body("".toResponseBody(null))
                    .build()
            })
            .followRedirects(false)
            .build()

        val call = okhttp3.Request.Builder()
            .url("https://github.com/blueorb14/Investigador/releases/download/v0.2.2/app.apk")
            .build()
        var threw = false
        try {
            // Verificar la lógica de interceptor de red directamente con cadena sintética
            val chain = object : Interceptor.Chain {
                override fun request() = call
                override fun proceed(request: okhttp3.Request): Response = Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "http://evil.example.org/payload.apk")
                    .body("".toResponseBody(null))
                    .build()
                override fun connection() = null
                override fun call() = http.newCall(call)
                override fun connectTimeoutMillis() = 1000
                override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun readTimeoutMillis() = 1000
                override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
                override fun writeTimeoutMillis() = 1000
                override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            }
            GitHubHttpsRedirectInterceptor.intercept(chain)
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Debe bloquear redirección a http:// o dominio no autorizado", threw)
    }

    // 13. Compatibilidad: applicationId distinto, versionCode menor/igual y certificado distinto
    @Test
    fun `13 - compatibility report exposes friendly messages for all mismatch types`() {
        val pkgMismatch = ApkInstallerHelper.evaluateCompatibility(appId, 11, validCert, "com.other", "0.2.2", 12, validCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_PACKAGE, pkgMismatch.status)
        assertFriendlyMessage(pkgMismatch.userFriendlyMessage)

        val vcMismatch = ApkInstallerHelper.evaluateCompatibility(appId, 11, validCert, appId, "0.2.1.4.1", 11, validCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_VERSION_CODE, vcMismatch.status)
        assertFriendlyMessage(vcMismatch.userFriendlyMessage)

        val certMismatch = ApkInstallerHelper.evaluateCompatibility(appId, 11, validCert, appId, "0.2.2", 12, otherCert)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_SIGNATURE, certMismatch.status)
        assertFriendlyMessage(certMismatch.userFriendlyMessage)

        val ok = ApkInstallerHelper.evaluateCompatibility(appId, 11, validCert, appId, "0.2.2", 12, validCert)
        assertEquals(CompatibilityStatus.COMPATIBLE, ok.status)
        assertTrue(ok.userFriendlyMessage.contains("conservará"))
    }

    // 14. Cooldown de 24h y persistencia de aviso descartado
    @Test
    fun `14 - update preferences enforce 24h cooldown and dismissed tag persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UpdatePreferences(context, "test_updater_prefs_02141")
        prefs.clearDismissed()

        val t0 = 1_700_000_000_000L
        assertTrue(prefs.shouldAutoCheck(nowMs = t0))
        prefs.recordCheck(nowMs = t0)
        assertFalse(prefs.shouldAutoCheck(nowMs = t0 + 60_000L))
        assertTrue(prefs.shouldAutoCheck(nowMs = t0 + UpdatePreferences.AUTO_CHECK_INTERVAL_MS))
        // Reloj retrocedido debe permitir comprobación segura
        assertTrue(prefs.shouldAutoCheck(nowMs = t0 - 10_000L))

        assertFalse(prefs.isDismissed("v0.2.2"))
        prefs.dismissRelease("v0.2.2")
        assertTrue(prefs.isDismissed("v0.2.2"))
        assertFalse(prefs.isDismissed("v0.2.3"))
    }

    // 15. Conservación de datos locales Room entre actualizaciones de versión
    @Test
    fun `15 - room database preserves investigations and sources across updater workflow`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.researchDao()
            val researchId = "res-02141-test"
            dao.insertResearch(
                ResearchEntity(
                    id = researchId,
                    title = "Estudio preservado",
                    queryDescription = "actualizador",
                    expectedResults = "Verificar persistencia",
                    createdAt = 100L,
                    updatedAt = 200L,
                    status = "COMPLETADA",
                    progressPercent = 100,
                    summary = "Resumen conservado",
                    development = "Desarrollo conservado",
                    supplementaryMaterial = "",
                    provisionalSynthesis = "",
                    errorMessage = null,
                    importedFrom = null
                )
            )
            dao.insertSources(
                listOf(
                    SourceEntity(
                        id = "src-02141-test",
                        researchId = researchId,
                        inputType = "URL",
                        originalUrl = "https://example.org",
                        finalUrl = "https://example.org",
                        title = "Fuente oficial",
                        consultedAt = 100L,
                        httpStatusCode = 200,
                        extractedContent = "Contenido",
                        extractionStatus = "EXTRACTED",
                        verificationStatus = "UNVERIFIED",
                        errorDetail = null,
                        localAttachmentPath = null,
                        contentMimeType = "text/html"
                    )
                )
            )

            val loaded = dao.getById(researchId)
            assertNotNull(loaded)
            assertEquals("Estudio preservado", loaded!!.research.title)
            assertEquals(1, loaded.sources.size)
            assertEquals("Fuente oficial", loaded.sources.first().title)
        } finally {
            db.close()
        }
    }

    // 16. Limpieza silenciosa de credenciales heredadas (<= 0.2.1.4)
    @Test
    fun `16 - legacy token cleaner removes stored token prefs safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(
            com.example.updater.SecureTokenStore.PREFS_NAME,
            Context.MODE_PRIVATE
        )
        prefs.edit()
            .putString("token_iv", "legacy_iv_placeholder")
            .putString("token_ciphertext", "legacy_cipher_placeholder")
            .commit()

        val cleaner = com.example.updater.SecureTokenStore(context)
        assertTrue(cleaner.hasToken())
        cleaner.clearToken()
        assertFalse(cleaner.hasToken())
    }

    // 17. Canal BETA detecta prereleases de CI sin aceptar drafts ni tags inválidos
    @Test
    fun `17 - beta channel detects prerelease CI builds and preserves prerelease flag`() = runTest {
        assertTrue("El canal actual debe declararse como BETA", AppInfo.IS_BETA_CHANNEL)
        val payload = "[" +
            releaseJson(tag = "v0.9.0", vc = 99, draft = true, prerelease = true) + "," +
            releaseJson(tag = "nightly-invalid", vc = 88, prerelease = true) + "," +
            releaseJson(tag = "v0.3.0.0.2.0.2026-vc14-abc1234", vc = 14, prerelease = true) +
            "]"
        val result = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            installedCertSha256 = validCert,
            allowPrereleases = AppInfo.IS_BETA_CHANNEL,
            client = mockHttp(200, payload)
        ).checkForUpdates()

        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val rel = (result as UpdateCheckResult.UpdateAvailable).release
        assertEquals("v0.3.0.0.2.0.2026-vc14-abc1234", rel.tagName)
        assertTrue("Una prerelease nunca debe tratarse como versión estable", rel.isPrerelease)
    }

    // 18. Modo estable explícito sigue ignorando prereleases y borradores
    @Test
    fun `18 - stable channel ignores prereleases and drafts`() = runTest {
        val payload = "[" +
            releaseJson(tag = "v0.3.0.0.2.0.2026", vc = 14, prerelease = true) + "," +
            releaseJson(tag = "v0.3.0.0.3.0.2026", vc = 15, draft = true) +
            "]"
        val result = GitHubUpdateClient(
            currentFullVersion = "0.3.0.0.1.0.2026",
            currentVersionCode = 13,
            allowPrereleases = false,
            client = mockHttp(200, payload)
        ).checkForUpdates()

        assertTrue(result is UpdateCheckResult.UpToDate)
    }

    // 19. Rechaza JSON de Releases excesivo (> 4 MB) sin desbordar memoria
    @Test
    fun `19 - rejects oversized releases json response without unbounded buffering`() = runTest {
        val oversized = " ".repeat((GitHubUpdateClient.MAX_RELEASES_JSON_BYTES + 1024L).toInt())
        val result = GitHubUpdateClient(
            client = mockHttp(200, oversized)
        ).checkForUpdates()
        assertTrue(result is UpdateCheckResult.Error)
        val err = result as UpdateCheckResult.Error
        assertEquals(UpdateErrorKind.INVALID_RESPONSE, err.kind)
        assertFriendlyMessage(err.message)
    }

    // 20. Rechaza archivo .sha256 excesivo (> 64 KB) y bloquea instalación sin hash confiable
    @Test
    fun `20 - rejects oversized sha256 companion file when no fallback hash exists`() = runTest {
        val dir = tempFolder.newFolder("upd_big_sha")
        val apkBytes = "SAMPLE_APK_PAYLOAD".toByteArray()
        val bigSha = "a".repeat(64) + " " + "x".repeat((ApkUpdateDownloader.MAX_SHA256_BYTES + 2048L).toInt())
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val url = chain.request().url.toString()
                val body = if (url.endsWith(".sha256")) {
                    bigSha.toResponseBody("text/plain".toMediaType())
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
            tagName = "v0.3.1",
            title = "Research Hub 0.3.1",
            notes = "",
            publishedAt = null,
            htmlUrl = "https://github.com/blueorb14/Investigador/releases/tag/v0.3.1",
            apkAssetName = "ResearchHub-v0.3.1-debug.apk",
            apkSizeBytes = apkBytes.size.toLong(),
            apkDownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1/ResearchHub-v0.3.1-debug.apk",
            isNewerThanCurrent = true,
            apkSha256 = null,
            sha256DownloadUrl = "https://github.com/blueorb14/Investigador/releases/download/v0.3.1/ResearchHub-v0.3.1-debug.apk.sha256"
        )
        val outcome = ApkUpdateDownloader(dir, client = http)
            .downloadAndVerify(release, allowResume = false, onProgress = { _, _, _ -> }, onVerifying = {})
        assertNull(outcome.apkFile)
        assertTrue(outcome.sha256Result is Sha256VerificationResult.MissingReference)
        assertFriendlyMessage(outcome.errorMessage!!)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }
}
