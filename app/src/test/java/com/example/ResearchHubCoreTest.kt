package com.example

import com.example.engine.UrlExtractionTestHelper
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.io.TextImportManager
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import com.example.updater.VersionComparator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ResearchHubCoreTest {

    @Test
    fun `url validator accepts http and https and rejects unsafe schemes`() {
        assertTrue(UrlValidator.validate("https://example.org/articulo") is UrlValidationResult.Valid)
        assertTrue(UrlValidator.validate("http://example.org") is UrlValidationResult.Valid)
        assertTrue(UrlValidator.validate("") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("example.org") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("javascript:alert(1)") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("file:///etc/passwd") is UrlValidationResult.Invalid)
        assertTrue(UrlValidator.validate("https://example.org/con espacio") is UrlValidationResult.Invalid)
    }

    @Test
    fun `html extractor extracts title and article body and detects spa or auth`() {
        val html = """
            <html><head><title>Estudio Local</title></head>
            <body><nav>Menu</nav><article><h1>Encabezado</h1><p>Contenido principal de prueba con suficiente longitud para el análisis editorial.</p></article></body></html>
        """.trimIndent()
        val ok = UrlExtractionTestHelper.parseHtml(html, "https://example.org/estudio")
        assertEquals(SourceExtractionStatus.EXTRACTED, ok.status)
        assertEquals("Estudio Local", ok.title)
        assertTrue(ok.extractedText.contains("Contenido principal de prueba"))
        assertFalse(ok.extractedText.contains("Menu"))

        val spaHtml = "<html><head><title>App</title></head><body><div id='root'></div><script>1</script><script>2</script></body></html>"
        val spa = UrlExtractionTestHelper.parseHtml(spaHtml, "https://example.org/spa")
        assertEquals(SourceExtractionStatus.JS_REQUIRED, spa.status)

        val emptyHtml = "<html><head><title>Vacía</title></head><body></body></html>"
        val empty = UrlExtractionTestHelper.parseHtml(emptyHtml, "https://example.org/empty")
        assertEquals(SourceExtractionStatus.EMPTY_CONTENT, empty.status)

        val authHtml = "<html><body><form><input type='password'/></form></body></html>"
        val auth = UrlExtractionTestHelper.parseHtml(authHtml, "https://example.org/login")
        assertEquals(SourceExtractionStatus.REQUIRES_AUTH, auth.status)
    }

    @Test
    fun `rhub export and import preserve essential fields and block zip slip`() {
        val manager = RhubFormatManager()
        val sample = ResearchRecord(
            id = "id-123",
            title = "Investigación AMOLED",
            queryDescription = "Eficiencia energética en pantallas",
            expectedResults = "Resumen técnico",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_100_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            summary = "Resumen de prueba",
            development = "Desarrollo textual",
            supplementaryMaterial = "Notas adicionales",
            provisionalSynthesis = "Síntesis provisional de prueba",
            sources = listOf(
                ResearchSource(
                    id = "src-1",
                    researchId = "id-123",
                    originalUrl = "https://example.org/amoled",
                    finalUrl = "https://example.org/amoled/",
                    title = "Artículo AMOLED",
                    consultedAt = 1_700_000_050_000L,
                    httpStatusCode = 200,
                    extractedContent = "Texto extraído de muestra.",
                    extractionStatus = SourceExtractionStatus.EXTRACTED,
                    verificationStatus = VerificationStatus.EXTRACTED_ONLY
                )
            )
        )

        val bytes = manager.exportToBytes(sample)
        val imported = manager.importFromStream(ByteArrayInputStream(bytes), "amoled.rhub")
        assertTrue(imported.isSuccess)
        val rec = imported.getOrThrow()
        assertEquals("Investigación AMOLED", rec.title)
        assertEquals("Eficiencia energética en pantallas", rec.queryDescription)
        assertEquals(1, rec.sources.size)
        assertEquals("https://example.org/amoled", rec.sources.first().originalUrl)
        assertEquals(VerificationStatus.EXTRACTED_ONLY, rec.sources.first().verificationStatus)

        // Zip Slip attack test
        val evilZipOut = ByteArrayOutputStream()
        ZipOutputStream(evilZipOut).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("boom".toByteArray())
            zip.closeEntry()
        }
        val evilImport = manager.importFromStream(ByteArrayInputStream(evilZipOut.toByteArray()), "evil.rhub")
        assertTrue(evilImport.isFailure)
        assertTrue(evilImport.exceptionOrNull() is SecurityException)

        // Validate absolute path rejection directly
        var threw = false
        try {
            manager.validateSafeEntryName(File("/rhub_virtual_sandbox"), "/etc/passwd")
        } catch (_: SecurityException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `markdown json and txt importers work honestly without inventing data`() {
        val importer = TextImportManager()

        val md = """
            # Título Markdown
            ## 1. Resumen breve
            Resumen extraído.
            ## 3. Desarrollo
            Texto con fuente https://example.org/ref
            ## 5. Síntesis provisional
            Conclusión temporal.
        """.trimIndent()
        val mdResult = importer.importMarkdown(ByteArrayInputStream(md.toByteArray()), "nota.md")
        assertTrue(mdResult.isSuccess)
        assertEquals("Título Markdown", mdResult.getOrThrow().title)
        assertEquals(1, mdResult.getOrThrow().sources.size)

        val json = """{"title":"Prueba JSON","summary":"Corto","url":"https://example.org/j"}"""
        val jsonResult = importer.importJson(ByteArrayInputStream(json.toByteArray()), "dato.json")
        assertTrue(jsonResult.isSuccess)
        assertEquals("Prueba JSON", jsonResult.getOrThrow().title)
        assertEquals("https://example.org/j", jsonResult.getOrThrow().sources.first().originalUrl)

        val txt = "Primera línea útil\nSegundo párrafo de prueba."
        val txtResult = importer.importPlainText(ByteArrayInputStream(txt.toByteArray()), "texto.txt")
        assertTrue(txtResult.isSuccess)
        assertEquals("Primera línea útil", txtResult.getOrThrow().title)
        assertTrue(txtResult.getOrThrow().development.contains("Segundo párrafo"))

        val renderedMd = DocumentFormatter.toMarkdown(mdResult.getOrThrow())
        assertTrue(renderedMd.contains("## 1. Resumen breve"))
        assertTrue(renderedMd.contains("## 2. Fuentes"))
        assertTrue(renderedMd.contains("## 3. Desarrollo"))
        assertTrue(renderedMd.contains("## 4. Material complementario"))
        assertTrue(renderedMd.contains("## 5. Síntesis final provisional"))
    }

    @Test
    fun `version comparator ignores year segment and compares 6-segment versions properly`() {
        assertFalse(VersionComparator.isNewer("0.1.0.0.0.2027", "0.1.0.0.0.2026"))
        assertFalse(VersionComparator.isNewer("0.1.0.0.0.2026", "0.1.0.0.0.2026"))
        assertTrue(VersionComparator.isNewer("0.1.0.0.1.2026", "0.1.0.0.0.2026"))
        assertTrue(VersionComparator.isNewer("0.1.0.1.0.2026", "0.1.0.0.9.2026"))
        assertTrue(VersionComparator.isNewer("0.2.0.0.0.2027", "0.1.9.9.9.2026"))
        assertTrue(VersionComparator.isNewer("v0.2", "0.1.0.0.0.2026"))
        assertEquals("0.1", VersionComparator.publicVersionLabel("0.1.0.0.0.2026"))
    }
}
