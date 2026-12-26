package com.example.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

/**
 * Inspecciona compatibilidad real de una APK descargada antes de instalar y
 * lanza el instalador nativo de Android mediante FileProvider.
 *
 * Nunca realiza instalaciones silenciosas: el usuario siempre debe confirmar
 * en la pantalla estándar del instalador de paquetes de Android.
 */
object ApkInstallerHelper {

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchInstaller(context: Context, apkFile: File): LaunchInstallResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return LaunchInstallResult.Error("El archivo APK no está disponible o está vacío.")
        }
        if (!canInstallPackages(context)) {
            return LaunchInstallResult.NeedsUnknownSourcesPermission
        }
        return try {
            val intent = createInstallApkIntent(context, apkFile)
            context.startActivity(intent)
            LaunchInstallResult.Launched
        } catch (e: Exception) {
            LaunchInstallResult.Error(
                "No se pudo abrir el instalador de paquetes de Android: ${e.message ?: e.javaClass.simpleName}."
            )
        }
    }

    @Suppress("DEPRECATION")
    fun inspectApkCompatibility(
        context: Context,
        apkFile: File,
        installedVersionCodeOverride: Long? = null,
        installedCertSha256Override: String? = null
    ): ApkCompatibilityReport {
        val pm = context.packageManager
        val installedPkg = context.packageName
        val installedCode = installedVersionCodeOverride ?: readInstalledVersionCode(pm, installedPkg)
        val installedCert = normalizeHex(
            installedCertSha256Override ?: SigningInfoHelper.getInstalledCertSha256(context)
        )

        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.CORRUPT_ARCHIVE,
                message = "El archivo APK no existe o está vacío.",
                installedPackageName = installedPkg,
                installedVersionCode = installedCode,
                installedCertSha256 = installedCert
            )
        }

        val archiveFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo: PackageInfo = try {
            pm.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags)
        } catch (_: Exception) {
            null
        } ?: return ApkCompatibilityReport(
            status = CompatibilityStatus.CORRUPT_ARCHIVE,
            message = "No se pudo leer el paquete APK (archivo dañado o incompleto).",
            installedPackageName = installedPkg,
            installedVersionCode = installedCode,
            installedCertSha256 = installedCert
        )

        val apkPkg = archiveInfo.packageName
        val apkVersionName = archiveInfo.versionName
        val apkVersionCode = extractVersionCode(archiveInfo)
        val apkCert = normalizeHex(extractCertSha256(archiveInfo))

        return evaluateCompatibility(
            installedPackageName = installedPkg,
            installedVersionCode = installedCode,
            installedCertSha256 = installedCert,
            apkPackageName = apkPkg,
            apkVersionName = apkVersionName,
            apkVersionCode = apkVersionCode,
            apkCertSha256 = apkCert
        )
    }

    internal fun evaluateCompatibility(
        installedPackageName: String,
        installedVersionCode: Long?,
        installedCertSha256: String?,
        apkPackageName: String?,
        apkVersionName: String?,
        apkVersionCode: Long?,
        apkCertSha256: String?
    ): ApkCompatibilityReport {
        if (apkPackageName.isNullOrBlank() || apkPackageName != installedPackageName) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.INCOMPATIBLE_PACKAGE,
                message = "Conflicto de paquete: la APK usa «${apkPackageName ?: "desconocido"}» y la instalada usa «$installedPackageName».",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = apkVersionCode,
                apkCertSha256 = apkCertSha256,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = installedCertSha256
            )
        }

        if (apkVersionCode == null) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.UNKNOWN,
                message = "No se pudo verificar el versionCode de la APK descargada.",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = null,
                apkCertSha256 = apkCertSha256,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = installedCertSha256
            )
        }

        if (installedVersionCode != null && apkVersionCode <= installedVersionCode) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.INCOMPATIBLE_VERSION_CODE,
                message = "Conflicto de versión: el versionCode de la APK ($apkVersionCode) no supera al instalado ($installedVersionCode).",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = apkVersionCode,
                apkCertSha256 = apkCertSha256,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = installedCertSha256
            )
        }

        val normInstalled = normalizeHex(installedCertSha256)
        val normApk = normalizeHex(apkCertSha256)
        if (!normInstalled.isNullOrBlank() && !normApk.isNullOrBlank() && normInstalled != normApk) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.INCOMPATIBLE_SIGNATURE,
                message = "Conflicto de firma (INSTALL_FAILED_UPDATE_INCOMPATIBLE): el certificado de la APK no coincide con el de la app instalada. No desinstales sin exportar respaldo .rhub.",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = apkVersionCode,
                apkCertSha256 = normApk,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = normInstalled
            )
        }

        if (normApk.isNullOrBlank()) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.UNKNOWN,
                message = "No se pudo verificar el certificado de la APK descargada; revisa con precaución antes de confirmar en el instalador.",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = apkVersionCode,
                apkCertSha256 = null,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = normInstalled
            )
        }

        if (normInstalled.isNullOrBlank()) {
            return ApkCompatibilityReport(
                status = CompatibilityStatus.UNKNOWN,
                message = "No se pudo verificar el certificado de la aplicación instalada; por seguridad se bloqueó la instalación automática.",
                apkPackageName = apkPackageName,
                apkVersionName = apkVersionName,
                apkVersionCode = apkVersionCode,
                apkCertSha256 = normApk,
                installedPackageName = installedPackageName,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = null
            )
        }

        return ApkCompatibilityReport(
            status = CompatibilityStatus.COMPATIBLE,
            message = "Compatible: mismo paquete, versionCode superior y firma idéntica. Conserva tus investigaciones y configuración local.",
            apkPackageName = apkPackageName,
            apkVersionName = apkVersionName,
            apkVersionCode = apkVersionCode,
            apkCertSha256 = normApk,
            installedPackageName = installedPackageName,
            installedVersionCode = installedVersionCode,
            installedCertSha256 = normInstalled
        )
    }

    @Suppress("DEPRECATION")
    private fun readInstalledVersionCode(pm: PackageManager, pkg: String): Long? {
        return try {
            val info = pm.getPackageInfo(pkg, 0)
            extractVersionCode(info)
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun extractVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256(info: PackageInfo): String? {
        val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return null
            val sigs = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            sigs.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null

        val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun normalizeHex(raw: String?): String? {
        return raw?.replace(":", "")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    }
}
