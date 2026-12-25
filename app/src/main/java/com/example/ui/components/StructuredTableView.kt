package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.StructuredTable
import com.example.model.TableCellAlign
import com.example.model.TableCellData
import com.example.model.TableRowData
import com.example.model.TableSection

data class PlacedTableCell(
    val cell: TableCellData,
    val startRow: Int,
    val startCol: Int,
    val rowSpan: Int,
    val colSpan: Int,
    val section: TableSection
)

data class GridSlot(
    val placed: PlacedTableCell,
    val isOriginRow: Boolean,
    val isOriginCol: Boolean,
    val hasVerticalSpanAbove: Boolean,
    val hasVerticalSpanBelow: Boolean
)

data class TableGridLayout(
    val rowCount: Int,
    val columnCount: Int,
    val placedCells: List<PlacedTableCell>,
    val rows: List<List<GridSlot?>>
)

/**
 * Calcula la colocación bidimensional real de una tabla respetando `rowSpan` y `colSpan`,
 * sin recortar columnas silenciosamente.
 */
fun layoutTableGrid(table: StructuredTable): TableGridLayout {
    if (table.rows.isEmpty()) {
        return TableGridLayout(0, 0, emptyList(), emptyList())
    }
    val rowCount = table.rows.size
    val occupancy = MutableList(rowCount) { mutableListOf<GridSlot?>() }
    val placed = mutableListOf<PlacedTableCell>()
    var maxCols = 0

    fun ensureCols(rowIdx: Int, neededCols: Int) {
        val rowList = occupancy[rowIdx]
        while (rowList.size < neededCols) {
            rowList.add(null)
        }
    }

    for (r in 0 until rowCount) {
        val rowData = table.rows[r]
        var c = 0
        for (rawCell in rowData.cells) {
            val safeColSpan = rawCell.colSpan.coerceAtLeast(1)
            val safeRowSpan = rawCell.rowSpan.coerceAtLeast(1).coerceAtMost(rowCount - r)
            ensureCols(r, c + 1)
            while (c < occupancy[r].size && occupancy[r][c] != null) {
                c++
                ensureCols(r, c + 1)
            }
            val placement = PlacedTableCell(
                cell = rawCell.copy(rowSpan = safeRowSpan, colSpan = safeColSpan),
                startRow = r,
                startCol = c,
                rowSpan = safeRowSpan,
                colSpan = safeColSpan,
                section = rowData.section
            )
            placed.add(placement)

            val endCol = c + safeColSpan
            if (endCol > maxCols) maxCols = endCol

            for (dr in 0 until safeRowSpan) {
                val rr = r + dr
                ensureCols(rr, endCol)
                for (dc in 0 until safeColSpan) {
                    occupancy[rr][c + dc] = GridSlot(
                        placed = placement,
                        isOriginRow = dr == 0,
                        isOriginCol = dc == 0,
                        hasVerticalSpanAbove = dr > 0,
                        hasVerticalSpanBelow = dr < safeRowSpan - 1
                    )
                }
            }
            c = endCol
        }
    }

    val normalizedRows = occupancy.map { rowList ->
        List(maxCols) { idx -> rowList.getOrNull(idx) }
    }

    return TableGridLayout(
        rowCount = rowCount,
        columnCount = maxCols,
        placedCells = placed,
        rows = normalizedRows
    )
}

/**
 * Interpreta una tabla Markdown clásica como respaldo visual para registros guardados
 * antes de la versión 0.2.1.3 que no tenían `extractedTables`.
 */
fun parseMarkdownTable(lines: List<String>): StructuredTable {
    if (lines.isEmpty()) return StructuredTable()
    fun splitRow(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val buf = StringBuilder()
        var escaped = false
        for (ch in trimmed) {
            when {
                escaped -> {
                    buf.append(ch)
                    escaped = false
                }
                ch == '\\' -> escaped = true
                ch == '|' -> {
                    cells.add(buf.toString().trim())
                    buf.clear()
                }
                else -> buf.append(ch)
            }
        }
        cells.add(buf.toString().trim())
        return cells
    }

    val isSeparator: (List<String>) -> Boolean = { cols ->
        cols.isNotEmpty() && cols.all { it.matches(Regex("^:?-{2,}:?$")) }
    }

    val rawRows = lines.map(::splitRow)
    val hasHeaderSep = rawRows.size >= 2 && isSeparator(rawRows[1])
    val alignments: List<TableCellAlign> = if (hasHeaderSep) {
        rawRows[1].map { sep ->
            val left = sep.startsWith(":")
            val right = sep.endsWith(":")
            when {
                left && right -> TableCellAlign.CENTER
                right -> TableCellAlign.END
                else -> TableCellAlign.START
            }
        }
    } else {
        emptyList()
    }

    val resultRows = mutableListOf<TableRowData>()
    var maxCols = 0
    rawRows.forEachIndexed { idx, cols ->
        if (hasHeaderSep && idx == 1) return@forEachIndexed
        if (cols.size > maxCols) maxCols = cols.size
        val isHeaderRow = hasHeaderSep && idx == 0
        val section = if (isHeaderRow) TableSection.THEAD else TableSection.TBODY
        resultRows.add(
            TableRowData(
                section = section,
                cells = cols.mapIndexed { colIdx, text ->
                    TableCellData(
                        text = text,
                        isHeader = isHeaderRow,
                        align = alignments.getOrElse(colIdx) { TableCellAlign.START }
                    )
                }
            )
        )
    }

    return StructuredTable(
        columnCount = maxCols,
        rowCount = resultRows.size,
        hasHeader = hasHeaderSep,
        rows = resultRows
    )
}

