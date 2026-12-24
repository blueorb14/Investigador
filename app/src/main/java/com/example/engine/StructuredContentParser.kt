package com.example.engine

import com.example.AppInfo
import com.example.model.ExtractedImage
import com.example.model.ExtractedLink
import com.example.model.ExtractionDiagnostics
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URI

data class ParsedStructureResult(
    val markdown: String,
    val diagnostics: ExtractionDiagnostics
)

/**
 * Recorre el DOM en su orden original de lectura preservando encabezados,
 * párrafos, listas (anidadas y numeradas), bloques de código con saltos de
 * línea e indentación, tablas estándar y tablas de sintaxis MediaWiki/cppreference,
 * citas, enlaces relevantes e imágenes con descripción.
 */
object StructuredContentParser {

    private const val MAX_LINKS = 25
    private const val MAX_IMAGES = 15

    fun parse(
        selection: SelectedContainerResult,
        baseUrl: String,
        metaDescription: String,
        requiresDynamicJsHint: Boolean
    ): ParsedStructureResult {
        val container = selection.container
        val output = StringBuilder()

        var headingsCount = 0
        var paragraphsCount = 0
        var listItemsCount = 0
        var codeBlocksCount = 0
        var tablesCount = 0
        var blockquotesCount = 0
        var unprocessedElementsCount = 0

        val warnings = mutableListOf<String>()
        val unprocessedNotes = mutableListOf<String>()
        val links = LinkedHashMap<String, ExtractedLink>()
        val images = LinkedHashMap<String, ExtractedImage>()

        var lastHeadingText: String? = null
        var contentSinceLastHeading = false

        fun registerContent() {
            contentSinceLastHeading = true
        }

        fun checkEmptyPreviousHeading() {
            val prev = lastHeadingText
            if (prev != null && !contentSinceLastHeading) {
                warnings.add("El apartado «$prev» apareció sin contenido extraíble.")
            }
        }

        fun collectLinks(el: Element) {
            if (links.size >= MAX_LINKS) return
            for (anchor in el.select("a[href]")) {
                if (links.size >= MAX_LINKS) break
                val rawHref = anchor.attr("href").trim()
                if (shouldSkipLink(rawHref)) continue
                val absUrl = anchor.absUrl("href").trim()
                    .ifEmpty { resolveRelativeUrl(baseUrl, rawHref) }
                if (!absUrl.startsWith("http://") && !absUrl.startsWith("https://")) continue
                val label = anchor.text().replace(Regex("\\s+"), " ").trim()
                if (label.length < 2) continue
                if (!links.containsKey(absUrl)) {
                    links[absUrl] = ExtractedLink(text = label.take(120), url = absUrl)
                }
            }
        }

        fun collectImage(img: Element, caption: String? = null) {
            val rawSrc = img.attr("src").trim()
            val absSrc = img.absUrl("src").trim()
                .ifEmpty { resolveRelativeUrl(baseUrl, rawSrc) }
            val alt = img.attr("alt").trim()
            val width = img.attr("width").toIntOrNull()
            val height = img.attr("height").toIntOrNull()
            if ((width != null && width <= 2) || (height != null && height <= 2)) return
            if (absSrc.isBlank() || absSrc.startsWith("data:")) return

            if (alt.isBlank() && caption.isNullOrBlank()) {
                unprocessedElementsCount++
                return
            }
            if (images.size < MAX_IMAGES && !images.containsKey(absSrc)) {
                images[absSrc] = ExtractedImage(
                    alt = alt.ifBlank { caption.orEmpty() }.take(180),
                    url = absSrc,
                    caption = caption?.take(200)?.takeIf { it.isNotBlank() }
                )
            }
        }

        fun appendCodeBlock(codeText: String, language: String) {
            val cleaned = codeText
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace('\u00A0', ' ')
                .trimEnd()
            if (cleaned.isBlank()) return
            checkEmptyPreviousHeading()
            output.append("\n```").append(language).append('\n')
            output.append(cleaned).append('\n')
            output.append("```\n\n")
            codeBlocksCount++
            registerContent()
        }

        fun appendMediaWikiSyntaxTable(table: Element) {
            val rows = table.select("tr")
            val entries = mutableListOf<String>()
            for (row in rows) {
                val codeCell = row.selectFirst("td.t-sdsc, td.t-dcl, td") ?: continue
                // Skip pure separator rows
                if (row.hasClass("t-sdsc-sep") || row.hasClass("t-dcl-sep")) continue
                val text = extractCodePreservingNewlines(codeCell)
                    .lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (text.isBlank()) continue
                val hNum = row.selectFirst("td.t-sdsc-h, td.t-dcl-h")?.text()?.trim().orEmpty()
                val mark = row.selectFirst("td.t-sdsc-nopad, td.t-dcl-pad")?.text()?.trim().orEmpty()
                val suffix = listOf(hNum, mark).filter { it.isNotBlank() }.joinToString(" ")
                entries.add(if (suffix.isNotBlank()) "$text   // $suffix" else text)
            }
            if (entries.isNotEmpty()) {
                val lang = detectCodeLanguage(table, entries.joinToString("\n"))
                appendCodeBlock(entries.joinToString("\n"), lang)
                tablesCount++
            }
        }

        fun appendStandardTable(table: Element) {
            val rows = table.select("tr")
            if (rows.isEmpty()) return
            val matrix = mutableListOf<List<String>>()
            for (row in rows) {
                val cells = row.children().filter {
                    it.tagName().equals("th", true) || it.tagName().equals("td", true)
                }
                if (cells.isEmpty()) continue
                val rowValues = cells.map { cell ->
                    cell.text().replace(Regex("\\s+"), " ").replace("|", "\\|").trim()
                }
                if (rowValues.any { it.isNotBlank() }) {
                    matrix.add(rowValues)
                }
            }
            if (matrix.isEmpty()) return
            val colCount = matrix.maxOf { it.size }.coerceAtMost(8)
            val normalized = matrix.map { r ->
                val padded = r.take(colCount).toMutableList()
                while (padded.size < colCount) padded.add("")
                padded
            }
            checkEmptyPreviousHeading()
            output.append('\n')
            val header = normalized.first()
            output.append("| ").append(header.joinToString(" | ")).append(" |\n")
            output.append("| ").append(List(colCount) { "---" }.joinToString(" | ")).append(" |\n")
            normalized.drop(1).forEach { r ->
                output.append("| ").append(r.joinToString(" | ")).append(" |\n")
            }
            output.append('\n')
            tablesCount++
            registerContent()
        }

        fun walkList(listEl: Element, depth: Int) {
            val ordered = listEl.tagName().equals("ol", true)
            var index = 1
            for (child in listEl.children()) {
                if (!child.tagName().equals("li", true)) continue
                val indent = "  ".repeat(depth)
                val nestedLists = child.children().filter {
                    it.tagName().equals("ul", true) || it.tagName().equals("ol", true)
                }
                val ownClone = child.clone()
                ownClone.select("ul, ol").remove()
                val text = formatInlineText(ownClone).trim()
                if (text.isNotBlank()) {
                    val marker = if (ordered) "${index++}." else "-"
                    output.append(indent).append(marker).append(' ').append(text).append('\n')
                    listItemsCount++
                    registerContent()
                }
                collectLinks(child)
                nestedLists.forEach { walkList(it, depth + 1) }
            }
            if (depth == 0) output.append('\n')
        }

        fun walkNode(node: Node) {
            if (output.length >= AppInfo.MAX_EXTRACTED_TEXT_CHARS) return
            if (node !is Element) return

            val tag = node.tagName().lowercase()

            // Skip known unprocessable embedded elements while counting them honestly
            if (tag in setOf("iframe", "canvas", "video", "audio", "object", "embed")) {
                unprocessedElementsCount++
                val note = "Elemento embebido <$tag> no procesable en extracción textual."
                if (note !in unprocessedNotes) unprocessedNotes.add(note)
                return
            }

            // Highlighted code containers (MediaWiki GeSHi, Pygments, cppreference examples, Pandoc)
            if (isCodeContainer(node)) {
                val codeText = extractCodePreservingNewlines(node)
                if (codeText.isNotBlank()) {
                    val lang = detectCodeLanguage(node, codeText)
                    appendCodeBlock(codeText, lang)
                }
                return
            }

            // cppreference / MediaWiki syntax declaration tables
            if (tag == "table" && (node.hasClass("t-sdsc-begin") || node.hasClass("t-dcl-begin"))) {
                appendMediaWikiSyntaxTable(node)
                return
            }

            // cppreference example wrapper keeps description + code + output cleanly
            if (tag == "div" && node.hasClass("t-example")) {
                val desc = node.children().firstOrNull { it.tagName() == "p" }
                if (desc != null) {
                    val pText = formatInlineText(desc).trim()
                    if (pText.isNotBlank()) {
                        output.append(pText).append("\n\n")
                        paragraphsCount++
                        registerContent()
                    }
                }
                val codeNode = node.selectFirst(".mw-geshi, .mw-highlight, pre")
                if (codeNode != null) {
                    val codeText = extractCodePreservingNewlines(codeNode)
                    appendCodeBlock(codeText, detectCodeLanguage(codeNode, codeText))
                }
                val outLabel = node.selectFirst(".t-example-code + p, p:contains(Output)")
                val outPre = node.selectFirst("pre.text, .mw-geshi.text, .t-example-output")
                if (outPre != null && outPre !== codeNode) {
                    output.append("**Salida:**\n")
                    appendCodeBlock(extractCodePreservingNewlines(outPre), "text")
                } else if (outLabel != null && outLabel !== desc) {
                    val oText = formatInlineText(outLabel).trim()
                    if (oText.isNotBlank()) {
                        output.append(oText).append("\n\n")
                        paragraphsCount++
                    }
                }
                return
            }

            when (tag) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val headingText = node.text()
                        .replace(Regex("\\s*\\[edit\\]\\s*$", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    if (headingText.isNotBlank()) {
                        val level = tag.removePrefix("h").toIntOrNull()?.coerceIn(2, 4) ?: 2
                        output.append('\n').append("#".repeat(level)).append(' ').append(headingText).append("\n\n")
                        headingsCount++
                        lastHeadingText = headingText
                        contentSinceLastHeading = false
                    }
                }
                "pre" -> {
                    val codeText = extractCodePreservingNewlines(node)
                    val lang = detectCodeLanguage(node, codeText)
                    appendCodeBlock(codeText, lang)
                }
                "table" -> {
                    // Check if it's a wrapper table containing nested syntax tables
                    val innerSyntax = node.selectFirst("table.t-sdsc-begin, table.t-dcl-begin")
                    if (innerSyntax != null) {
                        for (child in node.children()) walkNode(child)
                    } else {
                        appendStandardTable(node)
                    }
                }
                "p" -> {
                    val pText = formatInlineText(node).trim()
                    if (pText.isNotBlank()) {
                        collectLinks(node)
                        node.select("img").forEach { collectImage(it) }
                        output.append(pText).append("\n\n")
                        paragraphsCount++
                        registerContent()
                    }
                }
                "ul", "ol" -> walkList(node, 0)
                "dl" -> {
                    for (child in node.children()) {
                        when (child.tagName().lowercase()) {
                            "dt" -> {
                                val dt = formatInlineText(child).trim()
                                if (dt.isNotBlank()) {
                                    output.append("**").append(dt).append("**\n")
                                    registerContent()
                                }
                            }
                            "dd" -> {
                                val dd = formatInlineText(child).trim()
                                if (dd.isNotBlank()) {
                                    collectLinks(child)
                                    output.append(": ").append(dd).append("\n\n")
                                    paragraphsCount++
                                    registerContent()
                                }
                            }
                        }
                    }
                }
                "blockquote" -> {
                    val bqText = formatInlineText(node).trim()
                    if (bqText.isNotBlank()) {
                        collectLinks(node)
                        bqText.lines().forEach { line ->
                            output.append("> ").append(line.trim()).append('\n')
                        }
                        output.append('\n')
                        blockquotesCount++
                        registerContent()
                    }
                }
                "figure" -> {
                    val caption = node.selectFirst("figcaption")?.text()?.trim()
                    val img = node.selectFirst("img")
                    if (img != null) {
                        collectImage(img, caption)
                    }
                    if (!caption.isNullOrBlank()) {
                        output.append("*Figura:* ").append(caption).append("\n\n")
                        registerContent()
                    }
                }
                "img" -> collectImage(node)
                else -> {
                    for (child in node.childNodes()) {
                        walkNode(child)
                    }
                }
            }
        }

        // Prepend meta description if meaningful and not duplicated
        val bodyTextCheck = container.text()
        if (metaDescription.isNotBlank() &&
            !bodyTextCheck.contains(metaDescription.take(60), ignoreCase = true)
        ) {
            output.append(metaDescription.trim()).append("\n\n")
            paragraphsCount++
        }

        walkNode(container)

        // Check final heading if it had no content
        checkEmptyPreviousHeading()

        var finalMarkdown = output.toString()
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        // Fallback if container had readable text only in raw divs/spans
        if (finalMarkdown.isBlank()) {
            val fallbackText = container.text().replace(Regex("\\s+"), " ").trim()
            if (fallbackText.isNotBlank()) {
                finalMarkdown = fallbackText
                paragraphsCount = 1
                warnings.add("La estructura HTML no usaba etiquetas semánticas estándar; se conservó el texto plano disponible.")
            }
        }

        val wasTruncated = finalMarkdown.length > AppInfo.MAX_EXTRACTED_TEXT_CHARS
        if (wasTruncated) {
            finalMarkdown = finalMarkdown.take(AppInfo.MAX_EXTRACTED_TEXT_CHARS)
            warnings.add("El contenido superó el límite de ${AppInfo.MAX_EXTRACTED_TEXT_CHARS} caracteres y fue truncado para proteger la memoria del dispositivo.")
        }

        if (unprocessedElementsCount > 0) {
            unprocessedNotes.add("Se detectaron $unprocessedElementsCount elemento(s) multimedia o imágenes sin descripción que no pudieron convertirse a texto.")
        }

        if (selection.isMediaWiki && codeBlocksCount == 0 && tablesCount == 0) {
            warnings.add("Página MediaWiki sin tablas de sintaxis ni bloques de código detectados.")
        }

        val potentiallyIncomplete = wasTruncated ||
            requiresDynamicJsHint ||
            unprocessedElementsCount > 0 ||
            warnings.any { it.contains("sin contenido extraíble", ignoreCase = true) }

        val diagnostics = ExtractionDiagnostics(
            contentSourceKind = selection.contentSourceKind,
            selectedContainer = selection.selectorLabel,
            headingsCount = headingsCount,
            paragraphsCount = paragraphsCount,
            listItemsCount = listItemsCount,
            codeBlocksCount = codeBlocksCount,
            tablesCount = tablesCount,
            blockquotesCount = blockquotesCount,
            relevantLinksCount = links.size,
            imagesWithAltCount = images.size,
            discardedElementsCount = selection.discardedCount,
            unprocessedElementsCount = unprocessedElementsCount,
            extractedChars = finalMarkdown.length,
            potentiallyIncomplete = potentiallyIncomplete,
            requiresDynamicJs = requiresDynamicJsHint,
            warnings = warnings.distinct(),
            unprocessedNotes = unprocessedNotes.distinct(),
            discardedCategories = selection.discardedCategories,
            extractedLinks = links.values.toList(),
            extractedImages = images.values.toList()
        )

        return ParsedStructureResult(
            markdown = finalMarkdown,
            diagnostics = diagnostics
        )
    }

