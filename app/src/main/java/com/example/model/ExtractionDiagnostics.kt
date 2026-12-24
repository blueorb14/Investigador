package com.example.model

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi

@JsonClass(generateAdapter = true)
data class ExtractedLink(
    val text: String,
    val url: String
)

@JsonClass(generateAdapter = true)
data class ExtractedImage(
    val alt: String,
    val url: String,
    val caption: String? = null
)

/**
 * Diagnóstico real y verificable producido durante la extracción de una URL.
 * No incluye porcentajes ni puntuaciones artificiales de calidad.
 */
@JsonClass(generateAdapter = true)
data class ExtractionDiagnostics(
    val contentSourceKind: String = "Página general",
    val selectedContainer: String = "body",
    val headingsCount: Int = 0,
    val paragraphsCount: Int = 0,
    val listItemsCount: Int = 0,
    val codeBlocksCount: Int = 0,
    val tablesCount: Int = 0,
    val blockquotesCount: Int = 0,
    val relevantLinksCount: Int = 0,
    val imagesWithAltCount: Int = 0,
    val discardedElementsCount: Int = 0,
    val unprocessedElementsCount: Int = 0,
    val extractedChars: Int = 0,
    val potentiallyIncomplete: Boolean = false,
    val requiresDynamicJs: Boolean = false,
    val warnings: List<String> = emptyList(),
    val unprocessedNotes: List<String> = emptyList(),
    val discardedCategories: List<String> = emptyList(),
    val extractedLinks: List<ExtractedLink> = emptyList(),
    val extractedImages: List<ExtractedImage> = emptyList()
) {
    fun hasStructuredContent(): Boolean =
        headingsCount > 0 || paragraphsCount > 0 || listItemsCount > 0 ||
            codeBlocksCount > 0 || tablesCount > 0 || blockquotesCount > 0

    fun toJson(): String = DiagnosticsJson.adapter.toJson(this)

    companion object {
        fun fromJson(json: String?): ExtractionDiagnostics? {
            if (json.isNullOrBlank()) return null
            return try {
                DiagnosticsJson.adapter.fromJson(json)
            } catch (_: Exception) {
                null
            }
        }
    }
}

private object DiagnosticsJson {
    private val moshi: Moshi = Moshi.Builder().build()
    val adapter = moshi.adapter(ExtractionDiagnostics::class.java)
}
