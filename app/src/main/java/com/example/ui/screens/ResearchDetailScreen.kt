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
import com.example.io.DocumentFormatter
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.ui.ActiveTaskState
import com.example.ui.components.ExtractionStatusBadge
import com.example.ui.components.ResearchStatusBadge
import com.example.ui.components.VerificationBadge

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

            // Section 3: Desarrollo
            item {
                DocumentSectionCard(
                    number = "3",
                    title = "Desarrollo",
                    subtitle = "Texto extraído o redactado. Distínguelo del contenido contrastado.",
                    body = record.development.ifBlank {
                        "Sin contenido extraído disponible para el desarrollo."
                    }
                )
            }

            // Section 4: Material complementario
            item {
                DocumentSectionCard(
                    number = "4",
                    title = "Material complementario",
                    body = record.supplementaryMaterial.ifBlank {
                        "Sin material complementario registrado."
                    }
                )
            }

            // Section 5: Síntesis provisional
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
                        SectionHeading(number = "5", title = "Síntesis provisional")
                        Text(
                            text = record.provisionalSynthesis.ifBlank {
                                "Síntesis provisional pendiente de revisión."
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
                OutlinedTextField(value = synthesis, onValueChange = { synthesis = it }, label = { Text("5. Síntesis provisional") }, minLines = 2)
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
