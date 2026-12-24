package com.example

import com.example.engine.UrlExtractionTestHelper
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.model.SourceInputType
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Suite de pruebas para las 7 categorías requeridas en Research Hub 0.1.1.0.0.2026:
 * 1. Página técnica con código
 * 2. Artículo convencional
 * 3. Listas anidadas/numeradas y jerarquía de encabezados
 * 4. Tabla HTML estándar
 * 5. Página MediaWiki / referencia cppreference `while` (caso obligatorio de prueba)
 * 6. Página inaccesible / protegida / autenticación / URL inválida
 * 7. Página parcialmente recuperable dependiente de JS
 */
class ExtractionUpgradeTest {

    @Test
    fun `category 1 - technical documentation preserves fenced code newlines and indentation`() {
        val html = """
            <!doctype html>
            <html>
            <head><title>Guía técnica de Kotlin</title></head>
            <body>
              <header>Portal Técnico</header>
              <nav>Inicio | Docs | Login</nav>
              <main>
                <div class="markdown-body">
                  <h1>Corrutinas básicas</h1>
                  <p>Ejemplo práctico de <code>suspend</code> y estructura de bloques.</p>
                  <pre><code class="language-kotlin">suspend fun procesar(n: Int): Int {
                var acc = 0
                while (acc &lt; n) {
                    acc++
                }
                return acc
            }</code></pre>
                  <p>Resultado esperado en ejecución secuencial.</p>
                </div>
              </main>
              <footer>Copyright 2026</footer>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://docs.example.org/coroutines")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        assertNotNull(result.diagnostics)
        val diag = result.diagnostics!!
        assertEquals("Documentación técnica", diag.contentSourceKind)
        assertEquals(".markdown-body", diag.selectedContainer)
        assertEquals(1, diag.codeBlocksCount)
        assertTrue(result.extractedText.contains("```kotlin"))
        assertTrue(result.extractedText.contains("suspend fun procesar(n: Int): Int {"))
        assertTrue(result.extractedText.contains("var acc = 0\n"))
        assertTrue(result.extractedText.contains("`suspend`"))
        assertFalse(result.extractedText.contains("Portal Técnico"))
        assertFalse(result.extractedText.contains("Login"))
    }

    @Test
    fun `category 2 - conventional article keeps headings paragraphs blockquote figure and alt`() {
        val html = """
            <html>
            <head>
              <title>Historia de las pantallas OLED</title>
              <meta name="description" content="Resumen editorial sobre eficiencia OLED en móviles.">
            </head>
            <body>
              <nav>Menú principal | Suscribirse</nav>
              <div class="cookie-banner">Aceptar cookies</div>
              <article>
                <h1>Eficiencia OLED en pantallas modernas</h1>
                <p>Las pantallas autoemisivas apagan cada subpíxel en negro absoluto para ahorrar energía.</p>
                <blockquote>El contraste infinito reduce la fatiga visual en lectura nocturna.</blockquote>
                <figure>
                  <img src="/img/oled-stack.png" alt="Capas de un panel OLED" width="600" height="400"/>
                  <figcaption>Arquitectura de capas emisivas en un panel móvil.</figcaption>
                </figure>
                <p>Consulta el <a href="/estudios/energia-2026">estudio energético completo</a> para más detalles.</p>
              </article>
              <aside>Artículos relacionados</aside>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://blog.example.org/oled")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = result.diagnostics!!
        assertEquals("Artículo / Blog", diag.contentSourceKind)
        assertEquals("article", diag.selectedContainer)
        assertEquals(1, diag.headingsCount)
        assertEquals(1, diag.blockquotesCount)
        assertEquals(1, diag.imagesWithAltCount)
        assertEquals(1, diag.relevantLinksCount)
        assertTrue(result.extractedText.contains("> El contraste infinito"))
        assertTrue(result.extractedText.contains("*Figura:* Arquitectura de capas emisivas"))
        assertFalse(result.extractedText.contains("Suscribirse"))
        assertFalse(result.extractedText.contains("Aceptar cookies"))
        assertFalse(result.extractedText.contains("Artículos relacionados"))
        assertEquals("https://blog.example.org/img/oled-stack.png", diag.extractedImages.first().url)
        assertEquals("https://blog.example.org/estudios/energia-2026", diag.extractedLinks.first().url)
    }

