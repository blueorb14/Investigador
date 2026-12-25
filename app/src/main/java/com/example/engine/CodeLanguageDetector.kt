package com.example.engine

import org.jsoup.nodes.Element
import java.util.Locale

data class DetectedCodeLanguage(
    val language: String,
    val source: String
)

/**
 * Clasificador conservador y auditable de lenguajes de código para Research Hub (0.2.1.1).
 *
 * Reglas obligatorias:
 * - Nunca asigna "bash" por defecto ni realiza búsquedas de subcadenas ambiguas (como "sh" dentro de "brush").
 * - Prioriza metadatos explícitos del DOM (atributos `data-language`/`data-lang`, `brush: <lang>`,
 *   tokens `language-*`/`lang-*`/`source-*` y etiquetas de contenedor `.language-name`).
 * - Si la evidencia es insuficiente o ambigua, devuelve cadena vacía (`""`, categoría neutral "Código").
 */
object CodeLanguageDetector {

    private val BRUSH_REGEX = Regex("""\bbrush\s*:\s*([a-z0-9#+-]+)""", RegexOption.IGNORE_CASE)
    private val TOKEN_PREFIXES = listOf(
        "highlight-source-",
        "language-",
        "lang-",
        "source-",
        "brush-"
    )
    private val LANGUAGE_ATTRS = listOf(
        "data-language",
        "data-lang",
        "data-code-lang",
        "data-prism-lang",
        "lang"
    )

    private val ALIASES: Map<String, String> = mapOf(
        "html" to "html",
        "htm" to "html",
        "xhtml" to "html",
        "markup" to "html",
        "html5" to "html",
        "xml" to "xml",
        "svg" to "xml",
        "css" to "css",
        "css3" to "css",
        "scss" to "scss",
        "sass" to "sass",
        "less" to "less",
        "js" to "javascript",
        "javascript" to "javascript",
        "mjs" to "javascript",
        "cjs" to "javascript",
        "jsx" to "jsx",
        "ts" to "typescript",
        "typescript" to "typescript",
        "tsx" to "tsx",
        "bash" to "bash",
        "sh" to "bash",
        "shell" to "bash",
        "zsh" to "bash",
        "console" to "bash",
        "shell-session" to "bash",
        "shellsession" to "bash",
        "python" to "python",
        "python3" to "python",
        "py" to "python",
        "java" to "java",
        "kotlin" to "kotlin",
        "kt" to "kotlin",
        "kts" to "kotlin",
        "json" to "json",
        "jsonc" to "json",
        "sql" to "sql",
        "sqlite" to "sql",
        "postgres" to "sql",
        "mysql" to "sql",
        "c" to "c",
        "c89" to "c",
        "c99" to "c",
        "c11" to "c",
        "c17" to "c",
        "c23" to "c",
        "cpp" to "cpp",
        "c++" to "cpp",
        "cxx" to "cpp",
        "cc" to "cpp",
        "hpp" to "cpp",
        "cpp11" to "cpp",
        "cpp14" to "cpp",
        "cpp17" to "cpp",
        "cpp20" to "cpp",
        "cpp23" to "cpp",
        "c++11" to "cpp",
        "c++14" to "cpp",
        "c++17" to "cpp",
        "c++20" to "cpp",
        "c++23" to "cpp",
        "csharp" to "csharp",
        "cs" to "csharp",
        "c#" to "csharp",
        "rust" to "rust",
        "rs" to "rust",
        "go" to "go",
        "golang" to "go",
        "php" to "php",
        "ruby" to "ruby",
        "rb" to "ruby",
        "yaml" to "yaml",
        "yml" to "yaml",
        "toml" to "toml",
        "markdown" to "markdown",
        "md" to "markdown",
        "ini" to "ini",
        "diff" to "diff",
        "http" to "http",
        "powershell" to "powershell",
        "pwsh" to "powershell",
        "ps1" to "powershell",
        "groovy" to "groovy",
        "gradle" to "groovy",
        "dart" to "dart",
        "swift" to "swift",
        "perl" to "perl",
        "pl" to "perl",
        "r" to "r",
        "objc" to "objc",
        "objective-c" to "objc",
        "cmake" to "cmake",
        "makefile" to "makefile",
        "make" to "makefile",
        "dockerfile" to "dockerfile",
        "docker" to "dockerfile",
        "text" to "",
        "plain" to "",
        "plaintext" to "",
        "txt" to "",
        "none" to "",
        "nohighlight" to ""
    )

