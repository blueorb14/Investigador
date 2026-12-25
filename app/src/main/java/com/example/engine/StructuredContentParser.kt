package com.example.engine

import com.example.AppInfo
import com.example.model.AuditDecision
import com.example.model.ElementAuditEntry
import com.example.model.ExtractedImage
import com.example.model.ExtractedLink
import com.example.model.ExtractionDiagnostics
import com.example.model.LinkKind
import com.example.model.TruncationInfo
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
 * párrafos, listas (anidadas y numeradas), bloques de código, tablas,
 * citas, enlaces/referencias e imágenes, registrando auditoría estructural por elemento.
 *
 * Alcance 0.2.1 (solo auditoría estructural, sin clasificación semántica de relevancia de 0.2.2):
 * - Comprueba secciones vacías también al cambiar de encabezado.
 * - Limpia marcadores decorativos de anclaje (`[edit]`, `¶`) en encabezados.
 * - Recolecta enlaces en `p`, `li`, `dd`, `blockquote`, `div` bibliográficos, `td`, `th`, `figcaption`.
 * - Conserva citas internas (`#ref-*`, `#cite*`, `#bib*`, `#fn*`, `#note*`) y vincula su destino cuando existe.
 * - Recolecta y audita imágenes sin pérdida silenciosa (incluyendo imágenes sin `alt` como `UNPROCESSABLE`).
 * - Registra explícitamente cualquier truncamiento (`MAX_LINKS`, `MAX_IMAGES`, `MAX_EXTRACTED_TEXT_CHARS`, `MAX_DOWNLOAD_BYTES`).
 */
object StructuredContentParser {

    const val MAX_LINKS = 25
    const val MAX_IMAGES = 15