    @Test
    fun `category 3 - nested ordered and unordered lists preserve hierarchy and heading order`() {
        val html = """
            <html>
            <head><title>Estructura de algoritmos</title></head>
            <body>
              <main>
                <h1>Control de flujo</h1>
                <h2>Pasos principales</h2>
                <ol>
                  <li>Inicializar variables de control</li>
                  <li>Evaluar condición booleana
                    <ul>
                      <li>Si es verdadera, ejecutar cuerpo</li>
                      <li>Si es falsa, salir del bucle</li>
                    </ul>
                  </li>
                  <li>Actualizar estado antes de repetir</li>
                </ol>
                <h3>Notas adicionales</h3>
                <dl>
                  <dt>break</dt>
                  <dd>Interrumpe el bucle de forma inmediata.</dd>
                  <dt>continue</dt>
                  <dd>Salta directamente a la siguiente evaluación.</dd>
                </dl>
              </main>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/listas")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = result.diagnostics!!
        assertEquals(3, diag.headingsCount)
        assertEquals(5, diag.listItemsCount)
        val text = result.extractedText
        assertTrue(text.contains("## Control de flujo"))
        assertTrue(text.contains("1. Inicializar variables de control"))
        assertTrue(text.contains("  - Si es verdadera, ejecutar cuerpo"))
        assertTrue(text.contains("  - Si es falsa, salir del bucle"))
        assertTrue(text.contains("3. Actualizar estado antes de repetir"))
        assertTrue(text.contains("**break**\n: Interrumpe el bucle"))
    }

    @Test
    fun `category 4 - standard html table converts cleanly into markdown table`() {
        val html = """
            <html>
            <head><title>Comparativa de bucles</title></head>
            <body>
              <article>
                <h1>Comparación entre bucles</h1>
                <p>Tabla comparativa de evaluación y casos de uso.</p>
                <table>
                  <thead>
                    <tr><th>Bucle</th><th>Evaluación</th><th>Ejecución mínima</th></tr>
                  </thead>
                  <tbody>
                    <tr><td>while</td><td>Antes del cuerpo</td><td>0 veces</td></tr>
                    <tr><td>do-while</td><td>Después del cuerpo</td><td>1 vez</td></tr>
                    <tr><td>for</td><td>Antes del cuerpo</td><td>0 veces</td></tr>
                  </tbody>
                </table>
              </article>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/comparativa")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = result.diagnostics!!
        assertEquals(1, diag.tablesCount)
        assertTrue(result.extractedText.contains("| Bucle | Evaluación | Ejecución mínima |"))
        assertTrue(result.extractedText.contains("| --- | --- | --- |"))
        assertTrue(result.extractedText.contains("| do-while | Después del cuerpo | 1 vez |"))
    }

