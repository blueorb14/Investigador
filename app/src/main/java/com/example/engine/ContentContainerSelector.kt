package com.example.engine

import com.example.model.AuditDecision
import com.example.model.ElementAuditEntry
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

data class SelectedContainerResult(
    val container: Element,
    val contentSourceKind: String,
    val selectorLabel: String,
    val isMediaWiki: Boolean,
    val discardedCount: Int,
    val discardedCategories: List<String>,
    val auditEntries: List<ElementAuditEntry> = emptyList(),
    val omittedAuditCount: Int = 0
)

/**
 * Selecciona el contenedor de contenido principal y elimina elementos de
 * navegación o ruido de interfaz manteniendo reglas explícitas y auditables.
 *
 * Corrección 0.2.1:
 * - No descarta `<header>` cuando está dentro del contenido principal y contiene
 *   un encabezado propio del artículo (`h1`/`h2`/`h3` o `.title`/`.quarto-title`).
 * - Añade contenedores institucionales frecuentes (`#body-section`, `#main-content`,
 *   `.usa-layout-docs__main`) antes de recurrir a `body`.
 * - Registra cada elemento descartado con selector, regla, motivo y vista previa.
 */
object ContentContainerSelector {

    private data class CandidateRule(
        val css: String,
        val kind: String,
        val label: String,
        val isMediaWiki: Boolean = false
    )

    private data class NoiseRule(
        val css: String,
        val ruleId: String,
        val categoryName: String,
        val reason: String,
        val protectArticleHeader: Boolean = false
    )

    private val CONTAINER_RULES = listOf(
        // MediaWiki / Wikipedia / cppreference
        CandidateRule("#mw-content-text .mw-parser-output", "MediaWiki / Documentación", "#mw-content-text .mw-parser-output", isMediaWiki = true),
        CandidateRule("#mw-content-text", "MediaWiki / Documentación", "#mw-content-text", isMediaWiki = true),
        CandidateRule("#bodyContent", "MediaWiki / Documentación", "#bodyContent", isMediaWiki = true),

        // Documentación técnica habitual (Sphinx, MkDocs, Docusaurus, GitHub, MDN, Quarto)
        CandidateRule("article.main-page-article", "Documentación técnica", "article.main-page-article"),
        CandidateRule(".markdown-body", "Documentación técnica", ".markdown-body"),
        CandidateRule(".theme-doc-markdown", "Documentación técnica", ".theme-doc-markdown"),
        CandidateRule(".md-content__inner", "Documentación técnica", ".md-content__inner"),
        CandidateRule(".rst-content", "Documentación técnica", ".rst-content"),

        // Portales institucionales y contenedores semánticos estándar
        CandidateRule("#body-section", "Portal institucional", "#body-section"),
        CandidateRule("#main-content", "Contenido principal", "#main-content"),
        CandidateRule(".usa-layout-docs__main", "Portal institucional", ".usa-layout-docs__main"),
        CandidateRule("article", "Artículo / Blog", "article"),
        CandidateRule("main", "Contenido principal", "main"),
        CandidateRule("[role=main]", "Contenido principal", "[role=main]")
    )