private const val INITIAL_VISIBLE_ROWS = 30

@Composable
fun StructuredTableView(
    table: StructuredTable,
    modifier: Modifier = Modifier
) {
    val grid = remember(table) { layoutTableGrid(table) }
    var expanded by remember(table) { mutableStateOf(false) }

    if (grid.rowCount == 0 || grid.columnCount == 0) return

    val colWidths = remember(grid) {
        List(grid.columnCount) { c ->
            var maxLen = 4
            for (r in 0 until grid.rowCount) {
                val slot = grid.rows[r].getOrNull(c) ?: continue
                if (slot.isOriginRow && slot.isOriginCol && slot.placed.colSpan == 1) {
                    maxLen = maxOf(maxLen, slot.placed.cell.text.length)
                }
            }
            val computed = when {
                maxLen <= 10 -> 96.dp
                maxLen <= 20 -> 132.dp
                maxLen <= 40 -> 168.dp
                else -> 216.dp
            }
            computed
        }
    }

    val totalRows = grid.rows.size
    val needsPagination = totalRows > INITIAL_VISIBLE_ROWS
    val visibleRowCount = if (!needsPagination || expanded) totalRows else INITIAL_VISIBLE_ROWS
    val borderColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("structured_table_view")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Barra de título / metadatos de tabla
            val hasCaption = !table.caption.isNullOrBlank()
            val showMetaBar = hasCaption || table.columnCount > 3 || table.truncatedRows || table.isNested
            if (showMetaBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = table.caption?.takeIf { it.isNotBlank() } ?: "Tabla",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = buildString {
                            append("${table.rowCount}×${table.columnCount}")
                            if (table.truncatedRows) append(" · truncada")
                            if (table.isNested) append(" · anidada")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            // Rejilla visual real con desplazamiento horizontal
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                for (r in 0 until visibleRowCount) {
                    val rowSlots = grid.rows[r]
                    val rowSection = table.rows[r].section
                    val rowBg = when (rowSection) {
                        TableSection.THEAD -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        TableSection.TFOOT -> MaterialTheme.colorScheme.surfaceContainer
                        TableSection.TBODY -> if (r % 2 == 0) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        }
                    }

                    Row(
                        modifier = Modifier
                            .height(IntrinsicSize.Min)
                            .background(rowBg)
                    ) {
                        var c = 0
                        while (c < grid.columnCount) {
                            val slot = rowSlots.getOrNull(c)
                            if (slot == null) {
                                Box(
                                    modifier = Modifier
                                        .width(colWidths[c])
                                        .fillMaxHeight()
                                        .border(BorderStroke(0.5.dp, borderColor))
                                )
                                c++
                                continue
                            }

                            if (!slot.isOriginCol) {
                                c++
                                continue
                            }

                            val spanCols = slot.placed.colSpan.coerceAtMost(grid.columnCount - c)
                            val cellWidth: Dp = (c until c + spanCols)
                                .fold(0.dp) { acc, idx -> acc + colWidths[idx] }
                            val isHeaderCell = slot.placed.cell.isHeader || slot.placed.section == TableSection.THEAD
                            val cellBg = when {
                                slot.placed.section == TableSection.THEAD ->
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                slot.placed.section == TableSection.TFOOT ->
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
                                isHeaderCell ->
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                else -> rowBg
                            }
                            val textAlign = when (slot.placed.cell.align) {
                                TableCellAlign.CENTER -> TextAlign.Center
                                TableCellAlign.END -> TextAlign.End
                                TableCellAlign.START -> TextAlign.Start
                            }
                            val hAlign = when (slot.placed.cell.align) {
                                TableCellAlign.CENTER -> Alignment.CenterHorizontally
                                TableCellAlign.END -> Alignment.End
                                TableCellAlign.START -> Alignment.Start
                            }

                            Box(
                                modifier = Modifier
                                    .width(cellWidth)
                                    .fillMaxHeight()
                                    .background(cellBg)
                                    .border(BorderStroke(0.5.dp, borderColor))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                contentAlignment = when {
                                    hAlign == Alignment.CenterHorizontally -> Alignment.Center
                                    hAlign == Alignment.End -> Alignment.CenterEnd
                                    else -> Alignment.TopStart
                                }
                            ) {
                                if (slot.isOriginRow) {
                                    val content = slot.placed.cell.text
                                    Text(
                                        text = content.ifEmpty { "—" },
                                        style = if (isHeaderCell) {
                                            MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                        } else {
                                            MaterialTheme.typography.bodySmall
                                        },
                                        color = if (content.isEmpty()) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else if (isHeaderCell) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        textAlign = textAlign
                                    )
                                } else {
                                    // Celda continuada por rowspan desde la fila superior
                                    Text(
                                        text = "↳",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                            c += spanCols
                        }
                    }
                }
            }

            if (needsPagination) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(horizontal = 8.dp)
                        .testTag("toggle_table_rows_button")
                ) {
                    Text(
                        if (expanded) {
                            "Mostrar solo primeras $INITIAL_VISIBLE_ROWS filas"
                        } else {
                            "Mostrar las ${totalRows - INITIAL_VISIBLE_ROWS} filas restantes"
                        }
                    )
                }
            }
        }
    }
}