    // Tokens sin prefijo permitidos cuando aparecen como clase aislada en contenedores de código.
    // Excluye deliberadamente tokens de 1 letra como "c" para evitar falsos positivos con clases de estilo.
    private val STANDALONE_CLASS_ALIASES = ALIASES.filterKeys { it.length >= 2 }

    fun detect(
        el: Element,
        content: String,
        pageLanguageHint: String? = null
    ): DetectedCodeLanguage {
        val candidates = collectCandidateElements(el)

        // 1. Atributos explícitos (data-language, data-lang, lang)
        for (candidate in candidates) {
            for (attr in LANGUAGE_ATTRS) {
                val raw = candidate.attr(attr).trim()
                if (raw.isEmpty()) continue
                val normalized = normalizeAlias(raw)
                if (normalized != null) {
                    return DetectedCodeLanguage(
                        language = normalized,
                        source = "attr:$attr"
                    )
                }
            }
        }

        // 2. Sintaxis explícita de MDN / SyntaxHighlighter: `brush: <lang>`
        for (candidate in candidates) {
            val className = candidate.className()
            val match = BRUSH_REGEX.find(className) ?: continue
            val token = match.groupValues[1]
            val normalized = normalizeAlias(token)
            if (normalized != null) {
                return DetectedCodeLanguage(
                    language = normalized,
                    source = "class:brush"
                )
            }
        }

        // 3. Tokens de clase con prefijo estándar (language-*, lang-*, source-*, highlight-source-*)
        for (candidate in candidates) {
            val tokens = candidate.classNames().map { it.lowercase(Locale.ROOT).trim() }
            for (token in tokens) {
                for (prefix in TOKEN_PREFIXES) {
                    if (token.startsWith(prefix)) {
                        val suffix = token.removePrefix(prefix)
                        val normalized = normalizeAlias(suffix)
                        if (normalized != null) {
                            return DetectedCodeLanguage(
                                language = normalized,
                                source = "class:${prefix}*"
                            )
                        }
                    }
                }
            }
        }

        // 4. Etiqueta explícita del contenedor de ejemplo (p. ej. MDN `.code-example > .example-header .language-name`)
        val wrapper = findCodeWrapper(el)
        if (wrapper != null) {
            val labelEl = wrapper.selectFirst(".example-header .language-name, .language-name, .code-lang, .lang-label")
            val rawLabel = labelEl?.text()?.trim().orEmpty()
            if (rawLabel.isNotEmpty()) {
                val normalized = normalizeAlias(rawLabel)
                if (normalized != null) {
                    return DetectedCodeLanguage(
                        language = normalized,
                        source = "wrapper:.language-name"
                    )
                }
            }
        }

        // 5. Tokens de clase exactos conocidos (separados por espacios, nunca subcadenas)
        for (candidate in candidates) {
            val tokens = candidate.classNames().map { it.lowercase(Locale.ROOT).trim() }
            for (token in tokens) {
                if (token in STANDALONE_CLASS_ALIASES) {
                    val mapped = STANDALONE_CLASS_ALIASES.getValue(token)
                    return DetectedCodeLanguage(
                        language = mapped,
                        source = "class:token"
                    )
                }
            }
        }

        // 6. Heurística conservadora sobre el contenido (solo cuando la evidencia es inequívoca)
        val heuristic = detectFromContent(content)
        if (heuristic != null) {
            return DetectedCodeLanguage(
                language = heuristic,
                source = "heuristic"
            )
        }

        // 7. Contexto explícito de página (p. ej. tablas de sintaxis MediaWiki t-sdsc-begin en cppreference /w/cpp/ o /w/c/)
        val cleanHint = pageLanguageHint?.let(::normalizeAlias)
        if (!cleanHint.isNullOrBlank()) {
            return DetectedCodeLanguage(
                language = cleanHint,
                source = "page:context"
            )
        }

        // 8. Categoría neutral (nunca inventar Bash ni otro lenguaje)
        return DetectedCodeLanguage(language = "", source = "neutral")
    }

