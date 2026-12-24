package com.example.engine

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

data class SelectedContainerResult(
    val container: Element,
    val contentSourceKind: String,
    val selectorLabel: String,
    val isMediaWiki: Boolean,
    val discardedCount: Int,
    val discardedCategories: List<String>
)

/**
 * Selecciona el contenedor de contenido principal y elimina elementos de
 * navegación o ruido de interfaz manteniendo reglas específicas separadas
 * de la lógica general de recorrido estructural.
 */
object ContentContainerSelector {

    private data class CandidateRule(
        val css: String,
        val kind: String,
        val label: String,
        val isMediaWiki: Boolean = false
    )

    private val CONTAINER_RULES = listOf(
        // MediaWiki / Wikipedia / cppreference
        CandidateRule("#mw-content-text .mw-parser-output", "MediaWiki / Wikipedia", "#mw-content-text .mw-parser-output", isMediaWiki = true),
        CandidateRule("#mw-content-text", "MediaWiki / Wikipedia", "#mw-content-text", isMediaWiki = true),
        CandidateRule("#bodyContent", "MediaWiki / Wikipedia", "#bodyContent", isMediaWiki = true),

        // Documentación técnica habitual (Sphinx, MkDocs, Docusaurus, GitHub, MDN)
        CandidateRule("article.main-page-article", "Documentación técnica", "article.main-page-article"),
        CandidateRule(".markdown-body", "Documentación técnica", ".markdown-body"),
        CandidateRule(".theme-doc-markdown", "Documentación técnica", ".theme-doc-markdown"),
        CandidateRule(".md-content__inner", "Documentación técnica", ".md-content__inner"),
        CandidateRule(".rst-content", "Documentación técnica", ".rst-content"),

        // Contenedores semánticos estándar
        CandidateRule("article", "Artículo / Blog", "article"),
        CandidateRule("main", "Contenido principal", "main"),
        CandidateRule("[role=main]", "Contenido principal", "[role=main]")
    )

    private val GENERAL_NOISE_SELECTORS = listOf(
        "script" to "Scripts",
        "style" to "Estilos",
        "noscript" to "Bloques noscript",
        "svg" to "Gráficos SVG inline",
        "nav" to "Barras de navegación",
        "footer" to "Pie de página",
        "header" to "Encabezado de sitio",
        "aside" to "Barras laterales",
        "form" to "Formularios",
        "button" to "Botones de interfaz",
        "[role=navigation]" to "Navegación ARIA",
        "[role=banner]" to "Banner de sitio",
        "[role=contentinfo]" to "Información del pie",
        "[role=complementary]" to "Panel lateral",
        "[role=search]" to "Buscador",
        ".advertisement, .ad-banner, .ad-container, .ads, [data-ad]" to "Anuncios identificables",
        ".cookie-banner, .cookie-notice, #cookie-banner, #onetrust-consent-sdk" to "Avisos de cookies",
        ".social-share, .share-buttons, .sidebar, .breadcrumbs, .breadcrumb" to "Controles secundarios"
    )

    private val MEDIAWIKI_NOISE_SELECTORS = listOf(
        "#mw-navigation, #mw-panel, #mw-head, #mw-page-base, #mw-head-base" to "Navegación MediaWiki",
        "#p-personal, #p-views, #p-namespaces, #p-search, #p-cactions" to "Controles de cuenta/edición MediaWiki",
        "#footer, #catlinks, .catlinks, .printfooter" to "Metadatos de pie MediaWiki",
        ".mw-editsection, .mw-jump-link, .noprint" to "Enlaces de edición/impresión MediaWiki",
        ".t-navbar, .t-navbar-head, .t-navbar-sep" to "Barra de jerarquía cppreference",
        ".navbox, .vertical-navbox, .sistersitebox, .metadata" to "Cajas de navegación Wikipedia/MediaWiki",
        "#toc, .toc" to "Tabla de contenidos repetida",
        ".t-example-live-link, .t-rev-inl-run" to "Controles interactivos de ejemplo"
    )

    fun selectAndClean(doc: Document, url: String): SelectedContainerResult {
        val isMediaWikiSite = detectMediaWiki(doc, url)
        val matchedRule = CONTAINER_RULES.firstOrNull { rule ->
            val el = doc.selectFirst(rule.css)
            el != null && el.text().trim().length >= 30
        }

        val container: Element
        val kind: String
        val label: String
        val isWiki: Boolean

        if (matchedRule != null) {
            container = doc.selectFirst(matchedRule.css)!!
            kind = when {
                isMediaWikiSite -> "MediaWiki / Documentación"
                matchedRule.kind == "Artículo / Blog" && hasTechnicalIndicators(container) -> "Documentación técnica"
                else -> matchedRule.kind
            }
            label = matchedRule.label
            isWiki = matchedRule.isMediaWiki || isMediaWikiSite
        } else {
            val fallback = doc.selectFirst("#content") ?: doc.body() ?: doc
            container = fallback
            kind = when {
                isMediaWikiSite -> "MediaWiki / Documentación"
                hasTechnicalIndicators(fallback) -> "Documentación técnica"
                else -> "Página general"
            }
            label = if (fallback.id() == "content") "#content" else "body"
            isWiki = isMediaWikiSite
        }

        val categoryCounts = LinkedHashMap<String, Int>()
        var totalDiscarded = 0

        val selectors = if (isWiki) {
            GENERAL_NOISE_SELECTORS + MEDIAWIKI_NOISE_SELECTORS
        } else {
            GENERAL_NOISE_SELECTORS
        }

        // Remove noise INSIDE the selected container (avoid deleting the container itself!)
        for ((selector, categoryName) in selectors) {
            val matches = container.select(selector).filter { it !== container }
            if (matches.isNotEmpty()) {
                matches.forEach { it.remove() }
                totalDiscarded += matches.size
                categoryCounts[categoryName] = (categoryCounts[categoryName] ?: 0) + matches.size
            }
        }

        val categoriesSummary = categoryCounts.map { (cat, count) -> "$cat ($count)" }

        return SelectedContainerResult(
            container = container,
            contentSourceKind = kind,
            selectorLabel = label,
            isMediaWiki = isWiki,
            discardedCount = totalDiscarded,
            discardedCategories = categoriesSummary
        )
    }

    private fun detectMediaWiki(doc: Document, url: String): Boolean {
        val generator = doc.selectFirst("meta[name=generator]")?.attr("content")?.lowercase().orEmpty()
        val bodyClass = doc.body()?.className()?.lowercase().orEmpty()
        val lowerUrl = url.lowercase()
        return generator.contains("mediawiki") ||
            bodyClass.contains("mediawiki") ||
            doc.selectFirst("#mw-content-text, .mw-parser-output, #mw-navigation") != null ||
            lowerUrl.contains("wikipedia.org") ||
            lowerUrl.contains("cppreference.com")
    }

    private fun hasTechnicalIndicators(el: Element): Boolean {
        val codeCount = el.select("pre, .mw-geshi, .mw-highlight, .sourceCode, code").size
        val syntaxTable = el.selectFirst("table.t-sdsc-begin, table.t-dcl-begin") != null
        return syntaxTable || codeCount >= 2
    }
}
