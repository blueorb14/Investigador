package com.example.io

import com.example.model.ExtractionDiagnostics
import com.squareup.moshi.JsonClass

/**
 * Esquema documentado del archivo manifest.json incluido en paquetes .rhub (v1.0).
 * Diseñado para ampliarse en futuras versiones sin romper compatibilidad.
 */
@JsonClass(generateAdapter = true)
data class RhubManifest(
    val format: String = "RHUB",
    val formatVersion: String = "1.0",
    val appVersion: String,
    val appPublicVersion: String,
    val researchId: String,
    val title: String,
    val queryDescription: String,
    val expectedResults: String,
    val status: String,
    val progressPercent: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val exportedAt: Long,
    val summary: String,
    val development: String,
    val supplementaryMaterial: String,
    val provisionalSynthesis: String,
    val errorMessage: String? = null,
    val importedFrom: String? = null,
    val sourceCount: Int,
    val sections: List<String> = listOf(
        "Resumen breve",
        "Fuentes",
        "Desarrollo",
        "Material complementario",
        "Síntesis final provisional"
    ),
    val entries: RhubEntriesIndex = RhubEntriesIndex(),
    val futureExtensions: List<String> = listOf(
        "images/",
        "tables/",
        "code/",
        "attachments/",
        "history/"
    )
)

@JsonClass(generateAdapter = true)
data class RhubEntriesIndex(
    val manifest: String = "manifest.json",
    val documentMarkdown: String = "investigation.md",
    val sources: String = "sources.json",
    val metadataDir: String = "metadata/"
)

@JsonClass(generateAdapter = true)
data class RhubSourceEntry(
    val id: String,
    val inputType: String,
    val originalUrl: String,
    val finalUrl: String? = null,
    val title: String = "",
    val consultedAt: Long? = null,
    val httpStatusCode: Int? = null,
    val extractedContent: String = "",
    val extractionStatus: String,
    val verificationStatus: String,
    val errorDetail: String? = null,
    val localAttachmentPath: String? = null,
    val contentMimeType: String? = null,
    val diagnostics: ExtractionDiagnostics? = null
)

@JsonClass(generateAdapter = true)
data class RhubSourcesDocument(
    val formatVersion: String = "1.0",
    val verificationNotice: String =
        "Las fuentes descargadas no se consideran verificadas automáticamente.",
    val sources: List<RhubSourceEntry>
)

@JsonClass(generateAdapter = true)
data class RhubMetadataInfo(
    val generator: String = "Research Hub",
    val fullVersion: String,
    val publicVersion: String,
    val exportedAtIso: String,
    val notes: String = "Archivo contenedor .rhub basado en ZIP estándar."
)
