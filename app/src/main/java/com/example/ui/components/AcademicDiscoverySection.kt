package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.CandidateState
import com.example.model.ProviderExecutionSummary
import com.example.ui.DiscoveryUiState
import com.example.ui.OpenAlexSettingsState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AcademicDiscoverySection(
    researchId: String,
    defaultQuery: String,
    candidates: List<AcademicCandidate>,
    discoveryState: DiscoveryUiState,
    openAlexState: OpenAlexSettingsState,
    onStartDiscoveryWithConsent: (query: String, providers: Set<AcademicProviderId>) -> Unit,
    onCancelDiscovery: () -> Unit,
    onPromoteCandidate: (candidateId: String, extractAfterPromote: Boolean) -> Unit,
    onDismissCandidate: (candidateId: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showConsentDialog by remember { mutableStateOf(false) }
    var showDismissed by remember { mutableStateOf(false) }

    val isSearchingThis = discoveryState.isRunningFor(researchId)
    val summaries = discoveryState.summariesFor(researchId)
    val visibleCandidates = remember(candidates, showDismissed) {
        if (showDismissed) candidates else candidates.filter { it.state != CandidateState.DISMISSED }
    }
    val dismissedCount = remember(candidates) {
        candidates.count { it.state == CandidateState.DISMISSED }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("academic_discovery_section"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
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
                    imageVector = Icons.Outlined.School,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Descubrimiento académico (${candidates.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Solo Crossref y OpenAlex. Ningún candidato se extrae ni verifica automáticamente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isSearchingThis) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = discoveryState.progressLabel.ifBlank { "Consultando proveedores académicos…" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = onCancelDiscovery,
                        modifier = Modifier.testTag("cancel_academic_discovery_button")
                    ) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancelar búsqueda")
                    }
                }
            } else {
                Button(
                    onClick = { showConsentDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_academic_discovery_dialog_button")
                ) {
                    Icon(Icons.Outlined.School, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buscar fuentes académicas")
                }
            }

            if (summaries.isNotEmpty()) {
                ProviderSummariesPanel(
                    summaries = summaries,
                    stoppedReason = discoveryState.lastStoppedReason,
                    mergedCount = discoveryState.lastMergedDuplicatesCount,
                    ambiguousCount = discoveryState.lastAmbiguousDuplicatesCount
                )
            }

            if (dismissedCount > 0) {
                TextButton(
                    onClick = { showDismissed = !showDismissed },
                    modifier = Modifier.testTag("toggle_dismissed_candidates_button")
                ) {
                    Text(
                        if (showDismissed) "Ocultar descartadas ($dismissedCount)"
                        else "Mostrar descartadas ($dismissedCount)"
                    )
                }
            }

            if (visibleCandidates.isEmpty()) {
                Text(
                    text = "Aún no hay candidatos académicos guardados para esta investigación.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                visibleCandidates.forEachIndexed { idx, candidate ->
                    if (idx > 0) HorizontalDivider()
                    AcademicCandidateCard(
                        candidate = candidate,
                        onPromote = { onPromoteCandidate(candidate.id, false) },
                        onPromoteAndExtract = { onPromoteCandidate(candidate.id, true) },
                        onDismiss = { onDismissCandidate(candidate.id) },
                        onOpenUrl = onOpenUrl
                    )
                }
            }
        }
    }

    if (showConsentDialog) {
        AcademicDiscoveryConsentDialog(
            initialQuery = defaultQuery,
            openAlexState = openAlexState,
            onDismiss = { showConsentDialog = false },
            onConfirm = { query, providers ->
                showConsentDialog = false
                onStartDiscoveryWithConsent(query, providers)
            }
        )
    }
}

@Composable
private fun ProviderSummariesPanel(
    summaries: List<ProviderExecutionSummary>,
    stoppedReason: String?,
    mergedCount: Int,
    ambiguousCount: Int
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("discovery_provider_summaries")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Resumen de la última búsqueda",
                style = MaterialTheme.typography.titleSmall
            )
            summaries.forEach { s ->
                val statusText = when {
                    s.wasCancelled -> "cancelado"
                    s.errorMessage != null -> "incidencia: ${s.errorMessage}"
                    else -> "${s.candidatesFound} resultados (${s.pagesFetched} pág.)"
                }
                Text(
                    text = "• ${s.provider.label}: $statusText",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (s.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (mergedCount > 0 || ambiguousCount > 0) {
                Text(
                    text = "Deduplicación: $mergedCount fusionados · $ambiguousCount posibles duplicados pendientes de revisión.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!stoppedReason.isNullOrBlank()) {
                Text(
                    text = stoppedReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Text(
                text = "Nota: los límites de sesión siguen en evaluación empírica (DEC-06 pendiente).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AcademicCandidateCard(
    candidate: AcademicCandidate,
    onPromote: () -> Unit,
    onPromoteAndExtract: () -> Unit,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val targetUrl = candidate.canonicalUrl
        ?: candidate.candidateUrl
        ?: candidate.doiNormalized?.let { "https://doi.org/$it" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("academic_candidate_item"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CandidateStatePill(state = candidate.state)
            candidate.providers.forEach { provider ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = provider.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (candidate.possibleDuplicateOf != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = "Posible duplicado",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        Text(
            text = candidate.title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        val metaParts = buildList {
            if (candidate.authors.isNotEmpty()) {
                val shown = candidate.authors.take(3).joinToString(", ")
                val suffix = if (candidate.authors.size > 3) " et al." else ""
                add(shown + suffix)
            }
            candidate.publicationYear?.let { add(it.toString()) }
            candidate.venueOrJournal?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!candidate.doiNormalized.isNullOrBlank()) {
            Text(
                text = "DOI: ${candidate.doiNormalized}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            text = "Relevancia heurística: ${candidate.relevanceScore} pts (no mide veracidad)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (!candidate.abstractSnippet.isNullOrBlank() || candidate.relevanceFactors.isNotEmpty()) {
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("toggle_candidate_details_button")
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (expanded) "Ocultar detalles" else "Ver resumen y criterios")
            }
            if (expanded) {
                if (!candidate.abstractSnippet.isNullOrBlank()) {
                    Text(
                        text = candidate.abstractSnippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (candidate.relevanceFactors.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Criterios de ordenación aplicados:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        candidate.relevanceFactors.forEach { factor ->
                            Text(
                                text = "• ${factor.label} (+${factor.weight}): ${factor.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (candidate.state != CandidateState.PROMOTED_TO_SOURCE && candidate.state != CandidateState.DISMISSED) {
                OutlinedButton(
                    onClick = onPromote,
                    modifier = Modifier.testTag("promote_candidate_button")
                ) {
                    Icon(Icons.Outlined.AddLink, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Promover")
                }
                if (targetUrl != null) {
                    Button(
                        onClick = onPromoteAndExtract,
                        modifier = Modifier.testTag("promote_and_extract_candidate_button")
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Promover y extraer")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dismiss_candidate_button")
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Descartar")
                }
            }
            if (targetUrl != null) {
                TextButton(
                    onClick = { onOpenUrl(targetUrl) },
                    modifier = Modifier.testTag("open_candidate_url_button")
                ) {
                    Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Abrir")
                }
            }
        }
    }
}

@Composable
private fun CandidateStatePill(state: CandidateState) {
    val bg = when (state) {
        CandidateState.DISCOVERED -> MaterialTheme.colorScheme.surfaceContainerHigh
        CandidateState.SELECTED -> MaterialTheme.colorScheme.primaryContainer
        CandidateState.PROMOTED_TO_SOURCE -> MaterialTheme.colorScheme.tertiaryContainer
        CandidateState.DISMISSED -> MaterialTheme.colorScheme.errorContainer
    }
    val fg = when (state) {
        CandidateState.DISCOVERED -> MaterialTheme.colorScheme.onSurface
        CandidateState.SELECTED -> MaterialTheme.colorScheme.onPrimaryContainer
        CandidateState.PROMOTED_TO_SOURCE -> MaterialTheme.colorScheme.onTertiaryContainer
        CandidateState.DISMISSED -> MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = state.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun AcademicDiscoveryConsentDialog(
    initialQuery: String,
    openAlexState: OpenAlexSettingsState,
    onDismiss: () -> Unit,
    onConfirm: (query: String, providers: Set<AcademicProviderId>) -> Unit
) {
    var query by remember { mutableStateOf(initialQuery) }
    var useCrossref by remember { mutableStateOf(true) }
    var useOpenAlex by remember { mutableStateOf(true) }

    val selectedProviders = buildSet {
        if (useCrossref) add(AcademicProviderId.CROSSREF)
        if (useOpenAlex) add(AcademicProviderId.OPENALEX)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirmar búsqueda académica") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Antes de conectar, confirma que autorizas enviar el texto de consulta a los proveedores seleccionados por HTTPS:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Consulta académica") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("academic_query_input")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = useCrossref,
                        onCheckedChange = { useCrossref = it },
                        modifier = Modifier.testTag("consent_provider_crossref")
                    )
                    Column {
                        Text("Crossref", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Gratis sin clave. Devuelve DOIs y metadatos editoriales.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = useOpenAlex,
                        onCheckedChange = { useOpenAlex = it },
                        modifier = Modifier.testTag("consent_provider_openalex")
                    )
                    Column {
                        Text("OpenAlex", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (openAlexState.hasApiKey) {
                                "Se enviará tu API key propia cifrada solo a OpenAlex."
                            } else {
                                "Sin API key configurada (sujeto a cuota compartida; puede devolver 429)."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!openAlexState.recoveryWarning.isNullOrBlank()) {
                    Text(
                        text = openAlexState.recoveryWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(query.trim(), selectedProviders) },
                enabled = query.trim().isNotEmpty() && selectedProviders.isNotEmpty(),
                modifier = Modifier.testTag("confirm_academic_consent_button")
            ) {
                Text("Autorizar y buscar")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_academic_consent_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}
