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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.CodeLanguageDetector
import com.example.engine.DocumentContentBlock
import com.example.engine.DocumentImageSupport
import com.example.io.DocumentFormatter
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.AuditDecision
import com.example.model.ExtractedImage
import com.example.model.ExtractionDiagnostics
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.StructuredTable
import com.example.ui.ActiveTaskState
import com.example.ui.DiscoveryUiState
import com.example.ui.OpenAlexSettingsState
import com.example.ui.components.AcademicDiscoverySection
import com.example.ui.components.DocumentImageBlock
import com.example.ui.components.ExtractionStatusBadge
import com.example.ui.components.ResearchStatusBadge
import com.example.ui.components.StructuredTableView
import com.example.ui.components.VerificationBadge
import com.example.ui.components.parseMarkdownTable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResearchDetailScreen(
    record: ResearchRecord?,
    activeTask: ActiveTaskState?,
    onBack: () -> Unit,
    onRetryExtract: (String) -> Unit,
    onCancelExtract: (String) -> Unit,
    onCopyMarkdown: (ResearchRecord) -> Unit,
    onShareMarkdown: (ResearchRecord) -> Unit,
    onShareRhub: (ResearchRecord) -> Unit,
    onExportMarkdownFile: (ResearchRecord) -> Unit,
    onExportRhubFile: (ResearchRecord) -> Unit,
    onSaveEdits: (
        id: String,
        title: String,
        queryDescription: String,
        expectedResults: String,
        summary: String,
        development: String,
        supplementaryMaterial: String,
        provisionalSynthesis: String
    ) -> Unit,
    onDelete: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    candidates: List<AcademicCandidate> = emptyList(),
    discoveryState: DiscoveryUiState = DiscoveryUiState(),
    openAlexState: OpenAlexSettingsState = OpenAlexSettingsState(),
    onStartAcademicDiscovery: (query: String, providers: Set<AcademicProviderId>) -> Unit = { _, _ -> },
    onCancelAcademicDiscovery: () -> Unit = {},
    onPromoteCandidate: (candidateId: String, extractAfterPromote: Boolean) -> Unit = { _, _ -> },
    onDismissCandidate: (candidateId: String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Documento",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Volver"
                        )
                    }
                },
                actions = {
                    if (record != null) {
                        IconButton(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.testTag("detail_edit_button")
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Editar documento")
                        }
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.testTag("detail_delete_button")
                        ) {
                            Icon(
                                Icons.Outlined.DeleteOutline,
                                contentDescription = "Eliminar investigación",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (record == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Investigación no encontrada.",
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onBack) { Text("Volver") }
            }
            return@Scaffold
        }

        val isRunning = activeTask?.researchId == record.id || record.status == ResearchStatus.IN_PROGRESS
        val progressPct = if (activeTask?.researchId == record.id) {
            activeTask.progressPercent
        } else {
            record.progressPercent
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header & Metadata
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ResearchStatusBadge(status = record.status)
                        if (!record.importedFrom.isNullOrBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = record.importedFrom,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Text(
                        text = "Consulta: ${record.queryDescription}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (record.expectedResults.isNotBlank()) {
                        Text(
                            text = "Resultados esperados: ${record.expectedResults}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = "ID: ${record.id}\nCreada: ${DocumentFormatter.formatDateTime(record.createdAt)} · Actualizada: ${DocumentFormatter.formatDateTime(record.updatedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Active progress or error panel
            if (isRunning) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        ),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = activeTask?.stepLabel ?: "Extrayendo contenido…",
                                style = MaterialTheme.typography.titleSmall
                            )
                            LinearProgressIndicator(
                                progress = { (progressPct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            OutlinedButton(
                                onClick = { onCancelExtract(record.id) },
                                modifier = Modifier.testTag("detail_cancel_extract_button")
                            ) {
                                Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cancelar operación")
                            }
                        }
                    }
                }
            } else if (!record.errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Incidencia registrada",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = record.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            // Real Export / Copy / Share / Retry Action Bar
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onCopyMarkdown(record) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_copy_button")
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copiar", maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = { onShareMarkdown(record) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_share_md_button")
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Compartir", maxLines = 1)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onExportMarkdownFile(record) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_export_md_button")
                            ) {
                                Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Guardar .md", maxLines = 1)
                            }
                            Button(
                                onClick = { onExportRhubFile(record) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_export_rhub_button")
                            ) {
                                Icon(Icons.Outlined.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Guardar .rhub", maxLines = 1)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onShareRhub(record) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_share_rhub_button")
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Enviar .rhub", maxLines = 1)
                            }
                            if (record.sources.isNotEmpty() && !isRunning) {
                                OutlinedButton(
                                    onClick = { onRetryExtract(record.id) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_retry_button")
                                ) {
                                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reextraer", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Section 1: Resumen breve
            item {
                DocumentSectionCard(
                    number = "1",
                    title = "Resumen breve",
                    body = record.summary.ifBlank { "Sin resumen registrado todavía." }
                )
            }

            // Section 2: Fuentes
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SectionHeading(number = "2", title = "Fuentes (${record.sources.size})")
                        if (record.sources.isEmpty()) {
                            Text(
                                text = "No hay fuentes asociadas a esta investigación.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            record.sources.forEachIndexed { idx, source ->
                                if (idx > 0) HorizontalDivider()
                                SourceDetailBlock(source = source, onOpenUrl = onOpenUrl)
                            }
                        }
                    }
                }
            }

            // Section 2b: Descubrimiento académico (Crossref y OpenAlex)
            item {
                AcademicDiscoverySection(
                    researchId = record.id,
                    defaultQuery = record.queryDescription.ifBlank { record.title },
                    candidates = candidates,
                    discoveryState = discoveryState,
                    openAlexState = openAlexState,
                    onStartDiscoveryWithConsent = onStartAcademicDiscovery,
                    onCancelDiscovery = onCancelAcademicDiscovery,
                    onPromoteCandidate = onPromoteCandidate,
                    onDismissCandidate = onDismissCandidate,
                    onOpenUrl = onOpenUrl
                )
            }

            // Section 3: Desarrollo
            item {
                val allImages = remember(record.sources) {
                    record.sources.flatMap { it.diagnostics?.extractedImages.orEmpty() }
                }
                val allTables = remember(record.sources) {
                    record.sources.flatMap { it.diagnostics?.extractedTables.orEmpty() }
                }
                val primaryBaseUrl = remember(record.sources) {
                    record.sources.firstOrNull()?.let { src ->
                        src.finalUrl?.takeIf { it.isNotBlank() } ?: src.originalUrl.takeIf { it.isNotBlank() }
                    }
                }
                val developmentBody = remember(record.development, record.sources) {
                    record.development.ifBlank {
                        record.sources
                            .filter { it.extractionStatus == SourceExtractionStatus.EXTRACTED && it.extractedContent.isNotBlank() }
                            .joinToString("\n\n") { it.extractedContent }
                    }.ifBlank {
                        "Sin contenido extraído disponible para el desarrollo."
                    }
                }
                DevelopmentSectionCard(
                    body = developmentBody,
                    sourceImages = allImages,
                    sourceTables = allTables,
                    baseUrl = primaryBaseUrl,
                    onOpenUrl = onOpenUrl
                )
            }

            // Section 4: Material complementario
            item {
                val allImages = remember(record.sources) {
                    record.sources.flatMap { it.diagnostics?.extractedImages.orEmpty() }
                }
                val primaryBaseUrl = remember(record.sources) {
                    record.sources.firstOrNull()?.let { src ->
                        src.finalUrl?.takeIf { it.isNotBlank() } ?: src.originalUrl.takeIf { it.isNotBlank() }
                    }
                }
                SupplementarySectionCard(
                    body = record.supplementaryMaterial.ifBlank {
                        "No se recuperó material complementario adicional."
                    },
                    sourceImages = allImages,
                    baseUrl = primaryBaseUrl,
                    onOpenUrl = onOpenUrl
                )
            }

            // Section 5: Síntesis final provisional
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SectionHeading(number = "5", title = "Síntesis final provisional")
                        Text(
                            text = record.provisionalSynthesis.ifBlank {
                                "Síntesis final provisional pendiente de revisión."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Aviso: esta síntesis es provisional y no sustituye la verificación independiente de las fuentes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    if (showEditDialog && record != null) {
        EditResearchDialog(
            record = record,
            onDismiss = { showEditDialog = false },
            onSave = { title, query, expected, summary, dev, supp, synth ->
                onSaveEdits(record.id, title, query, expected, summary, dev, supp, synth)
                showEditDialog = false
            }
        )
    }

    if (showDeleteDialog && record != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("¿Eliminar investigación?") },
            text = { Text("Esta acción eliminará «${record.title}» y sus fuentes de la base de datos local.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete(record.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Eliminar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun SectionHeading(number: String, title: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun DocumentSectionCard(
    number: String,
    title: String,
    body: String,
    subtitle: String? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionHeading(number = number, title = title)
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SourceDetailBlock(
    source: ResearchSource,
    onOpenUrl: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (source.title.isNotBlank()) {
            Text(
                text = source.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            text = source.originalUrl,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        if (!source.finalUrl.isNullOrBlank() && source.finalUrl != source.originalUrl) {
            Text(
                text = "Redirigida a: ${source.finalUrl}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ExtractionStatusBadge(status = source.extractionStatus)
            VerificationBadge(status = source.verificationStatus)
        }
        Text(
            text = buildString {
                append("Consultada: ${DocumentFormatter.formatDateTime(source.consultedAt)}")
                source.httpStatusCode?.let { append(" · HTTP $it") }
                append(" · Tipo: ${source.inputType.label}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!source.errorDetail.isNullOrBlank()) {
            Text(
                text = "Detalle: ${source.errorDetail}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        source.diagnostics?.let { diag ->
            DiagnosticsSummaryPanel(
                diagnostics = diag,
                httpStatusCode = source.httpStatusCode
            )
        }
        TextButton(
            onClick = { onOpenUrl(source.originalUrl) },
            modifier = Modifier.testTag("open_source_url_button")
        ) {
            Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Abrir URL en navegador")
        }
    }
}

@Composable
private fun DiagnosticsSummaryPanel(
    diagnostics: ExtractionDiagnostics,
    httpStatusCode: Int?
) {
    var auditExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("source_diagnostics_panel")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "Diagnóstico de extracción",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "1. Accesible: ${if (diagnostics.pageAccessible) "Sí" else "No"} · 2. Fuente identificada: ${if (diagnostics.sourceIdentified) "Sí" else "No"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${diagnostics.contentSourceKind} · Contenedor: ${diagnostics.selectedContainer}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "3. Extraído: ${diagnostics.extractedChars} chars · Encabezados: ${diagnostics.headingsCount} · Párrafos: ${diagnostics.paragraphsCount} · Listas: ${diagnostics.listItemsCount} · " +
                    "Código: ${diagnostics.codeBlocksCount} · Tablas: ${diagnostics.tablesCount} · Citas: ${diagnostics.blockquotesCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "4. Enlaces: ${diagnostics.relevantLinksCount} (${diagnostics.referenceLinksCount} citas int.) · " +
                    "Imágenes: ${diagnostics.extractedImages.size} (${diagnostics.imagesDownloadedCount} desc., ${diagnostics.imagesFailedCount} err., ${diagnostics.imagesWithAltCount} con desc.) · " +
                    "Descartados: ${diagnostics.discardedElementsCount} · No procesables: ${diagnostics.unprocessedElementsCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "5. Integridad: ${diagnostics.integrityState} · 6. Verificación factual: ${diagnostics.factualVerificationState}",
                style = MaterialTheme.typography.labelSmall,
                color = when (diagnostics.integrityState) {
                    "COMPLETA_ESTRUCTURALMENTE" -> MaterialTheme.colorScheme.primary
                    "FALLIDA" -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.secondary
                }
            )
            if (diagnostics.rawBodyBytes != null) {
                Text(
                    text = "Tamaño HTML descargado: ${diagnostics.rawBodyBytes} bytes${if (diagnostics.downloadTruncated) " (truncado)" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (diagnostics.potentiallyIncomplete) {
                Text(
                    text = "Advertencia: contenido potencialmente incompleto (HTTP ${httpStatusCode ?: "?"} no garantiza completitud).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (diagnostics.truncations.isNotEmpty()) {
                diagnostics.truncations.forEach { trunc ->
                    Text(
                        text = "• Truncado [${trunc.kind}]: ${trunc.note}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            if (diagnostics.discardedCategories.isNotEmpty()) {
                Text(
                    text = "Limpieza aplicada: ${diagnostics.discardedCategories.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            diagnostics.warnings.forEach { warning ->
                Text(
                    text = "• $warning",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            diagnostics.unprocessedNotes.forEach { note ->
                Text(
                    text = "• $note",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (diagnostics.auditEntries.isNotEmpty() || diagnostics.omittedAuditEntriesCount > 0) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                TextButton(
                    onClick = { auditExpanded = !auditExpanded },
                    modifier = Modifier.testTag("toggle_audit_entries_button")
                ) {
                    Icon(
                        imageVector = if (auditExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = if (auditExpanded) "Ocultar auditoría" else "Mostrar auditoría",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (auditExpanded) {
                            "Ocultar auditoría por elemento (${diagnostics.auditEntries.size})"
                        } else {
                            "Ver auditoría por elemento (${diagnostics.auditEntries.size})"
                        }
                    )
                }
                if (auditExpanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audit_entries_list")
                    ) {
                        diagnostics.auditEntries.forEach { entry ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${entry.decision.label} · ${entry.elementType} · ${entry.ruleId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (entry.decision) {
                                            AuditDecision.KEPT -> MaterialTheme.colorScheme.primary
                                            AuditDecision.DISCARDED -> MaterialTheme.colorScheme.onSurfaceVariant
                                            AuditDecision.UNPROCESSABLE -> MaterialTheme.colorScheme.error
                                        }
                                    )
                                    Text(
                                        text = "Sección: ${entry.sectionPath}${entry.domSelector?.let { " · $it" }.orEmpty()} · Integridad: ${entry.integrityStatus}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = entry.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (!entry.preview.isNullOrBlank()) {
                                        Text(
                                            text = "Vista previa: ${entry.preview}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        if (diagnostics.omittedAuditEntriesCount > 0) {
                            Text(
                                text = "Nota: se omitieron ${diagnostics.omittedAuditEntriesCount} entrada(s) de auditoría adicionales por el límite de ${ExtractionDiagnostics.MAX_AUDIT_ENTRIES}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupplementarySectionCard(
    body: String,
    sourceImages: List<ExtractedImage> = emptyList(),
    baseUrl: String? = null,
    onOpenUrl: (String) -> Unit = {}
) {
    val blocks = remember(body) { DocumentImageSupport.splitStructuredBlocks(body) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionHeading(number = "4", title = "Material complementario")
            blocks.forEach { block ->
                when (block) {
                    is DocumentContentBlock.Heading -> Text(
                        text = block.text,
                        style = when (block.level) {
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        },
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    is DocumentContentBlock.ImageBlock -> DocumentImageBlock(
                        image = DocumentImageSupport.resolveImageForBlock(block.reference, sourceImages, baseUrl),
                        fallbackAlt = block.alt,
                        fallbackRef = block.reference,
                        baseUrl = baseUrl,
                        onOpenUrl = onOpenUrl
                    )
                    is DocumentContentBlock.Paragraph -> {
                        block.text.lines().forEach { line ->
                            val imageRow = DocumentImageSupport.parseSupplementaryImageLine(line)
                            if (imageRow != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = imageRow.description,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = imageRow.statusLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (imageRow.url != null) {
                                            IconButton(
                                                onClick = { onOpenUrl(imageRow.url) },
                                                modifier = Modifier.testTag("supplementary_open_image_url_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.OpenInBrowser,
                                                    contentDescription = "Abrir imagen original",
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (line.isNotBlank()) {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    is DocumentContentBlock.Code -> Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = CodeLanguageDetector.displayLabel(block.language).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = block.code,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                    is DocumentContentBlock.TableBlock -> {
                        val structured = remember(block.lines) { parseMarkdownTable(block.lines) }
                        StructuredTableView(table = structured)
                    }
                }
            }
        }
    }
}

@Composable
private fun DevelopmentSectionCard(
    body: String,
    sourceImages: List<ExtractedImage> = emptyList(),
    sourceTables: List<StructuredTable> = emptyList(),
    baseUrl: String? = null,
    onOpenUrl: (String) -> Unit = {}
) {
    val blocks = remember(body) { DocumentImageSupport.splitStructuredBlocks(body) }
    val referencedKeys = remember(blocks, sourceImages, baseUrl) {
        blocks.filterIsInstance<DocumentContentBlock.ImageBlock>()
            .mapNotNull { block ->
                DocumentImageSupport.resolveImageForBlock(block.reference, sourceImages, baseUrl)
                    ?.let(DocumentImageSupport::imageDedupKey)
            }
            .toSet()
    }
    val extraImages = remember(sourceImages, referencedKeys) {
        sourceImages
            .filter { DocumentImageSupport.imageDedupKey(it) !in referencedKeys }
            .distinctBy(DocumentImageSupport::imageDedupKey)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeading(number = "3", title = "Desarrollo")
            Text(
                text = "Contenido estructurado extraído o redactado. Distínguelo del contenido contrastado.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var tableCursor = 0
            blocks.forEach { block ->
                when (block) {
                    is DocumentContentBlock.Heading -> Text(
                        text = block.text,
                        style = when (block.level) {
                            2 -> MaterialTheme.typography.titleLarge
                            3 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        },
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    is DocumentContentBlock.ImageBlock -> DocumentImageBlock(
                        image = DocumentImageSupport.resolveImageForBlock(block.reference, sourceImages, baseUrl),
                        fallbackAlt = block.alt,
                        fallbackRef = block.reference,
                        baseUrl = baseUrl,
                        onOpenUrl = onOpenUrl
                    )
                    is DocumentContentBlock.Code -> Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = CodeLanguageDetector.displayLabel(block.language).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (block.language.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = block.code,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                    is DocumentContentBlock.TableBlock -> {
                        val structured = sourceTables.getOrNull(tableCursor)
                            ?: remember(block.lines) { parseMarkdownTable(block.lines) }
                        tableCursor++
                        StructuredTableView(table = structured)
                    }
                    is DocumentContentBlock.Paragraph -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (extraImages.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                Text(
                    text = "Imágenes adicionales detectadas (${extraImages.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                extraImages.forEach { img ->
                    DocumentImageBlock(
                        image = img,
                        fallbackAlt = img.alt,
                        fallbackRef = img.url,
                        baseUrl = baseUrl,
                        onOpenUrl = onOpenUrl
                    )
                }
            }
        }
    }
}

@Composable
private fun EditResearchDialog(
    record: ResearchRecord,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(record.title) }
    var query by remember { mutableStateOf(record.queryDescription) }
    var expected by remember { mutableStateOf(record.expectedResults) }
    var summary by remember { mutableStateOf(record.summary) }
    var development by remember { mutableStateOf(record.development) }
    var supplementary by remember { mutableStateOf(record.supplementaryMaterial) }
    var synthesis by remember { mutableStateOf(record.provisionalSynthesis) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editar investigación") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Título") })
                OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Consulta") }, minLines = 2)
                OutlinedTextField(value = expected, onValueChange = { expected = it }, label = { Text("Resultados esperados") }, minLines = 2)
                OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("1. Resumen breve") }, minLines = 2)
                OutlinedTextField(value = development, onValueChange = { development = it }, label = { Text("3. Desarrollo") }, minLines = 3)
                OutlinedTextField(value = supplementary, onValueChange = { supplementary = it }, label = { Text("4. Material complementario") }, minLines = 2)
                OutlinedTextField(value = synthesis, onValueChange = { synthesis = it }, label = { Text("5. Síntesis final provisional") }, minLines = 2)
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, query, expected, summary, development, supplementary, synthesis) },
                modifier = Modifier.testTag("edit_save_button")
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
