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
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.AppInfo
import com.example.io.DocumentFormatter
import com.example.ui.OpenAlexSettingsState
import com.example.ui.UpdaterUiState
import com.example.updater.AvailableReleaseInfo
import com.example.updater.UpdateChannel
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateDownloadState

@Composable
fun SettingsScreen(
    updaterState: UpdaterUiState,
    darkThemeOverride: Boolean?,
    onDarkThemeOverrideChange: (Boolean?) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (AvailableReleaseInfo, Boolean) -> Unit,
    onPauseOrCancelDownload: () -> Unit,
    onDiscardDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit,
    onRefreshInstallPermission: () -> Unit,
    formatAssetSize: (Long?) -> String,
    onUpdateChannelChange: (UpdateChannel) -> Unit = {},
    openAlexState: OpenAlexSettingsState = OpenAlexSettingsState(),
    onSaveOpenAlexApiKey: (String) -> Unit = {},
    onClearOpenAlexApiKey: () -> Unit = {},
    onDismissOpenAlexRecoveryWarning: () -> Unit = {},
    modifier: Modifier = Modifier
) {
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
                    text = "Ajustes",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Apariencia, información de la aplicación y actualizaciones automáticas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Acerca de Research Hub (sin datos técnicos innecesarios)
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
                    InfoRow("Versión instalada", AppInfo.PUBLIC_VERSION)
                    InfoRow("Estado del proyecto", "Fase beta")
                    InfoRow("Canal de actualizaciones", updaterState.selectedChannel.label)
                    InfoRow("Almacenamiento", "Local en este dispositivo")
                    InfoRow("Actualizaciones", "Automáticas e integradas")
                }
            }
        }

        // Apariencia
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

        // Descubrimiento académico: API key opcional de OpenAlex
        item {
            OpenAlexKeyCard(
                state = openAlexState,
                onSave = onSaveOpenAlexApiKey,
                onClear = onClearOpenAlexApiKey,
                onDismissWarning = onDismissOpenAlexRecoveryWarning
            )
        }

        // Actualizaciones integradas sin configuración manual ni tokens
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
                        Text("Actualizaciones", style = MaterialTheme.typography.titleLarge)
                    }

                    Text(
                        text = if (updaterState.lastCheckedAtMs > 0L) {
                            "Última comprobación: ${DocumentFormatter.formatDateTime(updaterState.lastCheckedAtMs)}"
                        } else {
                            "Research Hub comprueba automáticamente si hay nuevas versiones disponibles."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Canal:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = updaterState.selectedChannel == UpdateChannel.STABLE,
                            enabled = !AppInfo.IS_BETA_CHANNEL,
                            onClick = { onUpdateChannelChange(UpdateChannel.STABLE) },
                            label = { Text(UpdateChannel.STABLE.label) },
                            modifier = Modifier.testTag("update_channel_stable")
                        )
                        FilterChip(
                            selected = updaterState.selectedChannel == UpdateChannel.BETA,
                            onClick = { onUpdateChannelChange(UpdateChannel.BETA) },
                            label = { Text(UpdateChannel.BETA.label) },
                            modifier = Modifier.testTag("update_channel_beta")
                        )
                    }

                    if (AppInfo.IS_BETA_CHANNEL) {
                        Text(
                            text = "Durante esta etapa de pruebas solo está activo el canal Beta (Estable permanece bloqueado).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = !updaterState.isCheckingUpdates,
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
                            Text("Buscando actualizaciones…")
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
                        onCheckUpdates = onCheckUpdates,
                        onDownloadUpdate = onDownloadUpdate,
                        onPauseOrCancelDownload = onPauseOrCancelDownload,
                        onDiscardDownload = onDiscardDownload,
                        onInstallUpdate = onInstallUpdate,
                        onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings
                    )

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
                            text = "Cada actualización se verifica antes de abrir el instalador de Android para conservar tus investigaciones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (AvailableReleaseInfo, Boolean) -> Unit,
    onPauseOrCancelDownload: () -> Unit,
    onDiscardDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUnknownSourcesSettings: () -> Unit
) {
    when (result) {
        UpdateCheckResult.Idle -> {
            Text(
                text = "Pulsa «Buscar actualizaciones» para comprobar si hay una versión más reciente.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        is UpdateCheckResult.UpToDate -> {
            val statusMessage = when {
                !result.hasAnyReleaseInChannel ->
                    "Aún no hay versiones publicadas en el canal ${result.channel.label.lowercase()}. Versión instalada: ${AppInfo.PUBLIC_VERSION}."
                result.skippedReason != null ->
                    result.skippedReason
                else ->
                    "Tienes la versión más reciente del canal ${result.channel.label.lowercase()} (${AppInfo.PUBLIC_VERSION})."
            }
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
                        text = statusMessage,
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
                    Text(
                        text = "Nueva versión disponible: ${rel.displayVersion}" +
                            if (rel.isPrerelease) " (beta)" else " (estable)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Versión instalada: ${AppInfo.PUBLIC_VERSION}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (rel.apkSizeBytes != null && rel.apkSizeBytes > 0L) {
                        Text(
                            text = "Tamaño aproximado: ${formatAssetSize(rel.apkSizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    rel.compatibilityWarning?.let { warn ->
                        Text(
                            text = warn,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = "Novedades:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = rel.userFriendlyNotes,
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
                        onOpenUnknownSourcesSettings = onOpenUnknownSourcesSettings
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
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    TextButton(
                        onClick = onCheckUpdates,
                        modifier = Modifier.testTag("retry_check_updates_button")
                    ) {
                        Text("Reintentar")
                    }
                }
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
    onOpenUnknownSourcesSettings: () -> Unit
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
        when {
            release.certCompatible == false -> {
                Text(
                    text = "Descarga deshabilitada: esta publicación no es compatible con la firma instalada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            release.hasDownloadableApk -> {
                Button(
                    onClick = { onDownloadUpdate(release, true) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_update_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Descargar actualización")
                }
            }
            else -> {
                Text(
                    text = "El archivo de instalación para esta versión aún no está disponible.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        return
    }

    when (downloadState) {
        is UpdateDownloadState.Downloading -> {
            val frac = downloadState.progressFraction
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (downloadState.isResumed) "Reanudando descarga…" else "Descargando actualización…",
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
                            text = "Actualización lista para instalar",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                    Text(
                        text = downloadState.compatibility.userFriendlyMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Text(
                        text = "Android te pedirá confirmar la instalación antes de aplicar los cambios.",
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
                            Text("Permitir instalación")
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
                            Text("Instalar ahora")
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
                            text = "Descargado: ${formatAssetSize(downloadState.bytesDownloaded)}" +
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
                            text = "No se pudo completar la actualización",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Text(
                        text = downloadState.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (downloadState.canRetry) {
                        Button(
                            onClick = { onDownloadUpdate(release, false) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("retry_download_button")
                        ) {
                            Text("Reintentar")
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

@Composable
private fun OpenAlexKeyCard(
    state: OpenAlexSettingsState,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismissWarning: () -> Unit
) {
    var draftKey by remember { mutableStateOf("") }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("openalex_settings_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Descubrimiento académico (OpenAlex)",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = if (state.hasApiKey) {
                    "Estado: API key propia guardada y cifrada con Android Keystore."
                } else {
                    "Estado: Sin API key configurada (opcional; se envía solo a OpenAlex por HTTPS)."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!state.recoveryWarning.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.recoveryWarning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        TextButton(
                            onClick = onDismissWarning,
                            modifier = Modifier.testTag("dismiss_openalex_recovery_warning_button")
                        ) {
                            Text("Entendido")
                        }
                    }
                }
            }
            OutlinedTextField(
                value = draftKey,
                onValueChange = { draftKey = it },
                label = { Text("API key propia de OpenAlex (opcional)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("openalex_api_key_input")
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        onSave(draftKey)
                        draftKey = ""
                    },
                    enabled = draftKey.trim().isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_openalex_api_key_button")
                ) {
                    Text("Guardar clave")
                }
                if (state.hasApiKey) {
                    OutlinedButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("clear_openalex_api_key_button")
                    ) {
                        Text("Eliminar")
                    }
                }
            }
        }
    }
}