    private val GENERAL_NOISE_RULES = listOf(
        NoiseRule("script", "noise.script", "Scripts", "Código ejecutable no textual."),
        NoiseRule("style", "noise.style", "Estilos", "Definición CSS sin contenido informativo."),
        NoiseRule("noscript", "noise.noscript", "Bloques noscript", "Aviso alternativo para navegadores sin JavaScript."),
        NoiseRule("svg", "noise.svg", "Gráficos SVG inline", "SVG inline decorativo o de icono no procesable como texto."),
        NoiseRule("nav", "noise.nav", "Barras de navegación", "Elemento de navegación de sitio o ruta de exploración."),
        NoiseRule("footer", "noise.footer", "Pie de página", "Pie de página institucional o metadatos repetidos."),
        NoiseRule(
            css = "header",
            ruleId = "noise.header_site",
            categoryName = "Encabezado de sitio",
            reason = "Encabezado de navegación o banner de sitio sin título propio de artículo.",
            protectArticleHeader = true
        ),
        NoiseRule("aside", "noise.aside", "Barras laterales", "Contenido lateral secundario fuera del flujo principal."),
        NoiseRule("form", "noise.form", "Formularios", "Formulario interactivo de búsqueda, acceso o suscripción."),
        NoiseRule("button", "noise.button", "Botones de interfaz", "Control interactivo de interfaz sin texto editorial."),
        NoiseRule("[role=navigation]", "noise.aria_nav", "Navegación ARIA", "Región marcada con role=navigation."),
        NoiseRule("[role=banner]", "noise.aria_banner", "Banner de sitio", "Región marcada con role=banner."),
        NoiseRule("[role=contentinfo]", "noise.aria_footer", "Información del pie", "Región marcada con role=contentinfo."),
        NoiseRule("[role=complementary]", "noise.aria_complementary", "Panel lateral", "Región marcada con role=complementary."),
        NoiseRule("[role=search]", "noise.aria_search", "Buscador", "Control de búsqueda del sitio."),
        NoiseRule(".advertisement, .ad-banner, .ad-container, .ads, [data-ad]", "noise.ads", "Anuncios identificables", "Bloque publicitario identificable por clase o atributo."),
        NoiseRule(".cookie-banner, .cookie-notice, #cookie-banner, #onetrust-consent-sdk", "noise.cookies", "Avisos de cookies", "Banner legal/cookies ajeno al contenido."),
        NoiseRule(".social-share, .share-buttons, .sidebar, .breadcrumbs, .breadcrumb", "noise.secondary_ui", "Controles secundarios", "Botones sociales, barra lateral o migas de pan.")
    )