    /**
     * Infiere un contexto explícito de lenguaje SOLO para rutas inequívocas de documentación oficial
     * (p. ej. `cppreference.com/w/cpp/...` o `cppreference.com/w/c/...`), evitando falsos positivos.
     */
    fun inferPageLanguageHint(pageUrl: String, pageTitle: String? = null): String? {
        val lowerUrl = pageUrl.lowercase(Locale.ROOT)
        val lowerTitle = pageTitle.orEmpty().lowercase(Locale.ROOT)
        return when {
            lowerUrl.contains("cppreference.com/w/cpp/") || lowerTitle.contains("c++ reference") -> "cpp"
            lowerUrl.contains("cppreference.com/w/c/") -> "c"
            else -> null
        }
    }

    fun displayLabel(language: String): String = when (language.lowercase(Locale.ROOT).trim()) {
        "" -> "Código"
        "html" -> "HTML"
        "xml" -> "XML"
        "css" -> "CSS"
        "scss" -> "SCSS"
        "sass" -> "Sass"
        "less" -> "Less"
        "javascript", "js" -> "JavaScript"
        "jsx" -> "JSX"
        "typescript", "ts" -> "TypeScript"
        "tsx" -> "TSX"
        "bash", "sh", "shell" -> "Bash"
        "python", "py" -> "Python"
        "java" -> "Java"
        "kotlin", "kt" -> "Kotlin"
        "json" -> "JSON"
        "sql" -> "SQL"
        "c" -> "C"
        "cpp" -> "C++"
        "csharp" -> "C#"
        "rust" -> "Rust"
        "go" -> "Go"
        "php" -> "PHP"
        "ruby" -> "Ruby"
        "yaml" -> "YAML"
        "toml" -> "TOML"
        "markdown" -> "Markdown"
        "powershell", "pwsh", "ps1" -> "PowerShell"
        "groovy", "gradle" -> "Groovy"
        "dart" -> "Dart"
        "swift" -> "Swift"
        "perl" -> "Perl"
        "r" -> "R"
        "objc", "objective-c" -> "Objective-C"
        "cmake" -> "CMake"
        "makefile", "make" -> "Makefile"
        "dockerfile", "docker" -> "Dockerfile"
        else -> language.uppercase(Locale.ROOT)
    }

    internal fun normalizeAlias(raw: String): String? {
        val cleaned = raw.lowercase(Locale.ROOT).trim().trimEnd(';', ':', ',')
        return ALIASES[cleaned]
    }

    private fun collectCandidateElements(el: Element): List<Element> {
        val result = mutableListOf<Element>()
        result.add(el)
        el.select("code, pre").forEach { child ->
            if (child !== el) result.add(child)
        }
        val wrapper = findCodeWrapper(el)
        if (wrapper != null && wrapper !== el) {
            result.add(wrapper)
        }
        return result
    }

    private fun findCodeWrapper(el: Element): Element? {
        var current: Element? = el.parent()
        var steps = 0
        while (current != null && steps < 3) {
            if (current.hasClass("code-example") ||
                current.hasClass("sourceCode") ||
                current.hasClass("highlight") ||
                current.hasClass("code-block")
            ) {
                return current
            }
            current = current.parent()
            steps++
        }
        return null
    }