    private fun isCodeContainer(el: Element): Boolean {
        val tag = el.tagName().lowercase()
        if (tag == "div") {
            return el.hasClass("mw-geshi") ||
                el.hasClass("mw-highlight") ||
                el.hasClass("sourceCode") ||
                el.hasClass("highlight") ||
                el.hasClass("t-example-code")
        }
        return false
    }

    private fun extractCodePreservingNewlines(el: Element): String {
        val clone = el.clone()
        // MediaWiki GeSHi often uses <div class="de1"> per line or <br> tags
        val deLines = clone.select(".de1, .de2")
        if (deLines.isNotEmpty() && el.hasClass("mw-geshi")) {
            return deLines.joinToString("\n") { it.wholeText().trimEnd('\r', '\n') }
        }
        clone.select("br").after("\n")
        return clone.wholeText()
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim('\n')
    }

    private fun detectCodeLanguage(el: Element, content: String): String {
        val classHint = buildString {
            append(el.className()).append(' ')
            el.select("code, pre").forEach { append(it.className()).append(' ') }
        }.lowercase()

        return when {
            classHint.contains("cpp") || classHint.contains("c++") || classHint.contains("source-cpp") -> "cpp"
            classHint.contains("kotlin") -> "kotlin"
            classHint.contains("java") && !classHint.contains("javascript") -> "java"
            classHint.contains("python") || classHint.contains("py") -> "python"
            classHint.contains("javascript") || classHint.contains("js") -> "javascript"
            classHint.contains("typescript") || classHint.contains("ts") -> "typescript"
            classHint.contains("bash") || classHint.contains("shell") || classHint.contains("sh") -> "bash"
            classHint.contains("json") -> "json"
            classHint.contains("xml") || classHint.contains("html") -> "html"
            classHint.contains("sql") -> "sql"
            classHint.contains("c ") || classHint.endsWith(" c") -> "c"
            content.contains("#include") || content.contains("std::") -> "cpp"
            else -> ""
        }
    }

    private fun formatInlineText(el: Element): String {
        val sb = StringBuilder()
        fun visit(node: Node) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    when (node.tagName().lowercase()) {
                        "code", "tt", "kbd" -> {
                            val code = node.text().trim()
                            if (code.isNotEmpty()) sb.append('`').append(code).append('`')
                        }
                        "br" -> sb.append('\n')
                        "strong", "b" -> {
                            val inner = node.text().trim()
                            if (inner.isNotEmpty()) sb.append("**").append(inner).append("**")
                        }
                        else -> node.childNodes().forEach { visit(it) }
                    }
                }
            }
        }
        el.childNodes().forEach { visit(it) }
        return sb.toString()
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
    }

    private fun shouldSkipLink(href: String): Boolean {
        val lower = href.lowercase()
        return lower.isEmpty() ||
            lower.startsWith("#") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("mailto:") ||
            lower.contains("action=edit") ||
            lower.contains("action=history") ||
            lower.contains("special:userlogin") ||
            lower.contains("special:createaccount") ||
            lower.contains("special:search")
    }

    private fun resolveRelativeUrl(baseUrl: String, rawHref: String): String {
        return try {
            URI(baseUrl).resolve(rawHref).toString()
        } catch (_: Exception) {
            ""
        }
    }
}