    @Test
    fun `category 5 - cppreference mediawiki while fixture eliminates nav and preserves syntax and code`() {
        val html = """
            <!doctype html>
            <html>
            <head>
              <title>while loop - cppreference.com</title>
              <meta name="generator" content="MediaWiki 1.39"/>
            </head>
            <body class="mediawiki">
              <div id="mw-page-base"></div>
              <div id="mw-head">
                <div id="p-personal"><ul><li><a href="/w/Special:UserLogin">Log in</a></li><li>Create account</li></ul></div>
                <div id="p-views"><ul><li>Discussion</li><li>View history</li><li>Edit</li></ul></div>
              </div>
              <div id="mw-panel">Navigation | Recent changes | Random page</div>
              <div id="content">
                <h1 id="firstHeading">while loop</h1>
                <div id="bodyContent">
                  <div id="mw-content-text">
                    <div class="mw-parser-output">
                      <div class="t-navbar">C++ | Language | Statements</div>
                      <p>Executes a statement repeatedly until the value of <code>condition</code> becomes false.</p>
                      <div id="toc" class="toc">Contents: Syntax, Explanation, Example</div>
                      <h2><span class="mw-headline">Syntax</span><span class="mw-editsection">[edit]</span></h2>
                      <table class="t-sdsc-begin">
                        <tr class="t-sdsc">
                          <td class="t-sdsc"><code>attr(optional) while ( condition ) statement</code></td>
                          <td class="t-sdsc-h">(1)</td>
                          <td class="t-sdsc-nopad"></td>
                        </tr>
                        <tr class="t-sdsc-sep"><td></td></tr>
                        <tr class="t-sdsc">
                          <td class="t-sdsc"><code>attr(optional) while ( declaration ) statement</code></td>
                          <td class="t-sdsc-h">(2)</td>
                          <td class="t-sdsc-nopad"></td>
                        </tr>
                      </table>
                      <h2><span class="mw-headline">Explanation</span><span class="mw-editsection">[edit]</span></h2>
                      <p>A <code>while</code> statement is equivalent to:</p>
                      <div class="t-cpp mw-geshi cpp source-cpp">
                        <div class="de1">label:</div>
                        <div class="de1">{</div>
                        <div class="de1">    if (condition) {</div>
                        <div class="de1">        statement</div>
                        <div class="de1">        goto label;</div>
                        <div class="de1">    }</div>
                        <div class="de1">}</div>
                      </div>
                      <p>See also <a href="/w/cpp/language/for">for loop</a> and <a href="/w/cpp/language/do">do-while loop</a>.</p>
                      <p><a href="/w/index.php?title=cpp/language/while&action=edit">Edit this page</a></p>
                      <h2><span class="mw-headline">Example</span><span class="mw-editsection">[edit]</span></h2>
                      <div class="t-example">
                        <p>Simple loop printing numbers from 0 to 4:</p>
                        <div class="t-example-live-link">Run this code</div>
                        <div class="mw-geshi cpp source-cpp">
                          <div class="de1">#include &lt;iostream&gt;</div>
                          <div class="de1">int main() {</div>
                          <div class="de1">    int i = 0;</div>
                          <div class="de1">    while (i &lt; 5) {</div>
                          <div class="de1">        std::cout &lt;&lt; i &lt;&lt; ' ';</div>
                          <div class="de1">        ++i;</div>
                          <div class="de1">    }</div>
                          <div class="de1">}</div>
                        </div>
                        <p>Output:</p>
                        <pre class="text">0 1 2 3 4</pre>
                      </div>
                      <h2><span class="mw-headline">Empty notes</span></h2>
                      <iframe src="https://example.org/embed"></iframe>
                      <div id="catlinks" class="catlinks">Category: C++ statements</div>
                      <div class="printfooter">Retrieved from https://en.cppreference.com</div>
                    </div>
                  </div>
                </div>
              </div>
              <div id="footer">Privacy policy | About cppreference.com</div>
            </body>
            </html>
        """.trimIndent()

        val sourceUrl = "https://en.cppreference.com/w/cpp/language/while?utm_source=chatgpt.com"
        val result = UrlExtractionTestHelper.parseHtml(html, sourceUrl)
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)

        val text = result.extractedText
        val diag = result.diagnostics!!

        // Container classification & cleaning
        assertEquals("MediaWiki / Documentación", diag.contentSourceKind)
        assertEquals("#mw-content-text .mw-parser-output", diag.selectedContainer)
        assertTrue(diag.discardedElementsCount >= 5)

        // Zero MediaWiki chrome leakage
        assertFalse(text.contains("Log in"))
        assertFalse(text.contains("Create account"))
        assertFalse(text.contains("Discussion"))
        assertFalse(text.contains("View history"))
        assertFalse(text.contains("Recent changes"))
        assertFalse(text.contains("Privacy policy"))
        assertFalse(text.contains("Retrieved from"))
        assertFalse(text.contains("Run this code"))
        assertFalse(text.contains("[edit]"))

        // Syntax section is preserved with declarations
        assertTrue(text.contains("## Syntax"))
        assertTrue(text.contains("while ( condition ) statement"))
        assertTrue(text.contains("while ( declaration ) statement"))

        // Explanation & GeSHi code indentation preserved
        assertTrue(text.contains("## Explanation"))
        assertTrue(text.contains("```cpp"))
        assertTrue(text.contains("    if (condition) {"))
        assertTrue(text.contains("        statement"))
        assertTrue(text.contains("        goto label;"))

        // Example code and output preserved
        assertTrue(text.contains("#include <iostream>"))
        assertTrue(text.contains("    while (i < 5) {"))
        assertTrue(text.contains("0 1 2 3 4"))

        // Diagnostics accurately report empty heading & unprocessable iframe
        assertTrue(diag.unprocessedElementsCount >= 1)
        assertTrue(diag.potentiallyIncomplete)
        assertTrue(diag.warnings.any { it.contains("Empty notes") })
        assertTrue(diag.unprocessedNotes.any { it.contains("iframe") })

