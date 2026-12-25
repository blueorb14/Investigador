package com.example

import com.example.engine.CodeLanguageDetector
import com.example.engine.UrlExtractionTestHelper
import com.example.model.SourceExtractionStatus
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeAndRegression0214Test {

    @Test
    fun `detects all required languages accurately including cpp standards c vs cpp powershell and neutral fallback`() {
        val cases = listOf(
            """<pre><code class="language-c++17">auto x = 1;</code></pre>""" to "cpp",
            """<pre><code class="language-cxx">int f();</code></pre>""" to "cpp",
            """<pre><code class="language-c++">int g();</code></pre>""" to "cpp",
            """<pre><code class="language-c11">int h(void);</code></pre>""" to "c",
            """<pre><code>#include &lt;stdio.h&gt;
int main(void) { printf("hi\n"); }</code></pre>""" to "c",
            """<pre><code>#include &lt;iostream&gt;
int main() { std::cout &lt;&lt; "hi"; }</code></pre>""" to "cpp",
            """<pre><code class="language-java">public class Demo {}</code></pre>""" to "java",
            """<pre><code class="language-kotlin">suspend fun load() {}</code></pre>""" to "kotlin",
            """<pre><code class="language-python">def greet():\n    return 1</code></pre>""" to "python",
            """<pre><code class="language-js">const x = () => 1;</code></pre>""" to "javascript",
            """<pre><code class="language-ts">const x: number = 1;</code></pre>""" to "typescript",
            """<pre><code class="language-html">&lt;div class="a"&gt;ok&lt;/div&gt;</code></pre>""" to "html",
            """<pre><code class="language-css">.btn { color: red; }</code></pre>""" to "css",
            """<pre><code class="language-xml">&lt;?xml version="1.0"?&gt;&lt;root/&gt;</code></pre>""" to "xml",
            """<pre><code class="language-json">{"ok": true}</code></pre>""" to "json",
            """<pre><code class="language-bash">ls -la /tmp</code></pre>""" to "bash",
            """<pre><code class="language-pwsh">Get-ChildItem -Path .</code></pre>""" to "powershell",
            """<pre><code>Get-ChildItem ${'$'}env:HOME</code></pre>""" to "powershell",
            """<pre><code>while (cond) stmt;</code></pre>""" to ""
        )

        cases.forEachIndexed { idx, (snippet, expected) ->
            val doc = Jsoup.parse(snippet)
            val pre = doc.selectFirst("pre")!!
            val detected = CodeLanguageDetector.detect(pre, pre.wholeText())
            assertEquals("Caso #$idx falló para $snippet", expected, detected.language)
        }

        // Alias y etiquetas visibles
        assertEquals("C++", CodeLanguageDetector.displayLabel("cpp"))
        assertEquals("PowerShell", CodeLanguageDetector.displayLabel("pwsh"))
        assertEquals("Código", CodeLanguageDetector.displayLabel(""))
        assertEquals("cpp", CodeLanguageDetector.inferPageLanguageHint("https://en.cppreference.com/w/cpp/language/while"))
        assertEquals("c", CodeLanguageDetector.inferPageLanguageHint("https://en.cppreference.com/w/c/language/while"))
        assertEquals(null, CodeLanguageDetector.inferPageLanguageHint("https://example.org/docs/general"))
    }

    @Test
    fun `cppreference fixture classifies syntax table via page context keeps multi-block examples indentation and audit source`() {
        // Fixture realista MediaWiki/cppreference (la URL real devuelve HTTP 403 desde este contenedor)
        val html = """
            <!doctype html>
            <html>
            <head><title>while loop - cppreference.com</title><meta name="generator" content="MediaWiki 1.39"/></head>
            <body class="mediawiki">
              <div id="content">
                <div id="mw-content-text">
                  <div class="mw-parser-output">
                    <h1>while loop</h1>
                    <h2>Syntax</h2>
                    <table class="t-sdsc-begin">
                      <tr class="t-sdsc">
                        <td class="t-sdsc"><code>attr(optional) while ( condition ) statement</code></td>
                        <td class="t-sdsc-h">(1)</td>
                      </tr>
                    </table>
                    <h2>Example</h2>
                    <div class="t-example">
                      <p>Dos variantes en el mismo ejemplo:</p>
                      <div class="mw-geshi cpp source-cpp">
                        <div class="de1">#include &lt;iostream&gt;</div>
                        <div class="de1">int main() {</div>
                        <div class="de1">    int i = 0;</div>
                        <div class="de1">    while (i &lt; 3 &amp;&amp; true) {</div>
                        <div class="de1">        std::cout &lt;&lt; i &lt;&lt; "\n";</div>
                        <div class="de1">        ++i;</div>
                        <div class="de1">    }</div>
                        <div class="de1">}</div>
                      </div>
                      <div class="mw-geshi cpp source-cpp">
                        <div class="de1">// Variante alternativa</div>
                        <div class="de1">int count = 3;</div>
                        <div class="de1">while (count-- &gt; 0) {}</div>
                      </div>
                      <pre class="text">0
1
2</pre>
                    </div>
                  </div>
                </div>
              </div>
            </body>
            </html>
        """.trimIndent()

        val result = UrlExtractionTestHelper.parseHtml(html, "https://en.cppreference.com/w/cpp/language/while")
        assertEquals(SourceExtractionStatus.EXTRACTED, result.status)
        val diag = requireNotNull(result.diagnostics)

        // 1 tabla sintaxis + 2 implementaciones en t-example + 1 salida = 4 bloques de código
        assertEquals(4, diag.codeBlocksCount)

        // Tabla de sintaxis clasificada como cpp gracias a page:context (no como CÓDIGO)
        assertTrue(diag.auditEntries.any { it.ruleId == "structure.code_block" && it.reason.contains("page:context") && it.reason.contains("C++") })

        // Ambos bloques de ejemplo conservados, separados, con indentación y caracteres especiales intactos
        val text = result.extractedText
        assertTrue(text.contains("```cpp\nattr(optional) while ( condition ) statement   // (1)"))
        assertTrue(text.contains("    while (i < 3 && true) {"))
        assertTrue(text.contains("        std::cout << i << \"\\n\";"))
        assertTrue(text.contains("// Variante alternativa\nint count = 3;\nwhile (count-- > 0) {}"))
        assertTrue(text.contains("**Salida:**\n\n```\n0\n1\n2\n```"))
        assertFalse(text.contains("```bash"))
    }

    @Test
    fun `full regression matrix across all 4 real captured snapshots`() {
        fun loadFixture(path: String): String {
            val stream = javaClass.classLoader?.getResourceAsStream(path)
                ?: throw AssertionError("Falta snapshot real: $path")
            return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

        // 1. MDN <img>: 12 bloques de código (html/css, 0 bash) + 2 tablas (incl. figure)
        val mdn = UrlExtractionTestHelper.parseHtml(
            loadFixture("regressions/mdn_img.html"),
            "https://developer.mozilla.org/en-US/docs/Web/HTML/Reference/Elements/img"
        )
        val mdnDiag = requireNotNull(mdn.diagnostics)
        assertEquals(12, mdnDiag.codeBlocksCount)
        assertEquals(2, mdnDiag.tablesCount)
        assertEquals(2, mdnDiag.extractedTables.size)
        assertFalse(mdn.extractedText.contains("```bash"))

        // 2. OWASP PQC: 5/5 tablas estructuradas con cabecera
        val owasp = UrlExtractionTestHelper.parseHtml(
            loadFixture("regressions/owasp_pqc.html"),
            "https://cheatsheetseries.owasp.org/cheatsheets/Post_Quantum_Cryptography_Cheat_Sheet.html"
        )
        val owaspDiag = requireNotNull(owasp.diagnostics)
        assertEquals(5, owaspDiag.tablesCount)
        assertEquals(5, owaspDiag.extractedTables.size)

        // 3. NIST PQC: 3/3 PNG FIPS reales con dimensiones y tokens inline
        val nist = UrlExtractionTestHelper.parseHtml(
            loadFixture("regressions/nist_pqc.html"),
            "https://csrc.nist.gov/projects/post-quantum-cryptography"
        )
        val nistDiag = requireNotNull(nist.diagnostics)
        assertEquals(3, nistDiag.extractedImages.size)
        assertEquals(3, nistDiag.imagesWithAltCount)

        // 4. RWTH Aachen: referencias internas preservadas y extraído no vacío
        val rwth = UrlExtractionTestHelper.parseHtml(
            loadFixture("regressions/rwth_intro.html"),
            "https://qis.rwth-aachen.de/teaching/25ws/postquantum-crypto/script/content/CH1_Introduction/introduction.html"
        )
        val rwthDiag = requireNotNull(rwth.diagnostics)
        assertTrue(rwthDiag.headingsCount >= 1)
        assertTrue(rwthDiag.paragraphsCount >= 10)
        assertTrue(rwthDiag.referenceLinksCount >= 1)
    }
}
