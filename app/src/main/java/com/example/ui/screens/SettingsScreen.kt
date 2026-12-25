package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.AppInfo
import com.example.ui.UpdaterUiState
import com.example.updater.AvailableReleaseInfo
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateDownloadState
import com.example.updater.VersionComparator

@Composable
fun SettingsScreen(
    updaterState: UpdaterUiState,
    darkThemeOverride: Boolean?,
    onDarkThemeOverrideChange: (Boolean?) -> Unit,
    onValidateAndSaveToken: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onClearToken: () -> Unit,
    onDownloadUpdate: (AvailableReleaseInfo, Boolean) -> Unit,
    onPauseOrCancelDownload: () -> Unit,
    onDiscardDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onRefreshInstallPermission: () -> Unit,
    onOpenUrl: (String) -> Unit,
    formatAssetSize: (Long?) -> String,
    modifier: Modifier = Modifier
) {
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshInstallPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Configuración",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Versión instalada, apariencia y actualización verificada desde GitHub Releases.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Version Info Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Acerca de Research Hub", style = MaterialTheme.typography.titleLarge)
                    }
                    InfoRow("Versión pública", AppInfo.PUBLIC_VERSION)
                    InfoRow("Versión completa", AppInfo.FULL_VERSION)
                    InfoRow("Código de compilación", AppInfo.VERSION_CODE.toString())
                    InfoRow("Paquete", com.example.BuildConfig.APPLICATION_ID)
                    updaterState.installedCertSha256?.let { cert ->
                        InfoRow("Firma SHA-256", "${cert.take(12)}…${cert.takeLast(8)}")
                    }
                    InfoRow("Repositorio previsto", "${AppInfo.REPO_FULL_NAME} (privado)")
                    InfoRow("Formato propio", "RHUB v${AppInfo.RHUB_FORMAT_VERSION} (contenedor ZIP)")
                    InfoRow("Funcionamiento", "Local y sin servicios en segundo plano")
                }
            }
        }

        // Theme selector
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Apariencia", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = darkThemeOverride == null,
                            onClick = { onDarkThemeOverrideChange(null) },
                            label = { Text("Sistema") },
                            modifier = Modifier.testTag("theme_system")
                        )
                        FilterChip(
                            selected = darkThemeOverride == false,
                            onClick = { onDarkThemeOverrideChange(false) },
                            label = { Text("Claro") },
                            modifier = Modifier.testTag("theme_light")
                        )
                        FilterChip(
                            selected = darkThemeOverride == true,
                            onClick = { onDarkThemeOverrideChange(true) },
                            label = { Text("Oscuro") },
                            modifier = Modifier.testTag("theme_dark")
                        )
                    }
                }
            }
        }

        // GitHub Updater Card (Direct Verified Download + Native Android Installer)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Actualizaciones (GitHub Releases)", style = MaterialTheme.typography.titleLarge)
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (updaterState.hasStoredToken) {
                                "Token configurado y cifrado con Android Keystore (AES-256-GCM)."
                            } else {
                                "Actualizador no configurado todavía. Introduce tu token personal de GitHub."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Token de acceso personal (GitHub)") },
                        placeholder = { Text("github_pat_…") },
                        leadingIcon = { Icon(Icons.Outlined.Key, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showToken) "Ocultar token" else "Mostrar token"
                                )
                            }
                        },
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_token_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onValidateAndSaveToken(tokenInput)
                                tokenInput = ""
                            },
                            enabled = !updaterState.isValidatingToken && tokenInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("validate_token_button")
                        ) {
                            if (updaterState.isValidatingToken) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Validar y guardar")
                            }
                        }

                        if (updaterState.hasStoredToken) {
                            OutlinedButton(
                                onClick = onClearToken,
                                modifier = Modifier.testTag("clear_token_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Eliminar token",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    updaterState.validationMessage?.let { msg ->
                        val isError = updaterState.validationSuccess == false
                        Surface(
                            color = if (isError) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isError) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = updaterState.hasStoredToken && !updaterState.isCheckingUpdates,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("check_updates_button")
                    ) {
                        if (updaterState.isCheckingUpdates) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Consultando releases…")
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Buscar actualizaciones")
                        }
                    }

                    UpdateResultPanel(
                        result = updaterState.checkResult,
                        downloadState = updaterState.downloadState,
                        needsUnknownSourcesPermission = updaterState.needsUnknownSourcesPermission,
                        formatAssetSize = formatAssetSize,
                        onDownloadUpdate = onDownloadUpdate,
                        onPauseOrCancelDownload = onPauseOrCancelDownload,
                        onDiscardDownload = onDiscardDownload,
                        onInstallUpdate = onInstallUpdate,
                        onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings,
                        onOpenUrl = onOpenUrl
                    )

                    Text(
                        text = "Aviso de distribución: esta compilación (0.1.2) incluye descarga autenticada desde GitHub Releases, verificación SHA-256 y REQUEST_INSTALL_PACKAGES para lanzar el instalador nativo de Android (siempre con confirmación del usuario). Por esta capacidad, no es elegible para Google Play Creator Program y está pensada para instalación privada.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}

@Composable
private fun UpdateResultPanel(
    result: UpdateCheckResult,
    downloadState: UpdateDownloadState,
    needsUnknownSourcesPermission: Boolean,
    formatAssetSize: (Long?) -> String,
    onDownloadUpdate: (AvailableReleaseInfo, Boolean) -> Unit,
    onPauseOrCancelDownload: () -> Unit,
    onDiscardDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    when (result) {
        UpdateCheckResult.NotConfigured -> {
            Text(
                text = "Estado: pendiente de configuración. No se realizan comprobaciones automáticas en segundo plano.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        is UpdateCheckResult.UpToDate -> {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (result.latestTag != null) {
                            "Actualizada · última release detectada: ${result.latestTag}"
                        } else {
                            "Sin releases posteriores detectadas en ${AppInfo.REPO_FULL_NAME}."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        is UpdateCheckResult.UpdateAvailable -> {
            val rel = result.release
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val cleanNewVersion = VersionComparator.displayVersionLabel(rel.tagName)
                    Text(
                        text = "Nueva versión disponible: $cleanNewVersion",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Versión instalada: ${AppInfo.PUBLIC_VERSION} (${AppInfo.FULL_VERSION}, vc ${AppInfo.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (!rel.apkAssetName.isNullOrBlank()) {
                        Text(
                            text = "Tamaño de la actualización: ${formatAssetSize(rel.apkSizeBytes)} · ${rel.apkAssetName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    rel.releaseVersionCode?.let { vc ->
                        Text(
                            text = "versionCode publicado: $vc (instalado: ${AppInfo.VERSION_CODE})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    rel.certCompatible?.let { compatible ->
                        Text(
                            text = if (compatible) {
                                "Firma: compatible con la instalación actual"
                            } else {
                                "Firma: incompatible (respalda .rhub antes de reinstalar)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (compatible) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                    val checksumSource = rel.sha256AssetName ?: if (!rel.apkSha256.isNullOrBlank()) "notas de la release" else null
                    checksumSource?.let {
                        Text(
                            text = "Referencia SHA-256 disponible ($it)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    rel.compatibilityWarning?.let { warn ->
                        Text(
                            text = "Aviso de compatibilidad: $warn",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = "Novedades principales:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = rel.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    DownloadProgressSection(
                        release = rel,
                        downloadState = downloadState,
                        needsUnknownSourcesPermission = needsUnknownSourcesPermission,
                        formatAssetSize = formatAssetSize,
                        onDownloadUpdate = onDownloadUpdate,
                        onPauseOrCancelDownload = onPauseOrCancelDownload,
                        onDiscardDownload = onDiscardDownload,
                        onInstallUpdate = onInstallUpdate,
                        onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings,
                        onOpenUrl = onOpenUrl
                    )
                }
            }
        }
        is UpdateCheckResult.Error -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = result.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
private fun DownloadProgressSection(
    release: AvailableReleaseInfo,
    downloadState: UpdateDownloadState,
    needsUnknownSourcesPermission: Boolean,
    formatAssetSize: (Long?) -> String,
    onDownloadUpdate: (AvailableReleaseInfo, Boolean) -> Unit,
    onPauseOrCancelDownload: () -> Unit,
    onDiscardDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val activeForThisRelease = when (downloadState) {
        is UpdateDownloadState.Downloading -> downloadState.releaseTag == release.tagName
        is UpdateDownloadState.Verifying -> downloadState.releaseTag == release.tagName
        is UpdateDownloadState.ReadyToInstall -> downloadState.releaseTag == release.tagName
        is UpdateDownloadState.PausedOrInterrupted -> downloadState.releaseTag == release.tagName
        is UpdateDownloadState.Failed -> downloadState.releaseTag == release.tagName
        UpdateDownloadState.Idle -> false
    }

    if (!activeForThisRelease || downloadState is UpdateDownloadState.Idle) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (release.apkAssetId != null || !release.apkDownloadUrl.isNullOrBlank()) {
                Button(
                    onClick = { onDownloadUpdate(release, true) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("download_update_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Descargar y verificar")
                }
            }
            OutlinedButton(
                onClick = { onOpenUrl(release.htmlUrl) },
                modifier = Modifier.testTag("open_release_button")
            ) {
                Icon(Icons.Outlined.OpenInBrowser, contentDescription = "Abrir en GitHub", modifier = Modifier.size(16.dp))
            }
        }
        return
    }

    when (downloadState) {
        is UpdateDownloadState.Downloading -> {
            val frac = downloadState.progressFraction
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (downloadState.isResumed) {
                        "Reanudando descarga…"
                    } else {
                        "Descargando ${downloadState.fileName}…"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                if (frac != null) {
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("update_download_progress")
                    )
                    Text(
                        text = "${formatAssetSize(downloadState.bytesDownloaded)} / ${formatAssetSize(downloadState.totalBytes)} (${(frac * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .testTag("update_download_progress")
                    )
                    Text(
                        text = "${formatAssetSize(downloadState.bytesDownloaded)} descargados",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                OutlinedButton(
                    onClick = onPauseOrCancelDownload,
                    modifier = Modifier.testTag("pause_download_button")
                ) {
                    Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pausar")
                }
            }
        }
        is UpdateDownloadState.Verifying -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = downloadState.stepLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        is UpdateDownloadState.ReadyToInstall -> {
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "APK verificada y compatible",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                    Text(
                        text = "SHA-256 verificado (${downloadState.sha256SourceLabel}): ${downloadState.verifiedSha256.take(16)}…${downloadState.verifiedSha256.takeLast(8)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = downloadState.compatibility.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    if (needsUnknownSourcesPermission) {
                        OutlinedButton(
                            onClick = onOpenUnknownSourcesSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("grant_install_permission_button")
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Autorizar instalación de apps desconocidas")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onInstallUpdate,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("install_update_button")
                        ) {
                            Icon(Icons.Outlined.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Instalar actualización")
                        }
                        TextButton(
                            onClick = onDiscardDownload,
                            modifier = Modifier.testTag("discard_update_button")
                        ) {
                            Text("Descartar")
                        }
                    }
                }
            }
        }
        is UpdateDownloadState.PausedOrInterrupted -> {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = downloadState.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (downloadState.bytesDownloaded > 0L) {
                        Text(
                            text = "Guardado parcialmente: ${formatAssetSize(downloadState.bytesDownloaded)}" +
                                if (downloadState.totalBytes > 0L) " de ${formatAssetSize(downloadState.totalBytes)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownloadUpdate(release, downloadState.canResume) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("resume_download_button")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (downloadState.canResume) "Reanudar" else "Reintentar")
                        }
                        TextButton(
                            onClick = onDiscardDownload,
                            modifier = Modifier.testTag("discard_partial_button")
                        ) {
                            Text("Descartar")
                        }
                    }
                }
            }
        }
        is UpdateDownloadState.Failed -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Actualización bloqueada por verificación",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = downloadState.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (!downloadState.computedSha256.isNullOrBlank()) {
                        Text(
                            text = "SHA-256 calculado: ${downloadState.computedSha256.take(16)}…${downloadState.computedSha256.takeLast(8)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    if (!downloadState.expectedSha256.isNullOrBlank()) {
                        Text(
                            text = "SHA-256 esperado: ${downloadState.expectedSha256.take(16)}…${downloadState.expectedSha256.takeLast(8)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (downloadState.canRetry) {
                            Button(
                                onClick = { onDownloadUpdate(release, false) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("retry_download_button")
                            ) {
                                Text("Reintentar descarga")
                            }
                        }
                        OutlinedButton(
                            onClick = { onOpenUrl(release.htmlUrl) },
                            modifier = Modifier.testTag("open_release_button")
                        ) {
                            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("GitHub")
                        }
                    }
                }
            }
        }
        UpdateDownloadState.Idle -> Unit
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
