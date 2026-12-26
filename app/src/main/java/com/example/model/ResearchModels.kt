package com.example.model

enum class ResearchStatus(val label: String) {
    PENDING("Pendiente"),
    IN_PROGRESS("En proceso"),
    COMPLETED("Completada"),
    CANCELLED("Cancelada"),
    ERROR("Error");

    companion object {
        fun fromName(value: String?): ResearchStatus =
            entries.firstOrNull { it.name == value } ?: PENDING
    }
}

enum class SourceInputType(val label: String) {
    URL("URL"),
    DOCUMENT("Documento"),
    IMAGE("Imagen");

    companion object {
        fun fromName(value: String?): SourceInputType =
            entries.firstOrNull { it.name == value } ?: URL
    }
}

enum class SourceExtractionStatus(val label: String) {
    PENDING("Pendiente"),
    EXTRACTED("Extraída"),
    EMPTY_CONTENT("Contenido vacío"),
    REQUIRES_AUTH("Requiere autenticación"),
    BLOCKED_OR_PROTECTED("Protegida o restringida"),
    JS_REQUIRED("Requiere JavaScript"),
    HTTP_ERROR("Error HTTP"),
    NETWORK_ERROR("Error de conexión"),
    TIMEOUT("Tiempo de espera agotado"),
    INVALID_URL("URL no válida"),
    CANCELLED("Cancelada");

    companion object {
        fun fromName(value: String?): SourceExtractionStatus =
            entries.firstOrNull { it.name == value } ?: PENDING
    }
}

enum class VerificationStatus(val label: String) {
    EXTRACTED_ONLY("Solo extraída (no verificada)"),
    UNVERIFIED("Sin verificar"),
    USER_REVIEWED("Revisada por usuario");

    companion object {
        fun fromName(value: String?): VerificationStatus =
            entries.firstOrNull { it.name == value } ?: EXTRACTED_ONLY
    }
}

data class ResearchSource(
    val id: String,
    val researchId: String,
    val inputType: SourceInputType = SourceInputType.URL,
    val originalUrl: String,
    val finalUrl: String? = null,
    val title: String = "",
    val consultedAt: Long? = null,
    val httpStatusCode: Int? = null,
    val extractedContent: String = "",
    val extractionStatus: SourceExtractionStatus = SourceExtractionStatus.PENDING,
    val verificationStatus: VerificationStatus = VerificationStatus.EXTRACTED_ONLY,
    val errorDetail: String? = null,
    val localAttachmentPath: String? = null,
    val contentMimeType: String? = null,
    val diagnostics: ExtractionDiagnostics? = null
)

data class ResearchRecord(
    val id: String,
    val title: String,
    val queryDescription: String,
    val expectedResults: String,
    val createdAt: Long,
    val updatedAt: Long,
    val status: ResearchStatus,
    val progressPercent: Int = 0,
    val summary: String = "",
    val development: String = "",
    val supplementaryMaterial: String = "",
    val provisionalSynthesis: String = "",
    val errorMessage: String? = null,
    val importedFrom: String? = null,
    val sources: List<ResearchSource> = emptyList()
)

/**
 * Proyección ligera de una investigación para listados, métricas y filtros.
 * No incluye contenido extraído, desarrollo ni diagnósticos de extracción,
 * y deliberadamente no ofrece conversión a [ResearchRecord] para evitar
 * sobrescrituras parciales en la base de datos.
 */
data class ResearchSummary(
    val id: String,
    val title: String,
    val queryDescription: String,
    val summary: String = "",
    val updatedAt: Long,
    val status: ResearchStatus,
    val progressPercent: Int = 0,
    val importedFrom: String? = null,
    val sourceCount: Int = 0,
    val primarySourceUrl: String? = null,
    val sourceUrls: List<String> = emptyList()
) {
    fun matchesFilter(query: String, statusFilter: ResearchStatus?): Boolean {
        val matchesStatus = statusFilter == null || status == statusFilter
        val q = query.trim().lowercase()
        val matchesQuery = q.isEmpty() ||
            title.lowercase().contains(q) ||
            queryDescription.lowercase().contains(q) ||
            sourceUrls.any { it.lowercase().contains(q) }
        return matchesStatus && matchesQuery
    }
}
