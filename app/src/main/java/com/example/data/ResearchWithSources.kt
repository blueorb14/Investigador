package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Relation
import com.example.model.ExtractionDiagnostics
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.ResearchSummary
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus

data class ResearchWithSources(
    @Embedded val research: ResearchEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "research_id"
    )
    val sources: List<SourceEntity>
) {
    fun toDomain(): ResearchRecord = ResearchRecord(
        id = research.id,
        title = research.title,
        queryDescription = research.queryDescription,
        expectedResults = research.expectedResults,
        createdAt = research.createdAt,
        updatedAt = research.updatedAt,
        status = ResearchStatus.fromName(research.status),
        progressPercent = research.progressPercent,
        summary = research.summary,
        development = research.development,
        supplementaryMaterial = research.supplementaryMaterial,
        provisionalSynthesis = research.provisionalSynthesis,
        errorMessage = research.errorMessage,
        importedFrom = research.importedFrom,
        sources = sources.map { it.toDomain() }
    )
}

fun SourceEntity.toDomain(): ResearchSource = ResearchSource(
    id = id,
    researchId = researchId,
    inputType = SourceInputType.fromName(inputType),
    originalUrl = originalUrl,
    finalUrl = finalUrl,
    title = title,
    consultedAt = consultedAt,
    httpStatusCode = httpStatusCode,
    extractedContent = extractedContent,
    extractionStatus = SourceExtractionStatus.fromName(extractionStatus),
    verificationStatus = VerificationStatus.fromName(verificationStatus),
    errorDetail = errorDetail,
    localAttachmentPath = localAttachmentPath,
    contentMimeType = contentMimeType,
    diagnostics = ExtractionDiagnostics.fromJson(extractionDiagnosticsJson)
)

fun ResearchRecord.toEntity(): ResearchEntity = ResearchEntity(
    id = id,
    title = title,
    queryDescription = queryDescription,
    expectedResults = expectedResults,
    createdAt = createdAt,
    updatedAt = updatedAt,
    status = status.name,
    progressPercent = progressPercent,
    summary = summary,
    development = development,
    supplementaryMaterial = supplementaryMaterial,
    provisionalSynthesis = provisionalSynthesis,
    errorMessage = errorMessage,
    importedFrom = importedFrom
)

fun ResearchSource.toEntity(): SourceEntity = SourceEntity(
    id = id,
    researchId = researchId,
    inputType = inputType.name,
    originalUrl = originalUrl,
    finalUrl = finalUrl,
    title = title,
    consultedAt = consultedAt,
    httpStatusCode = httpStatusCode,
    extractedContent = extractedContent,
    extractionStatus = extractionStatus.name,
    verificationStatus = verificationStatus.name,
    errorDetail = errorDetail,
    localAttachmentPath = localAttachmentPath,
    contentMimeType = contentMimeType,
    extractionDiagnosticsJson = diagnostics?.toJson()
)

/**
 * Fila plana devuelta por la consulta ligera LEFT JOIN de [ResearchDao.observeSummaryRows].
 * Omite explícitamente extracted_content y extraction_diagnostics_json desde SQL.
 */
data class ResearchSummaryJoinRow(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "query_description")
    val queryDescription: String,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "progress_percent")
    val progressPercent: Int,
    @ColumnInfo(name = "imported_from")
    val importedFrom: String?,
    @ColumnInfo(name = "source_url")
    val sourceUrl: String?
)

fun List<ResearchSummaryJoinRow>.toSummaries(): List<ResearchSummary> {
    if (isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<ResearchSummaryJoinRow>>()
    for (row in this) {
        grouped.getOrPut(row.id) { mutableListOf() }.add(row)
    }
    return grouped.values.map { rows ->
        val first = rows.first()
        val urls = rows.mapNotNull { it.sourceUrl }
        ResearchSummary(
            id = first.id,
            title = first.title,
            queryDescription = first.queryDescription,
            summary = first.summary,
            updatedAt = first.updatedAt,
            status = ResearchStatus.fromName(first.status),
            progressPercent = first.progressPercent,
            importedFrom = first.importedFrom,
            sourceCount = urls.size,
            primarySourceUrl = urls.firstOrNull(),
            sourceUrls = urls
        )
    }
}
