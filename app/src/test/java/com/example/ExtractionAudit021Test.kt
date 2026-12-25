package com.example

import com.example.engine.StructuredContentParser
import com.example.engine.UrlExtractionTestHelper
import com.example.io.DocumentFormatter
import com.example.model.AuditDecision
import com.example.model.ExtractionDiagnostics
import com.example.model.LinkKind
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Suite de auditoría y regresión estructural de Research Hub 0.2.1.
 *
 * Incluye:
 * - 3 instantáneas HTML reales descargadas durante la auditoría (RWTH Aachen, NIST CSRC, OWASP PQC).
 * - Pruebas unitarias enfocadas en cada corrección estructural y límites/truncamientos.
 * - Compatibilidad hacia atrás con JSON legado de ExtractionDiagnostics.
 *
 * Nota: cppreference (https://en.cppreference.com/w/cpp/language/while) devolvió HTTP 403
 * desde el entorno de compilación y permanece pendiente de captura HTML real desde el dispositivo.
 */
class ExtractionAudit021Test {

    private fun loadSnapshot(fileName: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream("regressions/$fileName")
        requireNotNull(stream) { "No se encontró el snapshot real regressions/$fileName" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `real snapshot - RWTH Aachen preserves article header h1, internal ref citations and bibliography links`() {
        val html = loadSnapshot("rwth_intro.html")
        val url = "https://qis.rwth-aachen.de/teaching/25ws/postquantum-crypto/script/content/CH1_Introduction/introduction.html"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        // Confirmar que se preservó el título h1 dentro de <main><header>
        assertTrue("Se esperaba encabezado h1 '1 Opening Remarks' en el texto:\n${result.extractedText}", result.extractedText.contains("Opening Remarks"))
        assertTrue("Se esperaban al menos 2 encabezados (h1 + h2), obtenidos: ${diag.headingsCount}", diag.headingsCount >= 2)
        assertTrue(diag.auditEntries.any { it.ruleId == "noise.header_preserved_article_title" && it.decision == AuditDecision.KEPT })

        // Confirmar que la navegación (<nav>) quedó descartada y auditada
        assertTrue(diag.auditEntries.any { it.ruleId == "noise.nav" && it.decision == AuditDecision.DISCARDED })

        // Confirmar recuperación de referencias internas #ref-* con destino resuelto
        val internalRefs = diag.extractedLinks.filter { it.kind == LinkKind.INTERNAL_REFERENCE }
        assertTrue("Se esperaban referencias internas #ref-*, obtenidas: $internalRefs", internalRefs.size >= 3)
        assertTrue(
            "Al menos una cita interna debe resolver su texto bibliográfico destino",
            internalRefs.any { !it.resolvedTargetText.isNullOrBlank() }
        )
        assertEquals(internalRefs.size, diag.referenceLinksCount)

        // Confirmar recuperación de enlaces externos dentro de entradas bibliográficas div#ref-* y <p>
        val externalUrls = diag.extractedLinks.filter { it.kind == LinkKind.EXTERNAL }.map { it.url }
        assertTrue("Falta joyofcryptography.com en $externalUrls", externalUrls.any { it.contains("joyofcryptography.com") })
        assertTrue("Falta doi.org en $externalUrls", externalUrls.any { it.contains("doi.org") })
        assertTrue("Falta nist.gov en $externalUrls", externalUrls.any { it.contains("nist.gov") })

        // Niveles explícitos de diagnóstico
        assertTrue(diag.pageAccessible)
        assertTrue(diag.sourceIdentified)
        assertEquals("NO_VERIFICADA", diag.factualVerificationState)
        assertFalse(diag.downloadTruncated)

        println(
            "SNAPSHOT_RWTH container=${diag.selectedContainer} headings=${diag.headingsCount} " +
                "paragraphs=${diag.paragraphsCount} listItems=${diag.listItemsCount} " +
                "links=${diag.relevantLinksCount} (refs=${diag.referenceLinksCount}) " +
                "discarded=${diag.discardedElementsCount} integrity=${diag.integrityState} " +
                "audit=${diag.auditEntries.size} omittedAudit=${diag.omittedAuditEntriesCount} " +
                "warnings=${diag.warnings}"
        )
    }

    @Test
    fun `real snapshot - NIST CSRC selects body-section instead of body and reports link truncation`() {
        val html = loadSnapshot("nist_pqc.html")
        val url = "https://csrc.nist.gov/projects/post-quantum-cryptography"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        // Antes caía en fallback `body`; ahora debe seleccionar `#body-section`
        assertEquals("#body-section", diag.selectedContainer)
        assertEquals("Portal institucional", diag.contentSourceKind)

        // Debe recuperar imágenes con alt reales de FIPS 203/204/205 y excluir banners USWDS fuera de #body-section
        val imageUrls = diag.extractedImages.map { it.url }
        assertTrue("Se esperaban imágenes FIPS en $imageUrls", imageUrls.any { it.contains("fips203", ignoreCase = true) })
        assertTrue("Se esperaban imágenes FIPS en $imageUrls", imageUrls.any { it.contains("fips204", ignoreCase = true) })
        assertTrue("Se esperaban imágenes FIPS en $imageUrls", imageUrls.any { it.contains("fips205", ignoreCase = true) })
        assertFalse("No deben colarse iconos USWDS de cabecera global: $imageUrls", imageUrls.any { it.contains("us_flag_small", ignoreCase = true) })
        assertFalse("No deben colarse iconos dot-gov de cabecera global: $imageUrls", imageUrls.any { it.contains("icon-dot-gov", ignoreCase = true) })

        // Debe informar truncamiento real de enlaces (no silencio)
        assertTrue("Se esperaba linksTruncated=true en NIST PQC", diag.linksTruncated)
        assertTrue("Se esperaba omittedLinksCount > 0 en NIST PQC", diag.omittedLinksCount > 0)
        assertEquals(StructuredContentParser.MAX_LINKS, diag.relevantLinksCount)
        assertTrue(diag.truncations.any { it.kind == "LINKS" })
        assertEquals("PARCIAL", diag.integrityState)
        assertTrue(diag.potentiallyIncomplete)
        assertEquals("NO_VERIFICADA", diag.factualVerificationState)

        println(
            "SNAPSHOT_NIST container=${diag.selectedContainer} headings=${diag.headingsCount} " +
                "paragraphs=${diag.paragraphsCount} listItems=${diag.listItemsCount} tables=${diag.tablesCount} " +
                "links=${diag.relevantLinksCount} omittedLinks=${diag.omittedLinksCount} " +
                "images=${diag.imagesWithAltCount} discarded=${diag.discardedElementsCount} " +
                "unprocessed=${diag.unprocessedElementsCount} integrity=${diag.integrityState} " +
                "audit=${diag.auditEntries.size} omittedAudit=${diag.omittedAuditEntriesCount} " +
                "hasFedReg=${result.extractedText.contains("Federal Register")} " +
                "tableAudit=${diag.auditEntries.filter { it.elementType == "table" }} " +
                "warnings=${diag.warnings}"
        )
    }

    @Test
    fun `real snapshot - OWASP PQC cleans pilcrow headings preserves tables and reports link truncation`() {
        val html = loadSnapshot("owasp_pqc.html")
        val url = "https://cheatsheetseries.owasp.org/cheatsheets/Post_Quantum_Cryptography_Cheat_Sheet.html"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        assertEquals(".md-content__inner", diag.selectedContainer)
        assertTrue("Se esperaban 14 encabezados aprox., obtenidos: ${diag.headingsCount}", diag.headingsCount >= 10)
        assertEquals(5, diag.tablesCount)

        // Ninguna línea de encabezado Markdown debe terminar con '¶'
        val headingLines = result.extractedText.lines().filter { it.startsWith("#") }
        assertTrue(headingLines.isNotEmpty())
        assertFalse(
            "No deben quedar marcadores '¶' al final de encabezados: $headingLines",
            headingLines.any { it.trimEnd().endsWith("¶") }
        )

        // No deben colarse enlaces decorativos "¶" en el material complementario
        assertFalse(diag.extractedLinks.any { it.text.trim() == "¶" })

        // Debe informar truncamiento real de enlaces
        assertTrue(diag.linksTruncated)
        assertTrue(diag.omittedLinksCount > 0)
        assertTrue(diag.truncations.any { it.kind == "LINKS" })
        assertEquals("PARCIAL", diag.integrityState)
        assertEquals("NO_VERIFICADA", diag.factualVerificationState)

        println(
            "SNAPSHOT_OWASP container=${diag.selectedContainer} headings=${diag.headingsCount} " +
                "paragraphs=${diag.paragraphsCount} listItems=${diag.listItemsCount} tables=${diag.tablesCount} " +
                "links=${diag.relevantLinksCount} omittedLinks=${diag.omittedLinksCount} " +
                "images=${diag.imagesWithAltCount} discarded=${diag.discardedElementsCount} " +
                "unprocessed=${diag.unprocessedElementsCount} integrity=${diag.integrityState} " +
                "audit=${diag.auditEntries.size} omittedAudit=${diag.omittedAuditEntriesCount}"
        )
    }

    @Test
    fun `site header with role banner is discarded while internal article header with h1 is kept`() {
        val html = """
            <html>
            <body>
              <main>
                <header role="banner"><h1>Marca Global</h1><nav>Inicio</nav></header>
                <header class="site-header"><h1>Navbar Global</h1></header>
                <header id="title-block-header"><h1>Título real del artículo</h1><p>Autor: Test</p></header>
                <p>Contenido principal suficiente para que el contenedor sea seleccionado correctamente.</p>
              </main>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/doc")
        val diag = requireNotNull(result.diagnostics)
        assertFalse(result.extractedText.contains("Marca Global"))
        assertFalse(result.extractedText.contains("Navbar Global"))
        assertTrue(result.extractedText.contains("Título real del artículo"))
        assertTrue(diag.auditEntries.any { it.ruleId == "noise.header_preserved_article_title" })
        assertTrue(diag.auditEntries.any { it.ruleId == "noise.header_site" && it.decision == AuditDecision.DISCARDED })
    }

    @Test
    fun `links inside td th figcaption and bibliography div are collected and empty sections are flagged`() {
        val html = """
            <html>
            <body>
              <article>
                <h2>Sección vacía ¶</h2>
                <h2>Tabla con enlaces</h2>
                <table>
                  <tr><th><a href="https://example.org/spec">Especificación</a></th></tr>
                  <tr><td><a href="https://example.org/rfc">RFC 1234</a></td></tr>
                </table>
                <figure>
                  <img src="/diag.png" alt="Diagrama técnico"/>
                  <figcaption>Fuente: <a href="https://example.org/fig-src">Archivo original</a></figcaption>
                </figure>
                <p>Cita en texto <a href="#ref-knuth">[1]</a>.</p>
                <div id="ref-knuth" class="csl-entry">Knuth, D. <a href="https://doi.org/10.1000/knuth">DOI</a></div>
                <h3>Sección final vacía</h3>
              </article>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/article")
        val diag = requireNotNull(result.diagnostics)
        val urls = diag.extractedLinks.map { it.url }

        assertTrue(urls.contains("https://example.org/spec"))
        assertTrue(urls.contains("https://example.org/rfc"))
        assertTrue(urls.contains("https://example.org/fig-src"))
        assertTrue(urls.contains("https://doi.org/10.1000/knuth"))
        val ref = diag.extractedLinks.firstOrNull { it.kind == LinkKind.INTERNAL_REFERENCE && it.citationTargetId == "ref-knuth" }
        assertNotNull(ref)
        assertTrue(ref!!.resolvedTargetText!!.contains("Knuth"))

        // Pilcrow limpiado y ambas secciones vacías detectadas (intermedia + final)
        assertFalse(result.extractedText.contains("¶"))
        assertTrue(diag.warnings.any { it.contains("Sección vacía") })
        assertTrue(diag.warnings.any { it.contains("Sección final vacía") })
        assertEquals(2, diag.auditEntries.count { it.ruleId == "structure.empty_section" })
        assertEquals("PARCIAL", diag.integrityState)
    }

    @Test
    fun `truncations for max images, max text chars and download cap are explicitly reported`() {
        val imgsHtml = (1..18).joinToString("\n") { i ->
            """<img src="/img/$i.png" alt="Imagen $i"/>"""
        }
        val manyImagesResult = UrlExtractionTestHelper.parseHtml(
            html = "<html><body><article><h1>Galería</h1>$imgsHtml<p>Descripción extensa de la galería para validar el contenedor principal.</p></article></body></html>",
            url = "https://example.org/gallery"
        )
        val imgDiag = requireNotNull(manyImagesResult.diagnostics)
        assertTrue(imgDiag.imagesTruncated)
        assertEquals(3, imgDiag.omittedImagesCount)
        assertEquals(StructuredContentParser.MAX_IMAGES, imgDiag.imagesWithAltCount)
        assertTrue(imgDiag.truncations.any { it.kind == "IMAGES" && it.omittedCount == 3 })
        assertEquals("PARCIAL", imgDiag.integrityState)

        val longParagraph = "a".repeat(AppInfo.MAX_EXTRACTED_TEXT_CHARS + 500)
        val longResult = UrlExtractionTestHelper.parseHtml(
            html = "<html><body><article><h1>Largo</h1><p>$longParagraph</p></article></body></html>",
            url = "https://example.org/long",
            downloadTruncated = true
        )
        val longDiag = requireNotNull(longResult.diagnostics)
        assertTrue(longDiag.textTruncated)
        assertTrue(longDiag.downloadTruncated)
        assertEquals(AppInfo.MAX_EXTRACTED_TEXT_CHARS, longResult.extractedText.length)
        assertTrue(longDiag.truncations.any { it.kind == "TEXT" })
        assertTrue(longDiag.truncations.any { it.kind == "DOWNLOAD_BYTES" })
        assertEquals("PARCIAL", longDiag.integrityState)
    }

    @Test
    fun `audit entry cap records omittedAuditEntriesCount and emits warning`() {
        val manyHeadings = (1..140).joinToString("\n") { i ->
            "<h2>Sección $i</h2><p>Texto informativo de la sección $i.</p>"
        }
        val result = UrlExtractionTestHelper.parseHtml(
            html = "<html><body><article>$manyHeadings</article></body></html>",
            url = "https://example.org/huge"
        )
        val diag = requireNotNull(result.diagnostics)
        assertEquals(ExtractionDiagnostics.MAX_AUDIT_ENTRIES, diag.auditEntries.size)
        assertTrue(diag.omittedAuditEntriesCount > 0)
        assertTrue(diag.warnings.any { it.contains("registro de auditoría alcanzó su límite", ignoreCase = true) })
    }

    @Test
    fun `legacy ExtractionDiagnostics JSON without 0_2_1 fields deserializes cleanly`() {
        val legacyJson = """
            {
              "contentSourceKind": "Documentación técnica",
              "selectedContainer": "main",
              "headingsCount": 2,
              "paragraphsCount": 5,
              "extractedChars": 420,
              "extractedLinks": [
                { "text": "Referencia", "url": "https://example.org/ref" }
              ],
              "extractedImages": [
                { "alt": "Esquema", "url": "https://example.org/img.png" }
              ]
            }
        """.trimIndent()

        val parsed = ExtractionDiagnostics.fromJson(legacyJson)
        assertNotNull(parsed)
        assertEquals("Documentación técnica", parsed!!.contentSourceKind)
        assertEquals("main", parsed.selectedContainer)
        assertEquals(LinkKind.EXTERNAL, parsed.extractedLinks.first().kind)
        assertTrue(parsed.extractedImages.first().hasAltText)
        assertTrue(parsed.pageAccessible)
        assertTrue(parsed.sourceIdentified)
        assertEquals("NO_EVALUADA", parsed.integrityState)
        assertEquals("NO_VERIFICADA", parsed.factualVerificationState)
        assertFalse(parsed.linksTruncated)
        assertEquals(0, parsed.omittedAuditEntriesCount)
    }

    @Test
    fun `formatter separates external links from internal references and renders 6-level diagnostics`() {
        val html = loadSnapshot("rwth_intro.html")
        val url = "https://qis.rwth-aachen.de/teaching/25ws/postquantum-crypto/script/content/CH1_Introduction/introduction.html"
        val res = UrlExtractionTestHelper.parseHtml(html, url)
        val src = ResearchSource(
            id = "s-rwth",
            researchId = "r-rwth",
            inputType = SourceInputType.URL,
            originalUrl = url,
            finalUrl = url,
            title = res.title,
            consultedAt = 1_700_000_000_000L,
            httpStatusCode = 200,
            extractedContent = res.extractedText,
            extractionStatus = res.status,
            verificationStatus = VerificationStatus.EXTRACTED_ONLY,
            diagnostics = res.diagnostics
        )
        val supplementary = DocumentFormatter.buildSupplementaryMaterial(src)
        assertTrue(supplementary.contains("### Enlaces relevantes encontrados en el contenido"))
        assertTrue(supplementary.contains("### Referencias internas / citas detectadas"))

        val record = ResearchRecord(
            id = "r-rwth",
            title = "RWTH Intro",
            queryDescription = "Auditoría real RWTH",
            expectedResults = "Citas y enlaces recuperados",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            supplementaryMaterial = supplementary,
            sources = listOf(src)
        )
        val md = DocumentFormatter.toMarkdown(record)
        assertTrue(md.contains("**1. Página accesible:**"))
        assertTrue(md.contains("**2. Fuente identificada:**"))
        assertTrue(md.contains("**3. Contenido extraído:**"))
        assertTrue(md.contains("**4. Conservados / descartados / no procesables:**"))
        assertTrue(md.contains("**5. Integridad de extracción:**"))
        assertTrue(md.contains("**6. Verificación factual:** NO_VERIFICADA"))
        assertTrue(md.contains("**Auditoría por elemento:**"))
    }
}
