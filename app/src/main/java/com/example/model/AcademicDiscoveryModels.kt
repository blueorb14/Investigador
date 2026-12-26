package com.example.model

import com.squareup.moshi.JsonClass

enum class AcademicProviderId(val label: String) {
    CROSSREF("Crossref"),
    OPENALEX("OpenAlex");

    companion object {
        fun fromName(value: String?): AcademicProviderId? =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

/**
 * Estado propio del ciclo de vida de un candidato académico en la tabla `academic_candidates`.
 *
 * Mantiene [DISCOVERED] separado de [VerificationStatus] para preservar compatibilidad
 * con `sources` y archivos `.rhub` existentes sin renombrar estados previos.
 */
enum class CandidateState(val label: String) {
    DISCOVERED("Descubierta (sin extraer)"),
    SELECTED("Seleccionada"),
    DISMISSED("Descartada"),
    PROMOTED_TO_SOURCE("Promovida a fuente");

    companion object {
        fun fromName(value: String?): CandidateState =
            entries.firstOrNull { it.name == value } ?: DISCOVERED
    }
}

@JsonClass(generateAdapter = true)
data class RelevanceFactor(
    val key: String,
    val label: String,
    val weight: Double,
    val detail: String
)

/**
 * Resultado candidato devuelto por Crossref u OpenAlex.
 *
 * La puntuación [relevanceScore] es una ayuda heurística y explicable de ordenación;
 * nunca representa veracidad ni verificación factual.
 */
data class AcademicCandidate(
    val id: String,
    val researchId: String,
    val providers: List<AcademicProviderId>,
    val queryOrigin: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val publicationYear: Int? = null,
    val venueOrJournal: String? = null,
    val doiRaw: String? = null,
    val doiNormalized: String? = null,
    val candidateUrl: String? = null,
    val canonicalUrl: String? = null,
    val abstractSnippet: String? = null,
    val relevanceScore: Double = 0.0,
    val relevanceFactors: List<RelevanceFactor> = emptyList(),
    val state: CandidateState = CandidateState.DISCOVERED,
    val possibleDuplicateOf: String? = null,
    val promotedSourceId: String? = null,
    val discoveredAt: Long = System.currentTimeMillis()
)

/**
 * Parámetros configurables de ejecución del descubrimiento académico.
 *
 * DEC-06 permanece pendiente de calibración tras pruebas empíricas de rendimiento:
 * esta clase no fija límites definitivos de producto y diferencia explícitamente
 * entre páginas paginadas de API y páginas web destino a extraer.
 */
data class DiscoveryExecutionConfig(
    val maxQueriesPerSession: Int? = null,
    val maxApiResultPagesPerProvider: Int? = null,
    val resultsPerApiPage: Int? = null,
    val maxCandidatesPerProvider: Int? = null,
    val maxCandidatesPerSession: Int? = null,
    val maxSourcePagesToExtract: Int? = null,
    val maxSessionDurationMs: Long? = null,
    val maxDownloadBytesTotal: Long? = null,
    val maxConcurrency: Int = 1,
    val dedupAutoMergeThreshold: Double = EXPERIMENTAL_AUTO_MERGE_THRESHOLD,
    val dedupAmbiguousThreshold: Double = EXPERIMENTAL_AMBIGUOUS_THRESHOLD,
    val isCalibratedForDevice: Boolean = false
) {
    init {
        maxQueriesPerSession?.let { require(it > 0) { "maxQueriesPerSession debe ser > 0." } }
        maxApiResultPagesPerProvider?.let { require(it > 0) { "maxApiResultPagesPerProvider debe ser > 0." } }
        resultsPerApiPage?.let { require(it > 0) { "resultsPerApiPage debe ser > 0." } }
        maxCandidatesPerProvider?.let { require(it > 0) { "maxCandidatesPerProvider debe ser > 0." } }
        maxCandidatesPerSession?.let { require(it > 0) { "maxCandidatesPerSession debe ser > 0." } }
        maxSourcePagesToExtract?.let { require(it > 0) { "maxSourcePagesToExtract debe ser > 0." } }
        maxSessionDurationMs?.let { require(it > 0L) { "maxSessionDurationMs debe ser > 0." } }
        maxDownloadBytesTotal?.let { require(it > 0L) { "maxDownloadBytesTotal debe ser > 0." } }
        require(maxConcurrency > 0) { "maxConcurrency debe ser > 0." }
        require(dedupAmbiguousThreshold in 0.0..1.0) { "dedupAmbiguousThreshold debe estar entre 0.0 y 1.0." }
        require(dedupAutoMergeThreshold in 0.0..1.0) { "dedupAutoMergeThreshold debe estar entre 0.0 y 1.0." }
        require(dedupAmbiguousThreshold <= dedupAutoMergeThreshold) {
            "dedupAmbiguousThreshold no puede superar a dedupAutoMergeThreshold."
        }
    }

    companion object {
        /** Valores experimentales configurables; no son garantías de identidad. */
        const val EXPERIMENTAL_AUTO_MERGE_THRESHOLD = 0.90
        const val EXPERIMENTAL_AMBIGUOUS_THRESHOLD = 0.75
    }
}

data class AcademicQuotaInfo(
    val rateLimitLimit: String? = null,
    val rateLimitInterval: String? = null,
    val remainingUsd: String? = null,
    val limitUsd: String? = null,
    val retryAfterSeconds: Long? = null
)

data class AcademicSearchRequest(
    val researchId: String,
    val query: String,
    val page: Int = 1,
    val resultsPerPage: Int? = null,
    val contactEmail: String? = null
)

/**
 * Configuración de endpoint desacoplada para permitir un futuro proxy HTTPS propio (DEC-04)
 * sin modificar dominio, persistencia ni interfaz.
 */
data class AcademicProviderEndpointConfig(
    val baseUrl: String,
    val requiresHttps: Boolean = true,
    val sendApiKeyAsQueryParam: Boolean = false
)

sealed class AcademicSearchOutcome {
    data class Success(
        val provider: AcademicProviderId,
        val candidates: List<AcademicCandidate>,
        val bytesReceived: Long,
        val hasMorePages: Boolean,
        val quota: AcademicQuotaInfo? = null
    ) : AcademicSearchOutcome()

    data class RateLimited(
        val provider: AcademicProviderId,
        val retryAfterSeconds: Long?,
        val quota: AcademicQuotaInfo? = null,
        val message: String
    ) : AcademicSearchOutcome()

    data class AuthError(
        val provider: AcademicProviderId,
        val httpCode: Int,
        val message: String
    ) : AcademicSearchOutcome()

    data class NetworkError(
        val provider: AcademicProviderId,
        val httpCode: Int? = null,
        val message: String
    ) : AcademicSearchOutcome()

    data class Cancelled(
        val provider: AcademicProviderId
    ) : AcademicSearchOutcome()

    data class InvalidQuery(
        val provider: AcademicProviderId,
        val reason: String
    ) : AcademicSearchOutcome()
}

interface AcademicSearchProvider {
    val providerId: AcademicProviderId
    suspend fun search(request: AcademicSearchRequest): AcademicSearchOutcome
}

data class ProviderExecutionSummary(
    val provider: AcademicProviderId,
    val candidatesFound: Int,
    val pagesFetched: Int,
    val bytesReceived: Long,
    val errorMessage: String? = null,
    val rateLimitedRetryAfterSeconds: Long? = null,
    val wasCancelled: Boolean = false
)

sealed class DiscoverySessionResult {
    data object ConsentRequired : DiscoverySessionResult()

    data class Completed(
        val candidates: List<AcademicCandidate>,
        val providerSummaries: List<ProviderExecutionSummary>,
        val totalBytesReceived: Long,
        val elapsedMs: Long,
        val stoppedByConfigReason: String? = null,
        val wasCancelled: Boolean = false,
        val mergedDuplicatesCount: Int = 0,
        val ambiguousDuplicatesCount: Int = 0
    ) : DiscoverySessionResult()
}
