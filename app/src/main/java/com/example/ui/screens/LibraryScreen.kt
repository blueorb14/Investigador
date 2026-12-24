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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.io.DocumentFormatter
import com.example.model.ResearchRecord
import com.example.model.ResearchStatus
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ResearchStatusBadge

@Composable
fun LibraryScreen(
    researches: List<ResearchRecord>,
    onImportFileClick: () -> Unit,
    onOpenResearch: (String) -> Unit,
    onShareMarkdown: (ResearchRecord) -> Unit,
    onShareRhub: (ResearchRecord) -> Unit,
    modifier: Modifier = Modifier
) {
    val importedCount = remember(researches) { researches.count { !it.importedFrom.isNullOrBlank() } }
    val withSourcesCount = remember(researches) { researches.count { it.sources.isNotEmpty() } }
    val completed = remember(researches) { researches.filter { it.status == ResearchStatus.COMPLETED } }
    val draftsOrIssues = remember(researches) { researches.filter { it.status != ResearchStatus.COMPLETED } }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Biblioteca",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Organiza tus documentos locales e importa paquetes .rhub, Markdown (.md), JSON o TXT.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Documentos locales", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${researches.size} total · $withSourcesCount con fuente · $importedCount importados",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = onImportFileClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_import_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Importar .rhub, .md, .json o .txt")
                    }
                }
            }
        }

        if (researches.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.Archive,
                    title = "Biblioteca vacía",
                    message = "Importa un documento existente o guarda una investigación desde la pestaña Nueva."
                )
            }
        } else {
            if (completed.isNotEmpty()) {
                item {
                    Text(
                        text = "Documentos completados (${completed.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                items(completed, key = { "lib_ok_${it.id}" }) { record ->
                    LibraryDocumentRow(
                        record = record,
                        onOpen = { onOpenResearch(record.id) },
                        onShareMd = { onShareMarkdown(record) },
                        onShareRhub = { onShareRhub(record) }
                    )
                }
            }

            if (draftsOrIssues.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Pendientes, canceladas o con error (${draftsOrIssues.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                items(draftsOrIssues, key = { "lib_other_${it.id}" }) { record ->
                    LibraryDocumentRow(
                        record = record,
                        onOpen = { onOpenResearch(record.id) },
                        onShareMd = { onShareMarkdown(record) },
                        onShareRhub = { onShareRhub(record) }
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun LibraryDocumentRow(
    record: ResearchRecord,
    onOpen: () -> Unit,
    onShareMd: () -> Unit,
    onShareRhub: () -> Unit
) {
    Card(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("library_item_${record.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = record.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = record.importedFrom ?: DocumentFormatter.formatDateTime(record.updatedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                ResearchStatusBadge(status = record.status)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onShareMd) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Compartir como Markdown"
                    )
                }
                IconButton(onClick = onShareRhub) {
                    Icon(
                        imageVector = Icons.Outlined.Archive,
                        contentDescription = "Compartir paquete RHUB"
                    )
                }
            }
        }
    }
}