    fun parse(
        selection: SelectedContainerResult,
        baseUrl: String,
        metaDescription: String,
        requiresDynamicJsHint: Boolean,
        rawBodyBytes: Int? = null,
        downloadTruncated: Boolean = false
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
        var discardedLinksCount = 0
        var omittedLinksCount = 0
        var omittedImagesCount = 0
        var omittedAuditEntriesCount = selection.omittedAuditCount

        val warnings = mutableListOf<String>()
        val unprocessedNotes = mutableListOf<String>()
        val truncations = mutableListOf<TruncationInfo>()
        val links = LinkedHashMap<String, ExtractedLink>()
        val images = LinkedHashMap<String, ExtractedImage>()
        val seenImageUrls = HashSet<String>()
        val auditEntries = mutableListOf<ElementAuditEntry>().apply {
            addAll(selection.auditEntries)
        }

        val maxAudit = ExtractionDiagnostics.MAX_AUDIT_ENTRIES

        fun recordAudit(entry: ElementAuditEntry) {
            if (auditEntries.size < maxAudit) {
                auditEntries.add(entry)
            } else {
                omittedAuditEntriesCount++
            }
        }

        var currentSection = "Inicio del documento"
        var lastHeadingText: String? = null
        var lastHeadingSelector: String? = null
        var contentSinceLastHeading = false

        fun registerContent() {
            contentSinceLastHeading = true
        }

        fun checkEmptyPreviousHeading() {
            val prev = lastHeadingText
            if (prev != null && !contentSinceLastHeading) {
                warnings.add("El apartado «$prev» apareció sin contenido extraíble.")
                recordAudit(
                    ElementAuditEntry(
                        elementType = "section",
                        sectionPath = prev,
                        domSelector = lastHeadingSelector,
                        decision = AuditDecision.KEPT,
                        reason = "Encabezado conservado sin contenido extraíble antes del siguiente apartado o final.",
                        ruleId = "structure.empty_section",
                        integrityStatus = "SECCION_VACIA",
                        preview = prev.take(80)
                    )
                )
            }
        }

        fun classifyLink(rawHref: String, absUrl: String): LinkKind {
            val lower = rawHref.lowercase().trim()
            if (lower.isEmpty() || lower.startsWith("javascript:") || lower.startsWith("mailto:") || lower == "#") {
                return LinkKind.NAVIGATION
            }
            if (lower.contains("action=edit") ||
                lower.contains("action=history") ||
                lower.contains("special:userlogin") ||
                lower.contains("special:createaccount") ||
                lower.contains("special:search")
            ) {
                return LinkKind.NAVIGATION
            }
            if (lower.startsWith("#")) {
                val frag = lower.removePrefix("#")
                return when {
                    isReferenceFragment(frag) -> LinkKind.INTERNAL_REFERENCE
                    isNavigationFragment(frag) -> LinkKind.NAVIGATION
                    else -> LinkKind.INTERNAL_SECTION
                }
            }
            if (!absUrl.startsWith("http://") && !absUrl.startsWith("https://")) {
                return LinkKind.NAVIGATION
            }
            return LinkKind.EXTERNAL
        }

        fun resolveTargetPreview(fragmentId: String): String? {
            if (fragmentId.isBlank()) return null
            val target = container.getElementById(fragmentId) ?: container.ownerDocument()?.getElementById(fragmentId)
            return target?.text()?.replace(Regex("\\s+"), " ")?.trim()?.take(140)?.takeIf { it.isNotBlank() }
        }

        fun collectLinks(el: Element, scopeRule: String = "links.inline") {
            for (anchor in el.select("a[href]")) {
                val rawHref = anchor.attr("href").trim()
                val labelRaw = anchor.text().replace(Regex("\\s+"), " ").trim()
                // Anclas decorativas de encabezado ("¶", "#") no son enlaces útiles
                if (anchor.hasClass("headerlink") || labelRaw == "¶" || labelRaw == "#") {
                    discardedLinksCount++
                    continue
                }

                val absUrl = if (rawHref.startsWith("#")) {
                    rawHref
                } else {
                    anchor.absUrl("href").trim().ifEmpty { resolveRelativeUrl(baseUrl, rawHref) }
                }
                val kind = classifyLink(rawHref, absUrl)
                if (kind == LinkKind.NAVIGATION) {
                    discardedLinksCount++
                    recordAudit(
                        ElementAuditEntry(
                            elementType = "a",
                            sectionPath = currentSection,
                            domSelector = describeElement(anchor),
                            decision = AuditDecision.DISCARDED,
                            reason = "Enlace de navegación, edición o esquema no documental.",
                            ruleId = "links.skip_navigation",
                            integrityStatus = "OK",
                            preview = (labelRaw.ifBlank { rawHref }).take(80)
                        )
                    )
                    continue
                }

                if (kind == LinkKind.INTERNAL_SECTION) {
                    // Anclas internas a secciones (como ToC inline) no se duplican en referencias salvo que falte etiqueta
                    discardedLinksCount++
                    continue
                }

                val label = labelRaw.ifBlank {
                    if (kind == LinkKind.INTERNAL_REFERENCE) rawHref else absUrl
                }.take(120)
                if (kind != LinkKind.INTERNAL_REFERENCE && label.length < 2) continue
                if (label.isBlank()) continue

                val key = if (kind == LinkKind.INTERNAL_REFERENCE) "ref:${rawHref.lowercase()}" else absUrl
                if (links.containsKey(key)) continue

                if (links.size >= MAX_LINKS) {
                    omittedLinksCount++
                    continue
                }

                val targetId = if (kind == LinkKind.INTERNAL_REFERENCE) rawHref.removePrefix("#") else null
                val targetText = targetId?.let { resolveTargetPreview(it) }
                links[key] = ExtractedLink(
                    text = label,
                    url = absUrl,
                    kind = kind,
                    sectionPath = currentSection,
                    citationTargetId = targetId,
                    resolvedTargetText = targetText
                )
                recordAudit(
                    ElementAuditEntry(
                        elementType = "a",
                        sectionPath = currentSection,
                        domSelector = describeElement(anchor),
                        decision = AuditDecision.KEPT,
                        reason = if (kind == LinkKind.INTERNAL_REFERENCE) {
                            "Cita o referencia interna conservada${if (targetText != null) " y vinculada a su destino" else ""}."
                        } else {
                            "Enlace externo conservado desde $scopeRule."
                        },
                        ruleId = if (kind == LinkKind.INTERNAL_REFERENCE) "links.keep_reference" else scopeRule,
                        integrityStatus = if (kind == LinkKind.INTERNAL_REFERENCE && targetText == null) "DESTINO_NO_ENCONTRADO" else "OK",
                        preview = label.take(80)
                    )
                )
            }
        }

        fun collectImage(img: Element, caption: String? = null) {
            val rawSrc = img.attr("src").trim()
                .ifEmpty { img.attr("data-src").trim() }
            val absSrc = img.absUrl("src").trim()
                .ifEmpty { if (rawSrc.isNotEmpty()) resolveRelativeUrl(baseUrl, rawSrc) else "" }
            val alt = img.attr("alt").trim()
            val width = img.attr("width").toIntOrNull()
            val height = img.attr("height").toIntOrNull()
            if ((width != null && width <= 2) || (height != null && height <= 2)) {
                recordAudit(
                    ElementAuditEntry(
                        elementType = "img",
                        sectionPath = currentSection,
                        domSelector = describeElement(img),
                        decision = AuditDecision.DISCARDED,
                        reason = "Imagen de seguimiento o separador diminuto (<= 2 px).",
                        ruleId = "images.tracking_pixel",
                        integrityStatus = "OK",
                        preview = rawSrc.take(80)
                    )
                )
                return
            }
            if (absSrc.isBlank() || absSrc.startsWith("data:")) {
                unprocessedElementsCount++
                recordAudit(
                    ElementAuditEntry(
                        elementType = "img",
                        sectionPath = currentSection,
                        domSelector = describeElement(img),
                        decision = AuditDecision.UNPROCESSABLE,
                        reason = "Imagen sin URL recuperable o embebida en URI data:.",
                        ruleId = "images.invalid_src",
                        integrityStatus = "NO_RECUPERABLE",
                        preview = alt.ifBlank { rawSrc.take(60) }
                    )
                )
                return
            }

            if (!seenImageUrls.add(absSrc)) return

            if (alt.isBlank() && caption.isNullOrBlank()) {
                unprocessedElementsCount++
                recordAudit(
                    ElementAuditEntry(
                        elementType = "img",
                        sectionPath = currentSection,
                        domSelector = describeElement(img),
                        decision = AuditDecision.UNPROCESSABLE,
                        reason = "Imagen sin atributo alt ni pie de figura; URL registrada para auditoría.",
                        ruleId = "images.missing_alt",
                        integrityStatus = "SIN_DESCRIPCION",
                        preview = absSrc.take(100)
                    )
                )
                return
            }

            if (images.size >= MAX_IMAGES) {
                omittedImagesCount++
                return
            }

            images[absSrc] = ExtractedImage(
                alt = alt.ifBlank { caption.orEmpty() }.take(180),
                url = absSrc,
                caption = caption?.take(200)?.takeIf { it.isNotBlank() },
                sectionPath = currentSection,
                hasAltText = alt.isNotBlank()
            )
            recordAudit(
                ElementAuditEntry(
                    elementType = "img",
                    sectionPath = currentSection,
                    domSelector = describeElement(img),
                    decision = AuditDecision.KEPT,
                    reason = "Metadatos de imagen conservados (descarga local pendiente de etapa 0.2.3.5).",
                    ruleId = "images.keep_metadata",
                    integrityStatus = "SOLO_URL",
                    preview = alt.ifBlank { caption.orEmpty() }.take(80)
                )
            )
        }

        fun appendCodeBlock(
            codeText: String,
            detected: DetectedCodeLanguage,
            sourceEl: Element? = null
        ) {
            val cleaned = codeText
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace('\u00A0', ' ')
                .trimEnd()
            if (cleaned.isBlank()) return
            val fenceLang = detected.language
            output.append("\n```").append(fenceLang).append('\n')
            output.append(cleaned).append('\n')
            output.append("```\n\n")
            codeBlocksCount++
            registerContent()
            val langLabel = CodeLanguageDetector.displayLabel(fenceLang)
            recordAudit(
                ElementAuditEntry(
                    elementType = "code",
                    sectionPath = currentSection,
                    domSelector = sourceEl?.let(::describeElement),
                    decision = AuditDecision.KEPT,
                    reason = "Bloque de código conservado con indentación y saltos de línea (lenguaje: $langLabel, origen: ${detected.source}).",
                    ruleId = "structure.code_block",
                    integrityStatus = "OK",
                    preview = cleaned.lineSequence().firstOrNull()?.take(80)
                )
            )
        }

        fun appendMediaWikiSyntaxTable(table: Element) {
            val rows = table.select("tr")
            val entries = mutableListOf<String>()
            for (row in rows) {
                if (row.hasClass("t-sdsc-sep") || row.hasClass("t-dcl-sep")) continue
                val codeCell = row.selectFirst("td.t-sdsc, td.t-dcl, td") ?: continue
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
                val joined = entries.joinToString("\n")
                val detected = CodeLanguageDetector.detect(table, joined)
                appendCodeBlock(joined, detected, table)
                collectLinks(table, "links.syntax_table")
                tablesCount++
            } else {
                recordAudit(
                    ElementAuditEntry(
                        elementType = "table",
                        sectionPath = currentSection,
                        domSelector = describeElement(table),
                        decision = AuditDecision.UNPROCESSABLE,
                        reason = "Tabla de sintaxis MediaWiki detectada sin celdas extraíbles.",
                        ruleId = "structure.empty_mw_syntax_table",
                        integrityStatus = "SECCION_VACIA",
                        preview = table.text().take(80)
                    )
                )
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
            collectLinks(table, "links.table_cell")
            table.select("img").forEach { collectImage(it) }

            val colCount = matrix.maxOf { it.size }.coerceAtMost(8)
            val hadColumnCap = matrix.any { it.size > 8 }
            val normalized = matrix.map { r ->
                val padded = r.take(colCount).toMutableList()
                while (padded.size < colCount) padded.add("")
                padded
            }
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
            if (hadColumnCap) {
                warnings.add("Una tabla en «$currentSection» superaba 8 columnas y se recortó para Markdown.")
            }
            recordAudit(
                ElementAuditEntry(
                    elementType = "table",
                    sectionPath = currentSection,
                    domSelector = describeElement(table),
                    decision = AuditDecision.KEPT,
                    reason = "Tabla HTML convertida a Markdown (${normalized.size} filas x $colCount columnas).",
                    ruleId = "structure.table_standard",
                    integrityStatus = if (hadColumnCap) "PARCIAL" else "OK",
                    preview = header.joinToString(" | ").take(80)
                )
            )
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
                val hasBlockCode = child.selectFirst("pre, .code-example, .mw-geshi, .mw-highlight, .sourceCode, .highlight, .t-example-code") != null
                val ownClone = child.clone()
                ownClone.select("ul, ol").remove()
                if (hasBlockCode) {
                    ownClone.select("pre, .code-example, .mw-geshi, .mw-highlight, .sourceCode, .highlight, .t-example-code, .example-header").remove()
                }
                val text = formatInlineText(ownClone).trim()
                if (text.isNotBlank()) {
                    val marker = if (ordered) "${index++}." else "-"
                    output.append(indent).append(marker).append(' ').append(text).append('\n')
                    listItemsCount++
                    registerContent()
                }
                collectLinks(child, "links.list_item")
                child.select("> img, > a > img").forEach { collectImage(it) }
                if (hasBlockCode) {
                    // Preservar bloques de código anidados dentro de <li> sin aplanarlos como texto normal
                    for (sub in child.children()) {
                        val subTag = sub.tagName().lowercase()
                        if (subTag == "ul" || subTag == "ol") continue
                        if (subTag == "pre" || isCodeContainer(sub) || sub.hasClass("code-example")) {
                            val codeEl = if (sub.hasClass("code-example")) sub.selectFirst("pre") ?: sub else sub
                            val codeText = extractCodePreservingNewlines(codeEl)
                            if (codeText.isNotBlank()) {
                                appendCodeBlock(codeText, CodeLanguageDetector.detect(codeEl, codeText), codeEl)
                            }
                        } else if (sub.selectFirst("pre, .code-example, .mw-geshi, .mw-highlight, .sourceCode, .highlight, .t-example-code") != null) {
                            sub.select("pre").forEach { preEl ->
                                val codeText = extractCodePreservingNewlines(preEl)
                                if (codeText.isNotBlank()) {
                                    appendCodeBlock(codeText, CodeLanguageDetector.detect(preEl, codeText), preEl)
                                }
                            }
                        }
                    }
                }
                nestedLists.forEach { walkList(it, depth + 1) }
            }
            if (depth == 0) output.append('\n')
        }

        fun walkNode(node: Node) {
            if (output.length >= AppInfo.MAX_EXTRACTED_TEXT_CHARS) return
            if (node !is Element) return

            val tag = node.tagName().lowercase()

            if (tag in setOf("iframe", "canvas", "video", "audio", "object", "embed")) {
                unprocessedElementsCount++
                val note = "Elemento embebido <$tag> no procesable en extracción textual."
                if (note !in unprocessedNotes) unprocessedNotes.add(note)
                recordAudit(
                    ElementAuditEntry(
                        elementType = tag,
                        sectionPath = currentSection,
                        domSelector = describeElement(node),
                        decision = AuditDecision.UNPROCESSABLE,
                        reason = note,
                        ruleId = "structure.embedded_media",
                        integrityStatus = "NO_PROCESABLE",
                        preview = node.attr("src").take(80).ifBlank { "<$tag>" }
                    )
                )
                return
            }

            // Omitir cabecera visual de lenguaje en contenedores `.code-example` (ya leída por CodeLanguageDetector)
            if (node.hasClass("example-header") && node.parent()?.hasClass("code-example") == true) {
                return
            }

            if (isCodeContainer(node)) {
                val codeText = extractCodePreservingNewlines(node)
                if (codeText.isNotBlank()) {
                    val detected = CodeLanguageDetector.detect(node, codeText)
                    appendCodeBlock(codeText, detected, node)
                }
                return
            }

            if (tag == "table" && (node.hasClass("t-sdsc-begin") || node.hasClass("t-dcl-begin"))) {
                appendMediaWikiSyntaxTable(node)
                return
            }

            if (tag == "div" && node.hasClass("t-example")) {
                val desc = node.children().firstOrNull { it.tagName() == "p" }
                if (desc != null) {
                    val pText = formatInlineText(desc).trim()
                    if (pText.isNotBlank()) {
                        collectLinks(desc, "links.example")
                        output.append(pText).append("\n\n")
                        paragraphsCount++
                        registerContent()
                    }
                }
                val codeNode = node.selectFirst(".mw-geshi, .mw-highlight, pre")
                if (codeNode != null) {
                    val codeText = extractCodePreservingNewlines(codeNode)
                    appendCodeBlock(codeText, CodeLanguageDetector.detect(codeNode, codeText), codeNode)
                }
                val outLabel = node.selectFirst(".t-example-code + p, p:contains(Output)")
                val outPre = node.selectFirst("pre.text, .mw-geshi.text, .t-example-output")
                if (outPre != null && outPre !== codeNode) {
                    output.append("**Salida:**\n")
                    appendCodeBlock(extractCodePreservingNewlines(outPre), DetectedCodeLanguage("", "class:token"), outPre)
                } else if (outLabel != null && outLabel !== desc) {
                    val oText = formatInlineText(outLabel).trim()
                    if (oText.isNotBlank()) {
                        output.append(oText).append("\n\n")
                        paragraphsCount++
                    }
                }
                return
            }

            // Bloques bibliográficos frecuentes (Quarto/Pandoc/CSL `#ref-*`, `.references`, `.csl-entry`)
            if (isBibliographyEntry(node)) {
                collectLinks(node, "links.bibliography")
                val bibText = formatInlineText(node).trim()
                if (bibText.isNotBlank()) {
                    output.append("- ").append(bibText).append("\n\n")
                    listItemsCount++
                    registerContent()
                    recordAudit(
                        ElementAuditEntry(
                            elementType = "bibliography_entry",
                            sectionPath = currentSection,
                            domSelector = describeElement(node),
                            decision = AuditDecision.KEPT,
                            reason = "Entrada bibliográfica conservada junto con sus enlaces externos.",
                            ruleId = "structure.bibliography_entry",
                            integrityStatus = "OK",
                            preview = bibText.take(80)
                        )
                    )
                }
                return
            }

            when (tag) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val rawHeading = node.text()
                    val headingText = cleanHeadingText(rawHeading)
                    if (headingText.isNotBlank()) {
                        // Corrección 0.2.1: evaluar el encabezado anterior ANTES de sustituirlo
                        checkEmptyPreviousHeading()
                        val level = tag.removePrefix("h").toIntOrNull()?.coerceIn(2, 4) ?: 2
                        output.append('\n').append("#".repeat(level)).append(' ').append(headingText).append("\n\n")
                        headingsCount++
                        currentSection = headingText
                        lastHeadingText = headingText
                        lastHeadingSelector = describeElement(node)
                        contentSinceLastHeading = false
                        recordAudit(
                            ElementAuditEntry(
                                elementType = tag,
                                sectionPath = headingText,
                                domSelector = lastHeadingSelector,
                                decision = AuditDecision.KEPT,
                                reason = if (rawHeading.trim() != headingText) {
                                    "Encabezado conservado (marcadores decorativos de anclaje eliminados)."
                                } else {
                                    "Encabezado conservado en orden de lectura."
                                },
                                ruleId = "structure.heading",
                                integrityStatus = "OK",
                                preview = headingText.take(80)
                            )
                        )
                    }
                }
                "pre" -> {
                    val codeText = extractCodePreservingNewlines(node)
                    val detected = CodeLanguageDetector.detect(node, codeText)
                    appendCodeBlock(codeText, detected, node)
                }
                "table" -> {
                    val innerSyntax = node.selectFirst("table.t-sdsc-begin, table.t-dcl-begin")
                    if (innerSyntax != null) {
                        for (child in node.children()) walkNode(child)
                    } else {
                        appendStandardTable(node)
                    }
                }
                "p" -> {
                    collectLinks(node, "links.paragraph")
                    node.select("img").forEach { collectImage(it) }
                    val pText = formatInlineText(node).trim()
                    if (pText.isNotBlank()) {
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
                                    collectLinks(child, "links.definition_term")
                                    output.append("**").append(dt).append("**\n")
                                    registerContent()
                                }
                            }
                            "dd" -> {
                                val hasBlockCodeOrNested = child.selectFirst(
                                    "pre, .code-example, .mw-geshi, .mw-highlight, .sourceCode, .highlight, .t-example-code, dl"
                                ) != null
                                if (hasBlockCodeOrNested) {
                                    // Recorrer hijos en orden para preservar bloques de código y definiciones anidadas dentro de <dd>
                                    val inlineBuffer = StringBuilder()
                                    fun flushInlineBuffer() {
                                        val txt = inlineBuffer.toString().trim()
                                        if (txt.isNotEmpty()) {
                                            output.append(": ").append(txt).append("\n\n")
                                            paragraphsCount++
                                            registerContent()
                                        }
                                        inlineBuffer.clear()
                                    }
                                    for (sub in child.childNodes()) {
                                        if (sub is Element && sub.tagName().lowercase() in setOf("p", "pre", "div", "ul", "ol", "dl", "blockquote", "table", "figure")) {
                                            flushInlineBuffer()
                                            walkNode(sub)
                                        } else {
                                            when (sub) {
                                                is TextNode -> inlineBuffer.append(sub.text())
                                                is Element -> {
                                                    collectLinks(sub, "links.definition_desc")
                                                    inlineBuffer.append(formatInlineText(sub))
                                                }
                                            }
                                        }
                                    }
                                    flushInlineBuffer()
                                } else {
                                    val dd = formatInlineText(child).trim()
                                    if (dd.isNotBlank()) {
                                        collectLinks(child, "links.definition_desc")
                                        output.append(": ").append(dd).append("\n\n")
                                        paragraphsCount++
                                        registerContent()
                                    }
                                }
                            }
                        }
                    }
                }
                "blockquote" -> {
                    val bqText = formatInlineText(node).trim()
                    if (bqText.isNotBlank()) {
                        collectLinks(node, "links.blockquote")
                        bqText.lines().forEach { line ->
                            output.append("> ").append(line.trim()).append('\n')
                        }
                        output.append('\n')
                        blockquotesCount++
                        registerContent()
                    }
                }
                "figure" -> {
                    val figcaption = node.selectFirst("figcaption")
                    val caption = figcaption?.text()?.trim()
                    if (figcaption != null) {
                        collectLinks(figcaption, "links.figcaption")
                    }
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
                "a" -> {
                    // Capturar enlaces directos dentro de divs/contenedores que no están dentro de p/li/td
                    val parent = node.parent()
                    val parentTag = parent?.tagName()?.lowercase()
                    if (parent != null && parentTag !in setOf("p", "li", "dd", "dt", "td", "th", "blockquote", "figcaption")) {
                        collectLinks(node.clone().let { cloned ->
                            Element("div").also { it.appendChild(cloned) }
                        }, "links.direct_div")
                        node.select("img").forEach { collectImage(it) }
                    }
                }
                else -> {
                    for (child in node.childNodes()) {
                        walkNode(child)
                    }
                }
            }
        }

        val bodyTextCheck = container.text()
        if (metaDescription.isNotBlank() &&
            !bodyTextCheck.contains(metaDescription.take(60), ignoreCase = true)
        ) {
            output.append(metaDescription.trim()).append("\n\n")
            paragraphsCount++
        }

        walkNode(container)

        // Comprobar también el último encabezado
        checkEmptyPreviousHeading()

        var finalMarkdown = output.toString()
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

        if (finalMarkdown.isBlank()) {
            val fallbackText = container.text().replace(Regex("\\s+"), " ").trim()
            if (fallbackText.isNotBlank()) {
                finalMarkdown = fallbackText
                paragraphsCount = 1
                warnings.add("La estructura HTML no usaba etiquetas semánticas estándar; se conservó el texto plano disponible.")
            }
        }

        val textTruncated = finalMarkdown.length > AppInfo.MAX_EXTRACTED_TEXT_CHARS
        if (textTruncated) {
            finalMarkdown = finalMarkdown.take(AppInfo.MAX_EXTRACTED_TEXT_CHARS)
            val msg = "El texto extraído superó ${AppInfo.MAX_EXTRACTED_TEXT_CHARS} caracteres y fue truncado para proteger la memoria."
            warnings.add(msg)
            truncations.add(
                TruncationInfo(
                    kind = "TEXT",
                    limitValue = AppInfo.MAX_EXTRACTED_TEXT_CHARS,
                    omittedCount = null,
                    note = msg
                )
            )
        }

        if (downloadTruncated) {
            val msg = "La descarga HTML alcanzó el límite de seguridad de 2 MB; la página puede estar incompleta."
            warnings.add(msg)
            truncations.add(
                TruncationInfo(
                    kind = "DOWNLOAD_BYTES",
                    limitValue = 2 * 1024 * 1024,
                    omittedCount = null,
                    note = msg
                )
            )
        }

        if (omittedLinksCount > 0) {
            val msg = "Se alcanzó el límite de $MAX_LINKS enlaces/referencias: $omittedLinksCount enlace(s) adicional(es) quedaron fuera."
            warnings.add(msg)
            truncations.add(
                TruncationInfo(
                    kind = "LINKS",
                    limitValue = MAX_LINKS,
                    omittedCount = omittedLinksCount,
                    note = msg
                )
            )
        }

        if (omittedImagesCount > 0) {
            val msg = "Se alcanzó el límite de $MAX_IMAGES imágenes con descripción: $omittedImagesCount imagen(es) adicional(es) quedaron fuera."
            warnings.add(msg)
            truncations.add(
                TruncationInfo(
                    kind = "IMAGES",
                    limitValue = MAX_IMAGES,
                    omittedCount = omittedImagesCount,
                    note = msg
                )
            )
        }

        if (omittedAuditEntriesCount > 0) {
            warnings.add(
                "El registro de auditoría alcanzó su límite (${ExtractionDiagnostics.MAX_AUDIT_ENTRIES} entradas): se omitieron $omittedAuditEntriesCount registro(s) adicionales."
            )
        }

        if (unprocessedElementsCount > 0) {
            unprocessedNotes.add("Se detectaron $unprocessedElementsCount elemento(s) multimedia o imágenes sin descripción que no pudieron convertirse a texto.")
        }

        if (selection.isMediaWiki && codeBlocksCount == 0 && tablesCount == 0) {
            warnings.add("Página MediaWiki sin tablas de sintaxis ni bloques de código detectados.")
        }

        val hasEmptyHeadingWarning = warnings.any { it.contains("sin contenido extraíble", ignoreCase = true) }
        val linksTruncated = omittedLinksCount > 0
        val imagesTruncated = omittedImagesCount > 0
        val potentiallyIncomplete = textTruncated ||
            downloadTruncated ||
            linksTruncated ||
            imagesTruncated ||
            requiresDynamicJsHint ||
            unprocessedElementsCount > 0 ||
            hasEmptyHeadingWarning ||
            selection.selectorLabel == "body"

        val integrityState = when {
            finalMarkdown.isBlank() -> "FALLIDA"
            textTruncated || downloadTruncated || linksTruncated || imagesTruncated ||
                hasEmptyHeadingWarning || unprocessedElementsCount > 0 || requiresDynamicJsHint -> "PARCIAL"
            selection.selectorLabel == "body" -> "INDETERMINADA"
            else -> "COMPLETA_ESTRUCTURALMENTE"
        }

        val refCount = links.values.count { it.kind == LinkKind.INTERNAL_REFERENCE }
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
            extractedImages = images.values.toList(),
            pageAccessible = true,
            sourceIdentified = selection.selectorLabel != "body" || finalMarkdown.isNotBlank(),
            integrityState = integrityState,
            factualVerificationState = "NO_VERIFICADA",
            rawBodyBytes = rawBodyBytes,
            downloadTruncated = downloadTruncated,
            linksTruncated = linksTruncated,
            omittedLinksCount = omittedLinksCount,
            imagesTruncated = imagesTruncated,
            omittedImagesCount = omittedImagesCount,
            textTruncated = textTruncated,
            referenceLinksCount = refCount,
            discardedLinksCount = discardedLinksCount,
            auditEntries = auditEntries,
            omittedAuditEntriesCount = omittedAuditEntriesCount,
            truncations = truncations
        )

        return ParsedStructureResult(
            markdown = finalMarkdown,
            diagnostics = diagnostics
        )
    }

    internal fun cleanHeadingText(raw: String): String {
        return raw
            .replace(Regex("\\s*\\[edit\\]\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*[¶]+\\s*$"), "")
            .replace(Regex("\\s+#\\s*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun isReferenceFragment(fragment: String): Boolean {
        return fragment.startsWith("ref-") ||
            fragment.startsWith("ref_") ||
            fragment.startsWith("cite") ||
            fragment.startsWith("bib") ||
            fragment.startsWith("fn") ||
            fragment.startsWith("note-") ||
            fragment.startsWith("footnote")
    }

    private fun isNavigationFragment(fragment: String): Boolean {
        return fragment in setOf("top", "content", "main", "header", "footer", "nav", "menu", "sidebar", "search", "skip")
    }

    private fun isBibliographyEntry(el: Element): Boolean {
        val tag = el.tagName().lowercase()
        if (tag != "div" && tag != "li") return false
        val id = el.id().lowercase()
        val cls = el.className().lowercase()
        return id.startsWith("ref-") || id.startsWith("bib-") || cls.contains("csl-entry")
    }

    private fun describeElement(el: Element): String {
        val tag = el.tagName()
        val id = el.id().takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty()
        val cls = el.classNames().take(2).joinToString("") { ".$it" }
        return "$tag$id$cls"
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

    private fun resolveRelativeUrl(baseUrl: String, rawHref: String): String {
        return try {
            URI(baseUrl).resolve(rawHref).toString()
        } catch (_: Exception) {
            ""
        }
    }
}
