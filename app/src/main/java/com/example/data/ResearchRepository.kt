package com.example.data

import com.example.model.AcademicCandidate
import com.example.model.CandidateState
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.ResearchSummary
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

class ResearchRepository(
    private val dao: ResearchDao,
    private val candidateDao: AcademicCandidateDao? = null
) {

    fun observeAll(): Flow<List<ResearchRecord>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeSummaries(): Flow<List<ResearchSummary>> =
        dao.observeSummaryRows().map { rows -> rows.toSummaries() }

    fun observeById(id: String): Flow<ResearchRecord?> =
        dao.observeById(id).map { it?.toDomain() }

    suspend fun getById(id: String): ResearchRecord? =
        dao.getById(id)?.toDomain()

    suspend fun save(record: ResearchRecord) {
        dao.upsertWithSources(
            research = record.toEntity(),
            sources = record.sources.map { it.toEntity() }
        )
    }

    suspend fun updateTaskState(
        id: String,
        status: ResearchStatus,
        progressPercent: Int,
        errorMessage: String? = null
    ) {
        dao.updateTaskState(
            id = id,
            status = status.name,
            progress = progressPercent.coerceIn(0, 100),
            errorMessage = errorMessage,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun updateMetadata(
        id: String,
        title: String,
        queryDescription: String,
        expectedResults: String,
        summary: String,
        development: String,
        supplementaryMaterial: String,
        provisionalSynthesis: String
    ) {
        val current = getById(id) ?: return
        save(
            current.copy(
                title = title.trim().ifEmpty { current.title },
                queryDescription = queryDescription.trim(),
                expectedResults = expectedResults.trim(),
                summary = summary.trim(),
                development = development.trim(),
                supplementaryMaterial = supplementaryMaterial.trim(),
                provisionalSynthesis = provisionalSynthesis.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteById(id: String) {
        dao.deleteResearchById(id)
    }

    suspend fun createInitialRecord(
        queryDescription: String,
        expectedResults: String,
        url: String
    ): ResearchRecord {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val cleanQuery = queryDescription.trim()
        val cleanUrl = url.trim()
        val title = cleanQuery.lineSequence().firstOrNull()?.take(80)?.trim().orEmpty()
            .ifEmpty { "Investigación sin título" }

        val sources = if (cleanUrl.isNotEmpty()) {
            listOf(
                ResearchSource(
                    id = UUID.randomUUID().toString(),
                    researchId = id,
                    originalUrl = cleanUrl,
                    title = "",
                    extractionStatus = SourceExtractionStatus.PENDING,
                    verificationStatus = VerificationStatus.UNVERIFIED
                )
            )
        } else {
            emptyList()
        }

        val initialRecord = ResearchRecord(
            id = id,
            title = title,
            queryDescription = cleanQuery,
            expectedResults = expectedResults.trim(),
            createdAt = now,
            updatedAt = now,
            status = if (sources.isNotEmpty()) ResearchStatus.PENDING else ResearchStatus.COMPLETED,
            progressPercent = if (sources.isNotEmpty()) 0 else 100,
            summary = if (sources.isNotEmpty()) {
                "Investigación creada con URL pendiente de extracción."
            } else {
                "Investigación guardada localmente sin fuente URL asociada."
            },
            development = "",
            supplementaryMaterial = "",
            provisionalSynthesis = if (sources.isNotEmpty()) {
                "Síntesis provisional pendiente de resultados de extracción."
            } else {
                "Síntesis provisional: aún no se han incorporado fuentes extraídas para contrastar."
            },
            sources = sources
        )
        save(initialRecord)
        return initialRecord
    }

    fun observeCandidates(researchId: String): Flow<List<AcademicCandidate>> {
        val cDao = candidateDao ?: return flowOf(emptyList())
        return cDao.observeByResearchId(researchId).map { list -> list.map { it.toDomain() } }
    }

    suspend fun getCandidates(researchId: String): List<AcademicCandidate> {
        val cDao = candidateDao ?: return emptyList()
        return cDao.getByResearchId(researchId).map { it.toDomain() }
    }

    suspend fun saveDiscoveredCandidates(researchId: String, candidates: List<AcademicCandidate>) {
        val cDao = candidateDao ?: return
        cDao.replaceUnpromotedCandidates(
            researchId = researchId,
            newCandidates = candidates.map { it.copy(researchId = researchId).toEntity() }
        )
    }

    suspend fun updateCandidateState(candidateId: String, state: CandidateState) {
        candidateDao?.updateState(candidateId, state.name)
    }

    suspend fun deleteDismissedCandidates(researchId: String) {
        candidateDao?.deleteDismissedByResearchId(researchId)
    }

    /**
     * Promueve explícitamente un candidato académico a la tabla `sources`.
     *
     * La fuente promovida se crea siempre como [VerificationStatus.UNVERIFIED]
     * (nunca `USER_REVIEWED` automáticamente). Solo pasará a `EXTRACTED_ONLY`
     * tras una extracción real con `UrlExtractor`.
     */
    suspend fun promoteCandidateToSource(candidateId: String): ResearchSource? {
        val cDao = candidateDao ?: return null
        val entity = cDao.getById(candidateId) ?: return null
        val candidate = entity.toDomain()
        val targetUrl = candidate.canonicalUrl
            ?: candidate.candidateUrl
            ?: candidate.doiNormalized?.let { "https://doi.org/$it" }
            ?: return null

        val source = ResearchSource(
            id = UUID.randomUUID().toString(),
            researchId = candidate.researchId,
            originalUrl = targetUrl,
            title = candidate.title,
            extractionStatus = SourceExtractionStatus.PENDING,
            verificationStatus = VerificationStatus.UNVERIFIED
        )
        val promoted = cDao.promoteToSource(
            candidateId = candidate.id,
            source = source.toEntity(),
            promotedStateName = CandidateState.PROMOTED_TO_SOURCE.name,
            updatedAt = System.currentTimeMillis()
        )
        return if (promoted) source else null
    }
}
