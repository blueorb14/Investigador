package com.example.updater

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class GitHubRepoResponse(
    @Json(name = "full_name") val fullName: String,
    @Json(name = "private") val isPrivate: Boolean,
    @Json(name = "html_url") val htmlUrl: String
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseAsset(
    @Json(name = "id") val id: Long? = null,
    @Json(name = "name") val name: String,
    @Json(name = "size") val sizeBytes: Long,
    @Json(name = "browser_download_url") val browserDownloadUrl: String,
    @Json(name = "content_type") val contentType: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseResponse(
    @Json(name = "tag_name") val tagName: String,
    @Json(name = "name") val name: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "draft") val isDraft: Boolean = false,
    @Json(name = "prerelease") val isPrerelease: Boolean = false,
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "html_url") val htmlUrl: String,
    @Json(name = "assets") val assets: List<GitHubReleaseAsset> = emptyList()
)

data class AvailableReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val publishedAt: String?,
    val htmlUrl: String,
    val apkAssetName: String?,
    val apkSizeBytes: Long?,
    val apkDownloadUrl: String?,
    val isNewerThanCurrent: Boolean,
    val apkSha256: String? = null,
    val releaseVersionCode: Int? = null,
    val releaseApplicationId: String? = null,
    val certSha256: String? = null,
    val compatibilityWarning: String? = null,
    val apkAssetId: Long? = null,
    val certCompatible: Boolean? = null,
    val sha256AssetId: Long? = null,
    val sha256AssetName: String? = null,
    val sha256DownloadUrl: String? = null
)

sealed class UpdateCheckResult {
    data object NotConfigured : UpdateCheckResult()
    data class UpToDate(val latestTag: String?) : UpdateCheckResult()
    data class UpdateAvailable(val release: AvailableReleaseInfo) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

data class TokenValidationResult(
    val isValid: Boolean,
    val message: String,
    val repoIsPrivate: Boolean? = null
)
