package com.example.engine

import com.example.io.DocumentFormatter
import com.example.model.ExtractedImage
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.Locale

sealed class DocumentContentBlock {
    data class Heading(val level: Int, val text: String) : DocumentContentBlock()
    data class Code(val language: String, val code: String) : DocumentContentBlock()
    data class TableBlock(val lines: List<String>) : DocumentContentBlock()
    data class ImageBlock(
        val alt: String,
        val reference: String,
        val title: String? = null
    ) : DocumentContentBlock()
    data class Paragraph(val text: String) : DocumentContentBlock()
}

data class SupplementaryImageRow(
    val description: String,
    val url: String?,
    val statusLabel: String
)

/**
 * Utilidades puras de Kotlin (sin dependencias de Compose/Android) para resolver
 * referencias de imágenes, analizar bloques Markdown sin perder texto/tablas/código
 * y unificar el comportamiento entre extracción, persistencia y visualización.
 */
object DocumentImageSupport {

    // Soporta imágenes independientes o dentro de párrafos/enlaces:
    // - ![alt](ref)
    // - ![alt](ref "título") o 'título'
    // - ![alt](<https://host/ruta con espacios.png>)
    // - [![alt](imgRef)](linkUrl)
    // Permite hasta un nivel de corchetes en alt: ![Figura [1]](ref)
    private val MARKDOWN_IMAGE_REGEX = Regex(
        pattern = """(?:\[)?!\[((?:[^\[\]]|\[[^\[\]]*])*)]\((?:<([^>]+)>|([^\s)]+))(?:\s+(?:"([^"]*)"|'([^']*)'))?\)(?:\]\([^)]*\))?"""
    )

    private val LIST_BULLET_PREFIX_REGEX = Regex("""^\s*(?:[-*+]|\d+[.)])\s+$""")

    private val SUPPLEMENTARY_IMAGE_LINE_REGEX = Regex(
        pattern = """^\s*[-*]\s+(.+?)\s+—\s+(https?://\S+)\s+\[([^\]]+)]\s*$"""
    )

    /**
     * Resuelve una URL absoluta HTTP/HTTPS a partir de una referencia potencialmente relativa,
     * tolerando rutas con espacios y URLs relativas al protocolo (`//cdn...`).
     * Preserva tokens internos `rhub-img:<id>` sin alterarlos.
     * Devuelve cadena vacía si el esquema no es seguro o no puede resolverse.
     */
    fun resolveUrl(baseUrl: String?, rawReference: String): String {
        val trimmed = rawReference.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith(DocumentFormatter.RHUB_IMAGE_SCHEME)) return trimmed

        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("data:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("vbscript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:")
        ) {
            return ""
        }

        val sanitizedRaw = encodeRawUrlWhitespace(trimmed)

