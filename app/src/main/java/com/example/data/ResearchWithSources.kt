package com.example.data

import androidx.room.Embedded
import androidx.room.Relation
import com.example.model.ExtractionDiagnostics
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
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
