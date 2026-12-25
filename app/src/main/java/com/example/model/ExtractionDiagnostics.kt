package com.example.model

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi

enum class AuditDecision(val label: String) {
    KEPT("Conservado"),
    DISCARDED("Descartado"),
    UNPROCESSABLE("No procesable")
}

enum class LinkKind(val label: String) {
    EXTERNAL("Externo"),
    INTERNAL_REFERENCE("Referencia interna"),
    INTERNAL_SECTION("Sección interna"),
    NAVIGATION("Navegación")
}

@JsonClass(generateAdapter = true)
data class ElementAuditEntry(
    val elementType: String,
    val sectionPath: String = "Raíz del documento",
    val domSelector: String? = null,
    val decision: AuditDecision,
    val reason: String,
    val ruleId: String,
    val integrityStatus: String = "OK",
    val preview: String? = null
)

@JsonClass(generateAdapter = true)
data class TruncationInfo(
    val kind: String,
    val limitValue: Int,
    val omittedCount: Int? = null,
    val note: String
)

@JsonClass(generateAdapter = true)
data class ExtractedLink(
    val text: String,
    val url: String,
    val kind: LinkKind = LinkKind.EXTERNAL,
    val sectionPath: String? = null,
    val citationTargetId: String? = null,
    val resolvedTargetText: String? = null
)

enum class ImageDownloadStatus(val label: String) {
    DETECTED("Detectada (sin descargar)"),
    DOWNLOADED("Descargada localmente"),
    FAILED("Error al descargar"),
    UNSUPPORTED_FORMAT("Formato no compatible"),
    SKIPPED_LIMIT("Omitida por límite")
}

@JsonClass(generateAdapter = true)
data class ExtractedImage(
    val alt: String,
    val url: String,
    val id: String = "",
    val originalSrc: String? = null,
    val caption: String? = null,
    val title: String? = null,
    val srcset: String? = null,
    val sizes: String? = null,
    val loading: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val sourceType: String = "img",
    val isSvg: Boolean = false,
    val isLazyLoaded: Boolean = false,
    val sectionPath: String? = null,
    val hasAltText: Boolean = true,
    val mimeType: String? = null,
    val byteSize: Long? = null,
    val localPath: String? = null,
    val downloadStatus: ImageDownloadStatus = ImageDownloadStatus.DETECTED,
    val errorReason: String? = null
)

enum class TableSection {
    THEAD,
    TBODY,
    TFOOT
}

enum class TableCellAlign {
    START,
    CENTER,
    END
}

@JsonClass(generateAdapter = true)
data class TableCellData(
    val text: String,
    val isHeader: Boolean = false,
    val rowSpan: Int = 1,
    val colSpan: Int = 1,
    val align: TableCellAlign = TableCellAlign.START
)

@JsonClass(generateAdapter = true)
data class TableRowData(
    val section: TableSection = TableSection.TBODY,
    val cells: List<TableCellData> = emptyList()
)

@JsonClass(generateAdapter = true)
data class StructuredTable(
    val id: String = "",
    val caption: String? = null,
    val sectionPath: String? = null,
    val columnCount: Int = 0,
    val rowCount: Int = 0,
    val hasHeader: Boolean = false,
    val hasFooter: Boolean = false,
    val isNested: Boolean = false,
    val truncatedRows: Boolean = false,
    val rows: List<TableRowData> = emptyList()
)

/**
 * Diagnóstico real, verificable y auditable producido durante la extracción de una URL.
 *
 * Distingue explícitamente:
 * 1. Página accesible ([pageAccessible])
 * 2. Fuente identificada ([sourceIdentified])
 * 3. Contenido extraído ([extractedChars])
 * 4. Elementos conservados, descartados y no procesables ([auditEntries] + conteos)
 * 5. Integridad de extracción ([integrityState])
 * 6. Verificación factual ([factualVerificationState], nunca automática)
 *
 * Mantiene compatibilidad hacia atrás con registros JSON antiguos mediante valores por defecto.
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
    val extractedImages: List<ExtractedImage> = emptyList(),
    // --- Campos de auditoría estructural (0.2.1) ---
    val pageAccessible: Boolean = true,
    val sourceIdentified: Boolean = true,
    val integrityState: String = "NO_EVALUADA",
    val factualVerificationState: String = "NO_VERIFICADA",
    val rawBodyBytes: Int? = null,
    val downloadTruncated: Boolean = false,
    val linksTruncated: Boolean = false,
    val omittedLinksCount: Int = 0,
    val imagesTruncated: Boolean = false,
    val omittedImagesCount: Int = 0,
    val textTruncated: Boolean = false,
    val referenceLinksCount: Int = 0,
    val discardedLinksCount: Int = 0,
    val auditEntries: List<ElementAuditEntry> = emptyList(),
    val omittedAuditEntriesCount: Int = 0,
    val truncations: List<TruncationInfo> = emptyList(),
    // --- Estados reales de imágenes (0.2.1.2) ---
    val imagesDownloadedCount: Int = 0,
    val imagesFailedCount: Int = 0,
    // --- Modelo estructurado de tablas sin pérdida (0.2.1.3) ---
    val extractedTables: List<StructuredTable> = emptyList()
) {
    fun hasStructuredContent(): Boolean =
        headingsCount > 0 || paragraphsCount > 0 || listItemsCount > 0 ||
            codeBlocksCount > 0 || tablesCount > 0 || blockquotesCount > 0

    fun toJson(): String = DiagnosticsJson.adapter.toJson(this)

    companion object {
        const val MAX_AUDIT_ENTRIES = 120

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