    private fun detectFromContent(rawContent: String): String? {
        val content = rawContent.trim()
        if (content.length < 4) return null
        val lower = content.lowercase(Locale.ROOT)

        // Shebang inequívoco
        if (lower.startsWith("#!")) {
            val firstLine = lower.lineSequence().firstOrNull().orEmpty()
            return when {
                firstLine.contains("python") -> "python"
                firstLine.contains("bash") || firstLine.contains("/sh") || firstLine.contains("zsh") -> "bash"
                firstLine.contains("node") -> "javascript"
                else -> null
            }
        }

        // XML / SVG
        if (lower.startsWith("<?xml") || Regex("""<svg[\s>]""", RegexOption.IGNORE_CASE).containsMatchIn(content) && content.contains("xmlns=")) {
            return "xml"
        }

        // HTML inequívoco (doctype o etiquetas HTML reales)
        if (lower.startsWith("<!doctype html") ||
            Regex("""<(?:html|head|body|img|div|section|article|main|header|footer|nav|figure|figcaption|table|thead|tbody|tr|td|th|picture|source|video|audio|canvas|a|p|h[1-6]|ul|ol|li|form|input|button|script|style|link|meta)\b[^>]*>""", RegexOption.IGNORE_CASE)
                .containsMatchIn(content)
        ) {
            return "html"
        }

        // JSON inequívoco (objeto/arreglo con pares "clave":)
        if (((content.startsWith("{") && content.endsWith("}")) || (content.startsWith("[") && content.endsWith("]"))) &&
            Regex(""""[^"]+"\s*:""").containsMatchIn(content)
        ) {
            return "json"
        }

        // PowerShell inequívoco (cmdlets estándar Verb-Noun o $env:)
        if (Regex("""\b(?:Get-ChildItem|Set-Location|Write-Host|Invoke-WebRequest|New-Item|Remove-Item|Get-Content)\b|[$]env:[A-Za-z_]\w*""")
                .containsMatchIn(content)
        ) {
            return "powershell"
        }

        // C vs C++ inequívoco
        val hasCppMarkers = content.contains("std::") ||
            Regex("""#include\s*<(?:iostream|vector|string|memory|algorithm|map|unordered_map|ranges|span|thread|chrono|array|optional|variant)>""")
                .containsMatchIn(content) ||
            Regex("""\b(?:constexpr|namespace|template\s*<|nullptr)\b""").containsMatchIn(content)
        if (hasCppMarkers) {
            return "cpp"
        }
        val hasCInclude = Regex("""#include\s*<(?:stdio|stdlib|string|stdint|stdbool|math|time|unistd|pthread|errno|ctype)\.h>""")
            .containsMatchIn(content)
        if (hasCInclude) {
            return "c"
        }
        if (content.contains("#include")) {
            return "cpp"
        }

        // Kotlin inequívoco
        if (Regex("""\b(?:suspend\s+fun|data\s+class|sealed\s+class|fun\s+[a-zA-Z_]\w*\s*\()""").containsMatchIn(content) &&
            !content.contains("function ")
        ) {
            return "kotlin"
        }

        // Java inequívoco
        if (Regex("""\bpublic\s+(?:static\s+)?(?:class|interface|void\s+main)\b""").containsMatchIn(content) &&
            !content.contains("fun ")
        ) {
            return "java"
        }

        // Python inequívoco
        if (Regex("""^\s*(?:def|class)\s+[a-zA-Z_]\w*\s*(?:\([^)]*\))?\s*:""", RegexOption.MULTILINE).containsMatchIn(content)) {
            return "python"
        }

        // SQL inequívoco
        if (Regex("""^\s*(?:SELECT\b.+\bFROM\b|CREATE\s+TABLE\b|INSERT\s+INTO\b|UPDATE\b.+\bSET\b|DELETE\s+FROM\b)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .containsMatchIn(content)
        ) {
            return "sql"
        }

        // CSS inequívoco: bloque `selector { propiedad: valor; }` sin palabras clave de JS/Kotlin/Java/Python
        if (Regex("""[.#a-zA-Z0-9_\[\]="'\s,>:+~*-]+\{\s*[a-z-]+\s*:\s*[^;{}]+;\s*\}""").containsMatchIn(content) &&
            !Regex("""\b(?:function|const|let|var|return|class|fun|def|public|private|import)\b""").containsMatchIn(content)
        ) {
            return "css"
        }

        // Cualquier otro fragmento (texto, comando ambiguo, pseudocódigo): mantener neutral
        return null
    }
}
