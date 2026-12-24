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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.AppInfo
import com.example.ui.UpdaterUiState
import com.example.updater.UpdateCheckResult
import com.example.updater.VersionComparator

@Composable
fun SettingsScreen(
    updaterState: UpdaterUiState,
    darkThemeOverride: Boolean?,
    onDarkThemeOverrideChange: (Boolean?) -> Unit,
    onValidateAndSaveToken: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    onClearToken: () -> Unit,
    onOpenUrl: (String) -> Unit,
    formatAssetSize: (Long?) -> String,
    modifier: Modifier = Modifier
) {
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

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
                    text = "Versión instalada, apariencia y comprobación segura de actualizaciones en GitHub.",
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

        // GitHub Updater Card (Creator Program Compliant)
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
                        formatAssetSize = formatAssetSize,
                        onOpenUrl = onOpenUrl
                    )

                    Text(
                        text = "Nota de cumplimiento: por compatibilidad con Google Play Creator Program, esta versión no solicita REQUEST_INSTALL_PACKAGES ni instala APKs directamente. Al detectar una nueva versión, abre el enlace oficial de la release para que tú decidas si descargarla e instalarla.",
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
    formatAssetSize: (Long?) -> String,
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
                    verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                "Firma: incompatible (requiere respaldo .rhub antes de reinstalar)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (compatible) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                    rel.apkSha256?.let { hash ->
                        Text(
                            text = "SHA-256: ${hash.take(16)}…${hash.takeLast(8)}",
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
                    Button(
                        onClick = { onOpenUrl(rel.htmlUrl) },
                        modifier = Modifier.testTag("open_release_button")
                    ) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Actualizar")
                    }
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
