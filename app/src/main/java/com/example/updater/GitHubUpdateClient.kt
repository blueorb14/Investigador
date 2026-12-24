package com.example.updater

import com.example.AppInfo
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Cliente de consulta para Releases de GitHub (compatible con repositorio privado).
 *
 * Cumplimiento de Google Play Creator Program:
 * No utiliza REQUEST_INSTALL_PACKAGES ni descarga/instala APKs directamente dentro de la app;
 * muestra información verificada de la release y abre el enlace en el navegador/sistema
 * mediante Intent.ACTION_VIEW sin permisos adicionales.
 */
class GitHubUpdateClient(
    private val owner: String = AppInfo.REPO_OWNER,
    private val repo: String = AppInfo.REPO_NAME,
    private val currentFullVersion: String = AppInfo.FULL_VERSION,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build(),
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val repoAdapter = moshi.adapter(GitHubRepoResponse::class.java)
    private val releasesAdapter = moshi.adapter<List<GitHubReleaseResponse>>(
        Types.newParameterizedType(List::class.java, GitHubReleaseResponse::class.java)
    )

    suspend fun validateToken(token: String): TokenValidationResult = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext TokenValidationResult(false, "Introduce un token de acceso personal de GitHub.")
        }

        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $cleanToken")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyStr = response.body?.string().orEmpty()
                        val repoInfo = repoAdapter.fromJson(bodyStr)
                        if (repoInfo != null) {
                            val visibility = if (repoInfo.isPrivate) "privado" else "público"
                            TokenValidationResult(
                                isValid = true,
                                message = "Acceso verificado al repositorio ${repoInfo.fullName} ($visibility).",
                                repoIsPrivate = repoInfo.isPrivate
                            )
                        } else {
                            TokenValidationResult(
                                isValid = false,
                                message = "Respuesta inesperada de GitHub al validar el repositorio."
                            )
                        }
                    }
                    401 -> TokenValidationResult(
                        isValid = false,
                        message = "Token inválido o expirado (HTTP 401)."
                    )
                    403 -> TokenValidationResult(
                        isValid = false,
                        message = "Acceso denegado o límite de API alcanzado (HTTP 403). Verifica los permisos del token."
                    )
                    404 -> TokenValidationResult(
                        isValid = false,
                        message = "Repositorio $owner/$repo no encontrado o el token no tiene acceso a él (HTTP 404)."
                    )
                    else -> TokenValidationResult(
                        isValid = false,
                        message = "GitHub devolvió HTTP ${response.code} al validar el acceso."
                    )
                }
            }
        } catch (e: IOException) {
            TokenValidationResult(
                isValid = false,
                message = "Error de red al conectar con GitHub: ${e.message ?: "sin conexión"}."
            )
        }
    }

    suspend fun checkForUpdates(token: String?): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (token.isNullOrBlank()) {
            return@withContext UpdateCheckResult.NotConfigured
        }

        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases?per_page=10")
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer ${token.trim()}")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "ResearchHub/${AppInfo.PUBLIC_VERSION}")
            .get()
            .build()

        try {
            client.newCall(request).execute().use { response ->
                when (response.code) {
                    200 -> {
                        val bodyStr = response.body?.string().orEmpty()
                        val releases = releasesAdapter.fromJson(bodyStr).orEmpty()
                            .filter { !it.isDraft }
                        if (releases.isEmpty()) {
                            return@withContext UpdateCheckResult.UpToDate(latestTag = null)
                        }
                        val best = releases.maxWithOrNull { a, b ->
                            VersionComparator.compareVersions(a.tagName, b.tagName)
                        } ?: return@withContext UpdateCheckResult.UpToDate(latestTag = null)

                        val isNewer = VersionComparator.isNewer(best.tagName, currentFullVersion)
                        if (!isNewer) {
                            return@withContext UpdateCheckResult.UpToDate(latestTag = best.tagName)
                        }

                        val apkAsset = best.assets.firstOrNull {
                            it.name.endsWith(".apk", ignoreCase = true)
                        }
                        UpdateCheckResult.UpdateAvailable(
                            AvailableReleaseInfo(
                                tagName = best.tagName,
                                title = best.name?.takeIf { it.isNotBlank() } ?: best.tagName,
                                notes = best.body?.trim().orEmpty()
                                    .ifEmpty { "Sin notas de versión publicadas." },
                                publishedAt = best.publishedAt,
                                htmlUrl = best.htmlUrl,
                                apkAssetName = apkAsset?.name,
                                apkSizeBytes = apkAsset?.sizeBytes,
                                apkDownloadUrl = apkAsset?.browserDownloadUrl,
                                isNewerThanCurrent = true
                            )
                        )
                    }
                    401 -> UpdateCheckResult.Error("Token de GitHub inválido o revocado (HTTP 401).")
                    403 -> UpdateCheckResult.Error("Acceso denegado o límite de peticiones de GitHub alcanzado (HTTP 403).")
                    404 -> UpdateCheckResult.Error("No se encontró $owner/$repo o no tienes permiso de lectura (HTTP 404).")
                    else -> UpdateCheckResult.Error("Error al consultar releases en GitHub (HTTP ${response.code}).")
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Error de conexión al consultar GitHub: ${e.message ?: "sin red"}.")
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Tamaño no disponible"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(java.util.Locale.US, "%.2f MB", mb)
        } else {
            val kb = bytes / 1024.0
            String.format(java.util.Locale.US, "%.1f KB", kb)
        }
    }
}