        // Relevant links exclude action=edit and resolve absolute URLs
        assertTrue(diag.extractedLinks.any { it.url == "https://en.cppreference.com/w/cpp/language/for" })
        assertTrue(diag.extractedLinks.any { it.url == "https://en.cppreference.com/w/cpp/language/do" })
        assertFalse(diag.extractedLinks.any { it.url.contains("action=edit") })

        // DocumentFormatter emits all 5 sections + diagnostics + supplementary material
        val src = ResearchSource(
            id = "s-cpp",
            researchId = "r-cpp",
            inputType = SourceInputType.URL,
            originalUrl = sourceUrl,
            finalUrl = sourceUrl,
            title = result.title,
            consultedAt = 1_700_000_000_000L,
            httpStatusCode = 200,
            extractedContent = text,
            extractionStatus = result.status,
            verificationStatus = VerificationStatus.EXTRACTED_ONLY,
            diagnostics = diag
        )
        val record = ResearchRecord(
            id = "r-cpp",
            title = "Bucles while en C++",
            queryDescription = "Cómo funcionan los bucles while en C++",
            expectedResults = "Sintaxis, ejemplos y comparación",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            sources = listOf(src)
        )
        val supplementary = DocumentFormatter.buildSupplementaryMaterial(src)
        val fullRecord = record.copy(
            summary = DocumentFormatter.buildSummaryFromExtraction(record, src),
            development = text,
            supplementaryMaterial = supplementary,
            provisionalSynthesis = DocumentFormatter.buildProvisionalSynthesis(record, src)
        )
        val md = DocumentFormatter.toMarkdown(fullRecord)
        assertTrue(supplementary.contains("for loop"))
        assertTrue(md.contains("## 1. Resumen breve"))
        assertTrue(md.contains("## 2. Fuentes"))
        assertTrue(md.contains("#### Diagnóstico de extracción"))
        assertTrue(md.contains("## 3. Desarrollo"))
        assertTrue(md.contains("## 4. Material complementario"))
        assertTrue(md.contains("## 5. Síntesis final provisional"))
    }

    @Test
    fun `category 6 - protected auth empty and invalid urls are reported honestly`() {
        assertTrue(UrlValidator.validate("ftp://invalid.example.org") is UrlValidationResult.Invalid)

        val cfHtml = "<html><head><title>Just a moment...</title></head><body><div class='cf-browser-verification'>Checking your browser</div></body></html>"
        val cf = UrlExtractionTestHelper.parseHtml(cfHtml, "https://protected.example.org")
        assertEquals(SourceExtractionStatus.BLOCKED_OR_PROTECTED, cf.status)
        assertTrue(cf.diagnostics!!.potentiallyIncomplete)

        val loginHtml = "<html><head><title>Iniciar sesión</title></head><body><form><input type='text' name='user'/><input type='password' name='pass'/></form></body></html>"
        val login = UrlExtractionTestHelper.parseHtml(loginHtml, "https://private.example.org/login")
        assertEquals(SourceExtractionStatus.REQUIRES_AUTH, login.status)
        assertTrue(login.diagnostics!!.potentiallyIncomplete)

        val emptyHtml = "<html><head><title>Sin contenido</title></head><body><div></div></body></html>"
        val empty = UrlExtractionTestHelper.parseHtml(emptyHtml, "https://empty.example.org")
        assertEquals(SourceExtractionStatus.EMPTY_CONTENT, empty.status)
    }

    @Test
    fun `category 7 - partially recoverable spa retains static snippet and warns about js`() {
        val html = """
            <html>
            <head><title>Panel SPA</title></head>
            <body>
              <div id="root">
                <p>Resumen estático previo de la documentación antes de la hidratación.</p>
              </div>
              <noscript>Please enable JavaScript to view the interactive sections.</noscript>
              <script src="/bundle.js"></script>
              <script src="/vendor.js"></script>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://spa.example.org/doc")
        assertEquals(SourceExtractionStatus.JS_REQUIRED, result.status)
        assertTrue(result.extractedText.contains("Resumen estático previo"))
        val diag = requireNotNull(result.diagnostics)
        assertTrue(diag.requiresDynamicJs)
        assertTrue(diag.potentiallyIncomplete)
        assertTrue(diag.warnings.any { it.contains("parcialmente recuperable", ignoreCase = true) })
    }

    @Test
    fun `rhub roundtrip preserves diagnostics and accepts legacy v1_0 packages without diagnostics`() {
        val manager = RhubFormatManager()
        val sample = ResearchRecord(
            id = "diag-rhub-1",
            title = "Prueba RHUB v0.1.1",
            queryDescription = "Validar diagnósticos en .rhub",
            expectedResults = "Conservación fiel",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_100_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            summary = "Resumen",
            development = "```cpp\nwhile (true) break;\n```",
            supplementaryMaterial = "Enlaces",
            provisionalSynthesis = "Síntesis final provisional",
            sources = listOf(
                ResearchSource(
                    id = "s1",
                    researchId = "diag-rhub-1",
                    originalUrl = "https://example.org/while",
                    title = "While",
                    consultedAt = 1_700_000_050_000L,
                    httpStatusCode = 200,
                    extractedContent = "```cpp\nwhile (true) break;\n```",
                    extractionStatus = SourceExtractionStatus.EXTRACTED,
                    verificationStatus = VerificationStatus.EXTRACTED_ONLY,
                    diagnostics = com.example.model.ExtractionDiagnostics(
                        contentSourceKind = "Documentación técnica",
                        selectedContainer = "main",
                        codeBlocksCount = 1,
                        extractedChars = 28
                    )
                )
            )
        )

        val bytes = manager.exportToBytes(sample)
        val roundtrip = manager.importFromStream(ByteArrayInputStream(bytes), "test.rhub")
        assertTrue(roundtrip.isSuccess)
        val importedDiag = roundtrip.getOrThrow().sources.first().diagnostics
        assertNotNull(importedDiag)
        assertEquals("Documentación técnica", importedDiag!!.contentSourceKind)
        assertEquals(1, importedDiag.codeBlocksCount)

        // Legacy v1.0 .rhub using authentic v1.0 schema without diagnostics field inside sources.json
        val legacyZip = ByteArrayOutputStream()
        ZipOutputStream(legacyZip).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(
                """
                {
                  "format": "RHUB",
                  "formatVersion": "1.0",
                  "appVersion": "0.1.0.0.0.2026",
                  "appPublicVersion": "0.1",
                  "researchId": "old-1",
                  "title": "Legado",
                  "queryDescription": "Consulta vieja",
                  "expectedResults": "",
                  "status": "COMPLETED",
                  "progressPercent": 100,
                  "createdAt": 1700000000000,
                  "updatedAt": 1700000000000,
                  "exportedAt": 1700000000000,
                  "summary": "S",
                  "development": "D",
                  "supplementaryMaterial": "",
                  "provisionalSynthesis": "P",
                  "sourceCount": 1,
                  "sections": ["Resumen breve", "Fuentes", "Desarrollo", "Material complementario", "Síntesis provisional"]
                }
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("sources.json"))
            zip.write(
                """
                {
                  "formatVersion": "1.0",
                  "verificationNotice": "Las fuentes descargadas no se consideran verificadas automáticamente.",
                  "sources": [
                    {
                      "id": "os1",
                      "inputType": "URL",
                      "originalUrl": "https://example.org",
                      "title": "Old",
                      "extractedContent": "Texto",
                      "extractionStatus": "EXTRACTED",
                      "verificationStatus": "EXTRACTED_ONLY"
                    }
                  ]
                }
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("investigation.md"))
            zip.write("# Legado\n".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("metadata/info.json"))
            zip.write(
                """
                {
                  "generator": "Research Hub",
                  "fullVersion": "0.1.0.0.0.2026",
                  "publicVersion": "0.1",
                  "exportedAtIso": "2026-01-01T00:00:00Z"
                }
                """.trimIndent().toByteArray()
            )
            zip.closeEntry()
        }
        val legacyImported = manager.importFromStream(ByteArrayInputStream(legacyZip.toByteArray()), "legacy.rhub")
        assertTrue(legacyImported.exceptionOrNull()?.message ?: "ok", legacyImported.isSuccess)
        assertEquals("Legado", legacyImported.getOrThrow().title)
        assertEquals(null, legacyImported.getOrThrow().sources.first().diagnostics)
    }
}
