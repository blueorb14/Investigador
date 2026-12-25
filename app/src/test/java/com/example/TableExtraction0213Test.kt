package com.example

import com.example.engine.UrlExtractionTestHelper
import com.example.io.RhubFormatManager
import com.example.model.ExtractionDiagnostics
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.TableCellAlign
import com.example.model.TableSection
import com.example.model.VerificationStatus
import com.example.ui.components.layoutTableGrid
import com.example.ui.components.parseMarkdownTable
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TableExtraction0213Test {

    @Test
    fun `owasp pqc real snapshot extracts all 5 structured tables with exact dimensions and headers`() {
        val stream = javaClass.classLoader?.getResourceAsStream("regressions/owasp_pqc.html")
            ?: throw AssertionError("Falta fixture regressions/owasp_pqc.html")
        val html = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val url = "https://cheatsheetseries.owasp.org/cheatsheets/Post_Quantum_Cryptography_Cheat_Sheet.html"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)
        assertEquals(5, diag.tablesCount)
        assertEquals(5, diag.extractedTables.size)

        val dims = diag.extractedTables.map { it.rowCount to it.columnCount }
        assertEquals(listOf(6 to 3, 4 to 4, 7 to 4, 5 to 2, 5 to 2), dims)
        assertTrue(diag.extractedTables.all { it.hasHeader })
        assertTrue(diag.extractedTables.all { it.rows.first().section == TableSection.THEAD })
    }

    @Test
    fun `mdn img real snapshot recovers both tables including technical summary inside figure`() {
        val stream = javaClass.classLoader?.getResourceAsStream("regressions/mdn_img.html")
            ?: throw AssertionError("Falta fixture regressions/mdn_img.html")
        val html = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val url = "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/img"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)
        assertEquals(2, diag.tablesCount)
        assertEquals(2, diag.extractedTables.size)

        // Primera tabla proviene de <figure class="table-container"><table class="properties">
        val techSummary = diag.extractedTables[0]
        assertTrue(techSummary.rowCount >= 4)
        assertTrue(techSummary.columnCount >= 2)
        assertTrue(
            techSummary.rows.flattenCells().any { it.text.contains("Content categories", ignoreCase = true) }
        )
        // Segunda tabla es Specifications
        val specs = diag.extractedTables[1]
        assertTrue(specs.rowCount >= 2)
    }

    @Test
    fun `complex table preserves rowspan colspan thead tbody tfoot caption align headerless nested and over 8 columns`() {
        val html = """
            <!doctype html>
            <html>
            <head><title>Tablas complejas</title></head>
            <body>
              <article>
                <h1>Matriz de pruebas</h1>
                <table>
                  <caption>Resumen de algoritmos</caption>
                  <thead>
                    <tr>
                      <th rowspan="2">Familia</th>
                      <th colspan="2" style="text-align: center">Parámetros</th>
                      <th align="right">Nivel</th>
                    </tr>
                    <tr>
                      <th>Clave pública</th>
                      <th>Firma</th>
                      <th>NIST</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr>
                      <td>ML-KEM</td>
                      <td>1184 B</td>
                      <td>—</td>
                      <td align="right">3</td>
                    </tr>
                    <tr>
                      <td>Con anidada</td>
                      <td colspan="3">
                        Detalle exterior
                        <table>
                          <tr><td>Sub A</td><td>Sub B</td></tr>
                          <tr><td>1</td><td>2</td></tr>
                        </table>
                      </td>
                    </tr>
                  </tbody>
                  <tfoot>
                    <tr><td colspan="4">Fuente: prueba controlada</td></tr>
                  </tfoot>
                </table>

                <table>
                  <tr><td>Sin cabecera 1</td><td>Valor 1</td></tr>
                  <tr><td>Sin cabecera 2</td><td>Valor 2</td></tr>
                </table>

                <table>
                  <thead>
                    <tr>${(1..12).joinToString("") { "<th>Col$it</th>" }}</tr>
                  </thead>
                  <tbody>
                    <tr>${(1..12).joinToString("") { "<td>V$it</td>" }}</tr>
                  </tbody>
                </table>
              </article>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/tables")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        // 1 principal + 1 anidada + 1 sin cabecera + 1 de 12 columnas = 4 tablas estructuradas
        assertEquals(4, diag.extractedTables.size)

        val mainTbl = diag.extractedTables[0]
        assertEquals("Resumen de algoritmos", mainTbl.caption)
        assertEquals(4, mainTbl.columnCount)
        assertTrue(mainTbl.hasHeader)
        assertTrue(mainTbl.hasFooter)
        assertFalse(mainTbl.isNested)
        assertEquals(2, mainTbl.rows[0].cells[0].rowSpan)
        assertEquals(2, mainTbl.rows[0].cells[1].colSpan)
        assertEquals(TableCellAlign.CENTER, mainTbl.rows[0].cells[1].align)
        assertEquals(TableCellAlign.END, mainTbl.rows[0].cells[2].align)
        assertEquals(TableSection.TFOOT, mainTbl.rows.last().section)

        // Verificar layoutTableGrid sin solapamientos ni recorte
        val grid = layoutTableGrid(mainTbl)
        assertEquals(4, grid.columnCount)
        assertEquals(5, grid.rowCount)
        // La celda (1,0) debe estar ocupada por el rowspan de "Familia"
        assertEquals("Familia", grid.rows[1][0]?.placed?.cell?.text)
        assertFalse(grid.rows[1][0]?.isOriginRow ?: true)
        assertEquals("Clave pública", grid.rows[1][1]?.placed?.cell?.text)

        // La tabla anidada NO contaminó filas de la principal y se conservó marcada como isNested
        val nestedTbl = diag.extractedTables[1]
        assertTrue(nestedTbl.isNested)
        assertEquals(2, nestedTbl.rowCount)
        assertEquals(2, nestedTbl.columnCount)

        // Tabla sin cabecera explícita
        val headerless = diag.extractedTables[2]
        assertFalse(headerless.hasHeader)
        assertEquals(2, headerless.rowCount)

        // Tabla de 12 columnas: CERO recorte silencioso a 8 columnas
        val wide = diag.extractedTables[3]
        assertEquals(12, wide.columnCount)
        assertEquals("Col12", wide.rows[0].cells.last().text)
        assertTrue(result.extractedText.contains("| Col12 |"))
        assertFalse(diag.warnings.any { it.contains("8 columnas") })
    }

    @Test
    fun `markdown fallback parser and rhub json roundtrip preserve structured tables and legacy compatibility`() {
        val mdTable = listOf(
            "| Nombre | Estado | Puntuación |",
            "| :--- | :---: | ---: |",
            "| ML-DSA | Aprobado | 99 |"
        )
        val parsed = parseMarkdownTable(mdTable)
        assertEquals(3, parsed.columnCount)
        assertEquals(2, parsed.rowCount)
        assertTrue(parsed.hasHeader)
        assertEquals(TableCellAlign.CENTER, parsed.rows[0].cells[1].align)
        assertEquals(TableCellAlign.END, parsed.rows[0].cells[2].align)
        assertEquals("ML-DSA", parsed.rows[1].cells[0].text)

        val record = ResearchRecord(
            id = "r-tbl",
            title = "Tablas RHUB",
            queryDescription = "Roundtrip",
            expectedResults = "",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            development = mdTable.joinToString("\n"),
            sources = listOf(
                ResearchSource(
                    id = "s-tbl",
                    researchId = "r-tbl",
                    originalUrl = "https://example.org/t",
                    title = "T",
                    consultedAt = 1_700_000_000_000L,
                    httpStatusCode = 200,
                    extractedContent = mdTable.joinToString("\n"),
                    extractionStatus = SourceExtractionStatus.EXTRACTED,
                    verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                    diagnostics = ExtractionDiagnostics(
                        tablesCount = 1,
                        extractedTables = listOf(parsed.copy(id = "tbl_1", caption = "Demo"))
                    )
                )
            )
        )
        val manager = RhubFormatManager()
        val bytes = manager.exportToBytes(record)
        val imported = manager.importFromStream(ByteArrayInputStream(bytes), "tables.rhub")
        assertTrue(imported.isSuccess)
        val restored = imported.getOrThrow().sources.first().diagnostics!!.extractedTables.first()
        assertEquals("Demo", restored.caption)
        assertEquals(3, restored.columnCount)
        assertEquals(2, restored.rowCount)

        // JSON legacy sin extractedTables sigue deserializando correctamente
        val legacy = ExtractionDiagnostics.fromJson("""{"tablesCount":1}""")
        assertNotNull(legacy)
        assertTrue(legacy!!.extractedTables.isEmpty())
    }

    private fun List<com.example.model.TableRowData>.flattenCells() = flatMap { it.cells }
}
