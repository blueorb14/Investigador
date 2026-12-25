package com.example

import com.example.engine.CodeLanguageDetector
import com.example.engine.UrlExtractionTestHelper
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import com.example.updater.VersionComparator
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * Suite específica de Research Hub 0.2.1.1 — Corrección de bloques de código.
 *
 * Verifica:
 * - Clasificación exacta de lenguajes sin falsos positivos por subcadena (`sh` en `brush`).
 * - Ausencia de asignación por defecto a `bash` y categoría neutral para fragmentos ambiguos.
 * - Recuperación íntegra de bloques `<pre>` dentro de `<dd>` y `<li>` sin aplanar ni duplicar.
 * - Regresión real contra el HTML completo de MDN `<img>` (237 776 bytes).
 */
class CodeBlockExtraction0211Test {

    private fun loadSnapshot(fileName: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream("regressions/$fileName")
        requireNotNull(stream) { "No se encontró regressions/$fileName" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun extractFences(markdown: String): List<Pair<String, String>> {
        val regex = Regex("```([a-zA-Z0-9#+-]*)\\n([\\s\\S]*?)\\n```")
        return regex.findAll(markdown).map { it.groupValues[1] to it.groupValues[2] }.toList()
    }

    @Test
    fun `version 0_2_1_1 compares newer than 0_2_1`() {
        assertTrue(VersionComparator.isNewer("0.2.1.1.0.2026", "0.2.1.0.0.2026"))
        assertEquals("0.2.1.1", VersionComparator.displayVersionLabel("0.2.1.1.0.2026"))
    }

    @Test
    fun `real MDN img snapshot recovers all 12 code blocks with zero bash misclassifications`() {
        val html = loadSnapshot("mdn_img.html")
        val url = "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/img"
        val result = UrlExtractionTestHelper.parseHtml(html, url)

        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)
        val fences = extractFences(result.extractedText)

        // Antes se perdían 3 bloques dentro de <dl><dd> (reportaba 9); ahora deben recuperarse los 12
        assertEquals("Se esperaban 12 bloques de código en MDN <img>", 12, diag.codeBlocksCount)
        assertEquals(12, fences.size)

        // CERO bloques deben clasificarse como bash (antes "brush:" contenía "sh")
        val bashCount = fences.count { it.first == "bash" }
        assertEquals("Ningún bloque de MDN <img> debe clasificarse como bash", 0, bashCount)

        // Clasificación exacta: 10 HTML y 2 CSS
        val htmlCount = fences.count { it.first == "html" }
        val cssCount = fences.count { it.first == "css" }
        assertEquals(10, htmlCount)
        assertEquals(2, cssCount)

        // Verificar los dos ejemplos señalados por el propietario
        val fitImgBlock = fences.firstOrNull { it.second.contains("grapefruit-slice.jpg") }
        assertTrue("El ejemplo <img> con grapefruit-slice.jpg debe existir", fitImgBlock != null)
        assertEquals("html", fitImgBlock!!.first)

        val fitCssBlock = fences.firstOrNull { it.second.contains(".fit-picture") && it.second.contains("width: 250px") }
        assertTrue("El ejemplo CSS .fit-picture debe existir", fitCssBlock != null)
        assertEquals("css", fitCssBlock!!.first)

        // Verificar que los 3 bloques antes aplanados dentro de <dd> ahora conservan su formato
        val mediaConditionCss = fences.firstOrNull { it.second.contains("(width <= 500px) 1000px") }
        assertTrue("El bloque CSS dentro de <dd> debe preservarse", mediaConditionCss != null)
        assertEquals("css", mediaConditionCss!!.first)
        assertTrue(fences.any { it.first == "html" && it.second.contains("attributionsrc=") })
        assertTrue(fences.any { it.first == "html" && it.second.contains("loading=\"lazy\"") })

        // Cero duplicaciones por bloques repetidos exactamente
        val uniqueBodies = fences.map { it.second.trim() }.toSet()
        assertEquals("No debe haber bloques de código duplicados", fences.size, uniqueBodies.size)

        // La auditoría debe registrar el origen explícito de clasificación
        val codeAudits = diag.auditEntries.filter { it.ruleId == "structure.code_block" }
        assertTrue(codeAudits.isNotEmpty())
        assertTrue(codeAudits.all { it.reason.contains("origen:") })

        println(
            "MDN_0211 codeBlocks=${diag.codeBlocksCount} html=$htmlCount css=$cssCount bash=$bashCount " +
                "headings=${diag.headingsCount} paragraphs=${diag.paragraphsCount} tables=${diag.tablesCount} " +
                "links=${diag.relevantLinksCount} omittedLinks=${diag.omittedLinksCount} " +
                "images=${diag.imagesWithAltCount} unprocessed=${diag.unprocessedElementsCount} " +
                "integrity=${diag.integrityState}"
        )
    }

    @Test
    fun `explicit language metadata supports all required languages accurately`() {
        val cases = listOf(
            """<pre class="brush: html"><code>&lt;img src="a.png"&gt;</code></pre>""" to "html",
            """<pre class="brush: css"><code>.btn { color: red; }</code></pre>""" to "css",
            """<pre class="language-javascript"><code>const x = 1;</code></pre>""" to "javascript",
            """<pre class="language-typescript"><code>const x: number = 1;</code></pre>""" to "typescript",
            """<pre class="language-bash"><code>echo "hola"</code></pre>""" to "bash",
            """<pre class="language-shell"><code>ls -la</code></pre>""" to "bash",
            """<pre class="language-python"><code>print("hola")</code></pre>""" to "python",
            """<pre class="language-java"><code>System.out.println("hi");</code></pre>""" to "java",
            """<pre class="language-kotlin"><code>println("hola")</code></pre>""" to "kotlin",
            """<pre class="language-json"><code>{"ok": true}</code></pre>""" to "json",
            """<pre class="language-xml"><code>&lt;root/&gt;</code></pre>""" to "xml",
            """<pre class="language-sql"><code>SELECT id FROM users;</code></pre>""" to "sql",
            """<pre data-language="cpp"><code>std::cout &lt;&lt; 1;</code></pre>""" to "cpp",
            """<pre data-lang="rust"><code>fn main() {}</code></pre>""" to "rust",
            """<div class="code-example"><div class="example-header"><span class="language-name">css</span></div><pre><code>a { margin: 0; }</code></pre></div>""" to "css"
        )

        for ((snippet, expectedLang) in cases) {
            val doc = Jsoup.parse(snippet)
            val pre = doc.selectFirst("pre")!!
            val detected = CodeLanguageDetector.detect(pre, pre.wholeText())
            assertEquals("Falló en snippet: $snippet", expectedLang, detected.language)
        }
    }

    @Test
    fun `ambiguous snippets and tricky class names never default to bash or false positives`() {
        val trickyCases = listOf(
            """<pre class="copy-btn highlight fonts-example adjust-size c"><code>alpha = beta + gamma</code></pre>""",
            """<pre class="brush: unknownlang"><code>foo bar baz</code></pre>""",
            """<pre><code>valor_configurado = 42</code></pre>""",
            """<pre class="plaintext"><code>línea uno\nlínea dos</code></pre>"""
        )

        for (snippet in trickyCases) {
            val doc = Jsoup.parse(snippet)
            val pre = doc.selectFirst("pre")!!
            val detected = CodeLanguageDetector.detect(pre, pre.wholeText())
            assertEquals("Se esperaba lenguaje neutral en: $snippet", "", detected.language)
            assertEquals("Código", CodeLanguageDetector.displayLabel(detected.language))
        }
    }

    @Test
    fun `content heuristics detect unambiguous languages without inventing bash`() {
        val emptyPre = Jsoup.parse("<pre><code></code></pre>").selectFirst("pre")!!

        assertEquals("html", CodeLanguageDetector.detect(emptyPre, "<img src=\"foto.jpg\" alt=\"Foto\" />").language)
        assertEquals("css", CodeLanguageDetector.detect(emptyPre, ".fit-picture {\n  width: 250px;\n}").language)
        assertEquals("xml", CodeLanguageDetector.detect(emptyPre, "<?xml version=\"1.0\"?><root/>").language)
        assertEquals("json", CodeLanguageDetector.detect(emptyPre, "{\n  \"nombre\": \"Research Hub\"\n}").language)
        assertEquals("sql", CodeLanguageDetector.detect(emptyPre, "SELECT title FROM researches WHERE status = 'COMPLETED';").language)
        assertEquals("python", CodeLanguageDetector.detect(emptyPre, "def suma(a, b):\n    return a + b").language)
        assertEquals("kotlin", CodeLanguageDetector.detect(emptyPre, "suspend fun cargar(): Int {\n    return 1\n}").language)
        assertEquals("java", CodeLanguageDetector.detect(emptyPre, "public class Demo {\n    public static void main(String[] args) {}\n}").language)
        assertEquals("cpp", CodeLanguageDetector.detect(emptyPre, "#include <iostream>\nint main() { std::cout << 1; }").language)
        assertEquals("bash", CodeLanguageDetector.detect(emptyPre, "#!/bin/bash\necho ok").language)
        // Comando o pseudocódigo sin evidencia suficiente → neutral
        assertEquals("", CodeLanguageDetector.detect(emptyPre, "step 1 -> step 2 -> step 3").language)
    }

    @Test
    fun `code blocks inside li and nested dd preserve indentation and avoid duplication`() {
        val html = """
            <html>
            <body>
              <article>
                <h1>Ejemplos en listas y definiciones</h1>
                <ul>
                  <li>Primer paso con ejemplo:
                    <div class="code-example">
                      <div class="example-header"><span class="language-name">html</span></div>
                      <pre class="brush: html"><code>&lt;img
  src="demo.png"
  alt="Demo"
/&gt;</code></pre>
                    </div>
                  </li>
                  <li>Segundo paso simple.</li>
                </ul>
                <dl>
                  <dt>sizes</dt>
                  <dd>
                    <p>Define el tamaño según el viewport:</p>
                    <div class="code-example">
                      <div class="example-header"><span class="language-name">css</span></div>
                      <pre class="brush: css"><code>.hero {
  max-width: 100%;
}</code></pre>
                    </div>
                  </dd>
                </dl>
              </article>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://example.org/nested-code")
        val diag = requireNotNull(result.diagnostics)
        val fences = extractFences(result.extractedText)

        assertEquals(2, diag.codeBlocksCount)
        assertEquals(2, fences.size)
        assertEquals("html", fences[0].first)
        assertTrue(fences[0].second.contains("  src=\"demo.png\"\n  alt=\"Demo\""))
        assertEquals("css", fences[1].first)
        assertTrue(fences[1].second.contains("  max-width: 100%;"))
        assertFalse(result.extractedText.contains("\nhtml\n\n```html"))
        assertFalse(result.extractedText.contains("\ncss\n\n```css"))
    }

    @Test
    fun `markdown export and rhub roundtrip preserve typed and neutral code blocks`() {
        val html = """
            <html>
            <body>
              <article>
                <h1>Bloques variados</h1>
                <pre class="brush: html"><code>&lt;p&gt;Hola&lt;/p&gt;</code></pre>
                <pre><code>ambiguous_token = 123</code></pre>
              </article>
            </body>
            </html>
        """.trimIndent()

        val parsed = UrlExtractionTestHelper.parseHtml(html, "https://example.org/code")
        val src = ResearchSource(
            id = "s-code",
            researchId = "r-code",
            inputType = SourceInputType.URL,
            originalUrl = "https://example.org/code",
            finalUrl = "https://example.org/code",
            title = parsed.title,
            consultedAt = 1_700_000_000_000L,
            httpStatusCode = 200,
            extractedContent = parsed.extractedText,
            extractionStatus = parsed.status,
            verificationStatus = VerificationStatus.EXTRACTED_ONLY,
            diagnostics = parsed.diagnostics
        )
        val record = ResearchRecord(
            id = "r-code",
            title = "Bloques variados",
            queryDescription = "Prueba 0.2.1.1",
            expectedResults = "Conservar clasificación neutral y HTML",
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
            status = ResearchStatus.COMPLETED,
            progressPercent = 100,
            development = parsed.extractedText,
            sources = listOf(src)
        )
        val md = DocumentFormatter.toMarkdown(record)
        assertTrue(md.contains("```html\n<p>Hola</p>\n```"))
        assertTrue(md.contains("```\nambiguous_token = 123\n```"))
        assertFalse(md.contains("```bash"))

        val manager = RhubFormatManager()
        val exported = manager.exportToBytes(record)
        val imported = manager.importFromStream(ByteArrayInputStream(exported), "code0211.rhub").getOrThrow()
        assertEquals(parsed.extractedText, imported.development)
        assertEquals(2, imported.sources.first().diagnostics?.codeBlocksCount)
    }
}