    private val MEDIAWIKI_NOISE_RULES = listOf(
        NoiseRule("#mw-navigation, #mw-panel, #mw-head, #mw-page-base, #mw-head-base", "mw.navigation", "Navegación MediaWiki", "Estructura global de navegación de MediaWiki."),
        NoiseRule("#p-personal, #p-views, #p-namespaces, #p-search, #p-cactions", "mw.account_controls", "Controles de cuenta/edición MediaWiki", "Controles de cuenta, historial o edición."),
        NoiseRule("#footer, #catlinks, .catlinks, .printfooter", "mw.footer_meta", "Metadatos de pie MediaWiki", "Categorías y pie automático de MediaWiki."),
        NoiseRule(".mw-editsection, .mw-jump-link, .noprint", "mw.edit_links", "Enlaces de edición/impresión MediaWiki", "Enlaces auxiliares de edición o impresión."),
        NoiseRule(".t-navbar, .t-navbar-head, .t-navbar-sep", "mw.cppref_navbar", "Barra de jerarquía cppreference", "Barra repetitiva de navegación superior."),
        NoiseRule(".navbox, .vertical-navbox, .sistersitebox, .metadata", "mw.navboxes", "Cajas de navegación Wikipedia/MediaWiki", "Plantillas de navegación cruzada al pie."),
        NoiseRule("#toc, .toc", "mw.toc", "Tabla de contenidos repetida", "Índice automático duplicado respecto a los encabezados del artículo."),
        NoiseRule(".t-example-live-link, .t-rev-inl-run", "mw.live_controls", "Controles interactivos de ejemplo", "Botón interactivo para ejecutar ejemplos en línea.")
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
        val auditEntries = mutableListOf<ElementAuditEntry>()
        var omittedAudit = 0
        val maxSelectorAudit = 40

        fun recordAudit(entry: ElementAuditEntry) {
            if (auditEntries.size < maxSelectorAudit) {
                auditEntries.add(entry)
            } else {
                omittedAudit++
            }
        }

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

        recordAudit(
            ElementAuditEntry(
                elementType = "container",
                sectionPath = "Documento",
                domSelector = label,
                decision = AuditDecision.KEPT,
                reason = if (label == "body") {
                    "No coincidió ningún contenedor semántico específico; se recurrió a body (posible ruido externo)."
                } else {
                    "Seleccionado como contenedor principal mediante regla estructural."
                },
                ruleId = if (matchedRule != null) "container.rule_match" else "container.fallback",
                integrityStatus = if (label == "body") "INDETERMINADA" else "OK",
                preview = container.tagName() + (container.id().takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty())
            )
        )

        val categoryCounts = LinkedHashMap<String, Int>()
        var totalDiscarded = 0

        val rules = if (isWiki) {
            GENERAL_NOISE_RULES + MEDIAWIKI_NOISE_RULES
        } else {
            GENERAL_NOISE_RULES
        }

        for (rule in rules) {
            val matches = container.select(rule.css).filter { it !== container }
            for (el in matches) {
                if (rule.protectArticleHeader && isArticleHeader(el, container)) {
                    recordAudit(
                        ElementAuditEntry(
                            elementType = el.tagName(),
                            sectionPath = "Cabecera del artículo",
                            domSelector = describeElement(el),
                            decision = AuditDecision.KEPT,
                            reason = "Encabezado interno con título propio del artículo (no se trata como navegación de sitio).",
                            ruleId = "noise.header_preserved_article_title",
                            integrityStatus = "OK",
                            preview = el.text().replace(Regex("\\s+"), " ").trim().take(100)
                        )
                    )
                    continue
                }
                // Evitar contar dos veces un nodo ya eliminado como hijo de otro padre descartado
                if (el.parent() == null) continue

                val selectorDesc = describeElement(el)
                val preview = el.text().replace(Regex("\\s+"), " ").trim().take(80).ifBlank { "<${el.tagName()}>" }
                el.remove()
                totalDiscarded++
                categoryCounts[rule.categoryName] = (categoryCounts[rule.categoryName] ?: 0) + 1
                recordAudit(
                    ElementAuditEntry(
                        elementType = el.tagName(),
                        sectionPath = "Contenedor $label",
                        domSelector = selectorDesc,
                        decision = AuditDecision.DISCARDED,
                        reason = rule.reason,
                        ruleId = rule.ruleId,
                        integrityStatus = "OK",
                        preview = preview
                    )
                )
            }
        }

        val categoriesSummary = categoryCounts.map { (cat, count) -> "$cat ($count)" }

        return SelectedContainerResult(
            container = container,
            contentSourceKind = kind,
            selectorLabel = label,
            isMediaWiki = isWiki,
            discardedCount = totalDiscarded,
            discardedCategories = categoriesSummary,
            auditEntries = auditEntries,
            omittedAuditCount = omittedAudit
        )
    }

    /**
     * Un `<header>` se preserva si pertenece al interior de un contenedor de artículo/documento
     * y aloja un título principal (`h1`–`h3` o marcadores de título editorial), en lugar de ser
     * únicamente una barra de navegación global o banner de marca.
     */
    private fun isArticleHeader(header: Element, container: Element): Boolean {
        val role = header.attr("role").lowercase()
        if (role == "banner" || role == "navigation") return false
        val cls = header.className().lowercase()
        val id = header.id().lowercase()
        if (cls.contains("site-header") || cls.contains("navbar") || cls.contains("topbar") ||
            id.contains("site-header") || id.contains("navbar") || id == "masthead"
        ) {
            return false
        }
        val insideContent = header.parents().any {
            it === container && it.tagName().lowercase() in setOf("main", "article")
        } || header.parents().any {
            it.tagName().lowercase() in setOf("main", "article") || it.hasClass("md-content__inner")
        } || id == "title-block-header" || cls.contains("quarto-title") || cls.contains("entry-header") || cls.contains("article-header")

        val hasTitleHeading = header.selectFirst("h1, h2.title, h1.title, .quarto-title, .entry-title") != null
        val isNavigationHeavy = header.select("nav").isNotEmpty() && header.selectFirst("h1") == null
        return insideContent && hasTitleHeading && !isNavigationHeavy
    }

    private fun describeElement(el: Element): String {
        val tag = el.tagName()
        val id = el.id().takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty()
        val cls = el.classNames().take(2).joinToString("") { ".$it" }
        return "$tag$id$cls"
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
