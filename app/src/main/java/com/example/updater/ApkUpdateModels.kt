package com.example.updater

import java.io.File

enum class CompatibilityStatus {
    COMPATIBLE,
    INCOMPATIBLE_PACKAGE,
    INCOMPATIBLE_VERSION_CODE,
    INCOMPATIBLE_SIGNATURE,
    CORRUPT_ARCHIVE,
    UNKNOWN
}

data class ApkCompatibilityReport(
    val status: CompatibilityStatus,
    val message: String,
    val apkPackageName: String? = null,
    val apkVersionName: String? = null,
    val apkVersionCode: Long? = null,
    val apkCertSha256: String? = null,
    val installedPackageName: String? = null,
    val installedVersionCode: Long? = null,
    val installedCertSha256: String? = null
) {
    val isCompatible: Boolean
        get() = status == CompatibilityStatus.COMPATIBLE

    val userFriendlyMessage: String
        get() = when (status) {
            CompatibilityStatus.COMPATIBLE ->
                "La actualización es compatible y conservará tus investigaciones guardadas."
            CompatibilityStatus.INCOMPATIBLE_PACKAGE ->
                "El archivo descargado no corresponde a esta aplicación y fue rechazado por seguridad."
            CompatibilityStatus.INCOMPATIBLE_VERSION_CODE ->
                "El archivo descargado no es más reciente que la versión instalada."
            CompatibilityStatus.INCOMPATIBLE_SIGNATURE ->
                "La firma de la actualización no coincide con la versión instalada. No se instaló para proteger tus datos."
            CompatibilityStatus.CORRUPT_ARCHIVE ->
                "El archivo descargado está incompleto o dañado. Intenta descargarlo de nuevo."
            CompatibilityStatus.UNKNOWN ->
                "No se pudo comprobar la compatibilidad del archivo descargado."
        }
}

sealed class Sha256VerificationResult {
    data class Match(val computedSha256: String, val expectedSha256: String, val sourceLabel: String) :
        Sha256VerificationResult()

    data class Mismatch(val computedSha256: String, val expectedSha256: String, val sourceLabel: String) :
        Sha256VerificationResult()

    data class MissingReference(val computedSha256: String, val reason: String) :
        Sha256VerificationResult()
}

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()

    data class Downloading(
        val releaseTag: String,
        val fileName: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val isResumed: Boolean = false
    ) : UpdateDownloadState() {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data class Verifying(
        val releaseTag: String,
        val stepLabel: String
    ) : UpdateDownloadState()

    data class ReadyToInstall(
        val releaseTag: String,
        val apkFile: File,
        val fileSizeBytes: Long,
        val verifiedSha256: String,
        val sha256SourceLabel: String,
        val compatibility: ApkCompatibilityReport
    ) : UpdateDownloadState()

    data class PausedOrInterrupted(
        val releaseTag: String,
        val fileName: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val reason: String,
        val canResume: Boolean
    ) : UpdateDownloadState()

    data class Failed(
        val releaseTag: String,
        val reason: String,
        val computedSha256: String? = null,
        val expectedSha256: String? = null,
        val compatibility: ApkCompatibilityReport? = null,
        val canRetry: Boolean = true
    ) : UpdateDownloadState()
}

sealed class LaunchInstallResult {
    data object Launched : LaunchInstallResult()
    data object NeedsUnknownSourcesPermission : LaunchInstallResult()
    data class Error(val message: String) : LaunchInstallResult()
}