        // Si ya es absoluta HTTP/HTTPS, validarla y normalizarla
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            sanitizedRaw.toHttpUrlOrNull()?.let { return it.toString() }
            return try {
                val uri = URI(sanitizedRaw)
                if (uri.scheme?.equals("http", true) == true || uri.scheme?.equals("https", true) == true) {
                    uri.toString()
                } else {
                    ""
                }
            } catch (_: Exception) {
                ""
            }
        }

        // Si no hay URL base válida, no podemos resolver rutas relativas ni //host
        val cleanBase = baseUrl?.trim().orEmpty()
        if (cleanBase.isEmpty()) return ""

        // OkHttp maneja correctamente rutas relativas, ../, ./, ?query, #frag y //host
        cleanBase.toHttpUrlOrNull()?.resolve(sanitizedRaw)?.let { return it.toString() }

        return try {
            val resolved = URI(encodeRawUrlWhitespace(cleanBase)).resolve(sanitizedRaw).toString()
            val scheme = resolved.substringBefore(':', missingDelimiterValue = "").lowercase(Locale.ROOT)
            if (scheme == "http" || scheme == "https") resolved else ""
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Divide un texto Markdown en bloques estructurados preservando encabezados,
     * bloques de código, tablas y extrayendo imágenes tanto independientes como inline.
     */
    fun splitStructuredBlocks(markdown: String): List<DocumentContentBlock> {
        if (markdown.isBlank()) return emptyList()
        val result = mutableListOf<DocumentContentBlock>()
        val lines = markdown.lines()
        var i = 0
        val paraBuffer = mutableListOf<String>()

        fun flushPara() {
            val text = paraBuffer.joinToString("\n").trim()
            if (text.isNotEmpty()) {
                result.add(DocumentContentBlock.Paragraph(text))
            }
            paraBuffer.clear()
        }

        fun emitLineWithPossibleImages(line: String) {
            val matches = MARKDOWN_IMAGE_REGEX.findAll(line).toList()
            if (matches.isEmpty()) {
                paraBuffer.add(line)
                return
            }

            var cursor = 0
            for (match in matches) {
                val before = line.substring(cursor, match.range.first)
                val cleanBefore = if (cursor == 0 && LIST_BULLET_PREFIX_REGEX.matches(before)) {
                    ""
                } else {
                    before.trim()
                }
                if (cleanBefore.isNotEmpty()) {
                    paraBuffer.add(cleanBefore)
                }
                flushPara()

                val alt = match.groupValues[1].trim()
                val rawRef = match.groupValues[2].ifBlank { match.groupValues[3] }.trim()
                val title = match.groupValues[4].ifBlank { match.groupValues[5] }
                    .trim()
                    .takeIf { it.isNotEmpty() }

                if (rawRef.isNotEmpty()) {
                    result.add(
                        DocumentContentBlock.ImageBlock(
                            alt = alt,
                            reference = rawRef,
                            title = title
                        )
                    )
                }
                cursor = match.range.last + 1
            }

            val after = line.substring(cursor).trim()
            if (after.isNotEmpty()) {
                paraBuffer.add(after)
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flushPara()
                    val lang = trimmed.removePrefix("```").trim()
                    val codeLines = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        codeLines.add(lines[i])
                        i++
                    }
                    result.add(DocumentContentBlock.Code(lang, codeLines.joinToString("\n")))
                }
                trimmed.startsWith("|") && trimmed.endsWith("|") -> {
                    flushPara()
                    val tableLines = mutableListOf<String>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) {
                        tableLines.add(lines[i].trim())
                        i++
                    }
                    result.add(DocumentContentBlock.TableBlock(tableLines))
                    continue
                }
                trimmed.startsWith("#### ") -> {
                    flushPara()
                    result.add(DocumentContentBlock.Heading(4, trimmed.removePrefix("#### ").trim()))
                }
                trimmed.startsWith("### ") -> {
                    flushPara()
                    result.add(DocumentContentBlock.Heading(3, trimmed.removePrefix("### ").trim()))
                }
                trimmed.startsWith("## ") -> {
                    flushPara()
                    result.add(DocumentContentBlock.Heading(2, trimmed.removePrefix("## ").trim()))
                }
                trimmed.isEmpty() -> flushPara()
                else -> emitLineWithPossibleImages(line)
            }
            i++
        }
        flushPara()
        return result
    }

    /**
     * Localiza el metadato [ExtractedImage] correspondiente a una referencia Markdown
     * (`rhub-img:<id>`, URL absoluta, URL relativa o `originalSrc`).
     */
    fun resolveImageForBlock(
        reference: String,
        sourceImages: List<ExtractedImage>,
        baseUrl: String? = null
    ): ExtractedImage? {
        val trimmed = reference.trim()
        if (trimmed.isEmpty() || sourceImages.isEmpty()) return null

        if (trimmed.startsWith(DocumentFormatter.RHUB_IMAGE_SCHEME)) {
            val id = trimmed.removePrefix(DocumentFormatter.RHUB_IMAGE_SCHEME).trim()
            return sourceImages.firstOrNull { it.id == id }
        }

        // 1. Coincidencia exacta por URL o src original
        sourceImages.firstOrNull { it.url == trimmed }?.let { return it }
        sourceImages.firstOrNull { it.originalSrc == trimmed }?.let { return it }

        // 2. Resolver referencia relativa frente a la URL base del documento
        val resolvedRef = resolveUrl(baseUrl, trimmed)
        if (resolvedRef.isNotEmpty()) {
            sourceImages.firstOrNull { it.url == resolvedRef }?.let { return it }
            val refWithoutFragment = resolvedRef.substringBefore('#')
            sourceImages.firstOrNull { it.url.substringBefore('#') == refWithoutFragment }?.let { return it }
            sourceImages.firstOrNull {
                val origResolved = it.originalSrc?.let { orig -> resolveUrl(baseUrl, orig) }.orEmpty()
                origResolved.isNotEmpty() && origResolved.substringBefore('#') == refWithoutFragment
            }?.let { return it }
        }

        return null
    }

    /**
     * Detecta si una línea pertenece al listado de imágenes del material complementario
     * (`- descripción — https://... [estado]`) para evitar mostrar URLs crudas como texto principal.
     */
    fun parseSupplementaryImageLine(line: String): SupplementaryImageRow? {
        val match = SUPPLEMENTARY_IMAGE_LINE_REGEX.matchEntire(line) ?: return null
        return SupplementaryImageRow(
            description = match.groupValues[1].trim(),
            url = match.groupValues[2].trim().takeIf { it.startsWith("http://") || it.startsWith("https://") },
            statusLabel = match.groupValues[3].trim()
        )
    }

    fun isSvgReference(url: String?, image: ExtractedImage? = null): Boolean {
        if (image?.isSvg == true) return true
        if (image?.mimeType?.equals("image/svg+xml", ignoreCase = true) == true) return true
        if (url.isNullOrBlank()) return false
        val clean = url.substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
        return clean.endsWith(".svg") || clean.endsWith(".svgz")
    }

    /**
     * Construye el texto accesible (`contentDescription`) para TalkBack y accesibilidad.
     * No debe usarse como sustituto visual permanente cuando la imagen sí se renderiza.
     */
    fun accessibleImageDescription(image: ExtractedImage?, fallbackAlt: String): String =
        image?.alt?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackAlt.trim().takeIf { it.isNotEmpty() }
            ?: image?.caption?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Imagen del documento"

    /**
     * Devuelve la URL HTTP/HTTPS segura y resuelta de una imagen si existe.
     */
    fun resolveRemoteHttpUrl(
        image: ExtractedImage?,
        fallbackReference: String,
        baseUrl: String? = null
    ): String? {
        val rawCandidate = image?.url?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackReference.trim().takeIf {
                it.isNotEmpty() && !it.startsWith(DocumentFormatter.RHUB_IMAGE_SCHEME)
            }
            ?: return null

        val resolved = resolveUrl(baseUrl, rawCandidate)
        return resolved.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    /**
     * Clave estable de deduplicación para evitar mostrar imágenes repetidas en `extraImages`,
     * diferenciando correctamente imágenes de distintas fuentes aunque compartan `img_1`.
     */
    fun imageDedupKey(image: ExtractedImage): String =
        "${image.id.ifBlank { "noid" }}|${image.url.ifBlank { image.localPath.orEmpty() }}"

    private fun encodeRawUrlWhitespace(raw: String): String =
        raw.replace(" ", "%20")
            .replace("\t", "%09")
            .replace("\n", "")
            .replace("\r", "")
}
