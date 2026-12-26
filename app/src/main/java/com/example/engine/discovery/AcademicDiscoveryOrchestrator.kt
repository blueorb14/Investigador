package com.example.engine.discovery

import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.AcademicSearchOutcome
import com.example.model.AcademicSearchProvider
import com.example.model.AcademicSearchRequest
import com.example.model.DiscoveryExecutionConfig
import com.example.model.DiscoverySessionResult
import com.example.model.ProviderExecutionSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Orquestador de descubrimiento académico que coordina exclusivamente
 * los proveedores configurados (Crossref y OpenAlex).
 *
 * - Bloquea cualquier llamada de red si `consentGranted == false`.
 * - Respeta los parámetros configurables de [DiscoveryExecutionConfig] sin
 *   imponer límites definitivos de producto (DEC-06 pendiente).
 * - Respeta `Retry-After` sin bucles agresivos de reintento.
 * - Conserva resultados parciales cuando uno de los proveedores falla.
 */
class AcademicDiscoveryOrchestrator(
    private val providers: List<AcademicSearchProvider>,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun discover(
        researchId: String,
        query: String,
        enabledProviders: Set<AcademicProviderId>,
        consentGranted: Boolean,
        config: DiscoveryExecutionConfig = DiscoveryExecutionConfig(),
        contactEmail: String? = null,
        onProviderProgress: (AcademicProviderId, String) -> Unit = { _, _ -> }
    ): DiscoverySessionResult {
        if (!consentGranted) {
            return DiscoverySessionResult.ConsentRequired
        }

        val cleanQuery = query.trim()
        val selectedProviders = providers.filter { it.providerId in enabledProviders }
        if (cleanQuery.isEmpty() || selectedProviders.isEmpty()) {
            return DiscoverySessionResult.Completed(
                candidates = emptyList(),
                providerSummaries = emptyList(),
                totalBytesReceived = 0L,
                elapsedMs = 0L
            )
        }

        val startedAt = clockMs()
        val totalBytes = AtomicLong(0L)
        val totalQueriesSent = AtomicLong(0L)
        val stopReason = AtomicReference<String?>(null)
        val cancelledFlag = AtomicBoolean(false)
        val semaphore = Semaphore(config.maxConcurrency.coerceAtLeast(1))

        val perProviderResults = coroutineScope {
            selectedProviders.map { provider ->
                async {
                    semaphore.withPermit {
                        fetchFromProvider(
                            provider = provider,
                            researchId = researchId,
                            query = cleanQuery,
                            config = config,
                            contactEmail = contactEmail,
                            startedAt = startedAt,
                            totalBytes = totalBytes,
                            totalQueriesSent = totalQueriesSent,
                            stopReason = stopReason,
                            cancelledFlag = cancelledFlag,
                            onProviderProgress = onProviderProgress
                        )
                    }
                }
            }.awaitAll()
        }

        val allRawCandidates = perProviderResults.flatMap { it.first }
        val summaries = perProviderResults.map { it.second }

        val deduplicator = CandidateDeduplicator(
            autoMergeThreshold = config.dedupAutoMergeThreshold,
            ambiguousThreshold = config.dedupAmbiguousThreshold
        )
        val dedupResult = deduplicator.deduplicate(allRawCandidates)
        val ranked = CandidateRanker.rank(cleanQuery, dedupResult.candidates)
        val capped = config.maxCandidatesPerSession?.let { ranked.take(it) } ?: ranked

        return DiscoverySessionResult.Completed(
            candidates = capped,
            providerSummaries = summaries,
            totalBytesReceived = totalBytes.get(),
            elapsedMs = (clockMs() - startedAt).coerceAtLeast(0L),
            stoppedByConfigReason = stopReason.get(),
            wasCancelled = cancelledFlag.get(),
            mergedDuplicatesCount = dedupResult.mergedDuplicatesCount,
            ambiguousDuplicatesCount = dedupResult.ambiguousDuplicatesCount
        )
    }

    private suspend fun fetchFromProvider(
        provider: AcademicSearchProvider,
        researchId: String,
        query: String,
        config: DiscoveryExecutionConfig,
        contactEmail: String?,
        startedAt: Long,
        totalBytes: AtomicLong,
        totalQueriesSent: AtomicLong,
        stopReason: AtomicReference<String?>,
        cancelledFlag: AtomicBoolean,
        onProviderProgress: (AcademicProviderId, String) -> Unit
    ): Pair<List<AcademicCandidate>, ProviderExecutionSummary> {
        val collected = mutableListOf<AcademicCandidate>()
        var pagesFetched = 0
        var providerBytes = 0L
        var errorMessage: String? = null
        var retryAfterSeconds: Long? = null
        var wasCancelled = false

        val maxPages = config.maxApiResultPagesPerProvider ?: 1
        var page = 1

        try {
            while (page <= maxPages) {
                currentCoroutineContext().ensureActive()

                val durationCap = config.maxSessionDurationMs
                if (durationCap != null && (clockMs() - startedAt) >= durationCap) {
                    stopReason.compareAndSet(null, "Se alcanzó el tiempo máximo configurado para la sesión.")
                    break
                }

                val bytesCap = config.maxDownloadBytesTotal
                if (bytesCap != null && totalBytes.get() >= bytesCap) {
                    stopReason.compareAndSet(null, "Se alcanzó el presupuesto de transferencia configurado.")
                    break
                }

                val queryCap = config.maxQueriesPerSession
                if (queryCap != null && totalQueriesSent.get() >= queryCap) {
                    stopReason.compareAndSet(null, "Se alcanzó el máximo de consultas configurado para la sesión.")
                    break
                }

                val candidateCap = config.maxCandidatesPerProvider
                if (candidateCap != null && collected.size >= candidateCap) {
                    break
                }

                onProviderProgress(
                    provider.providerId,
                    "Consultando ${provider.providerId.label} (página $page)…"
                )
                totalQueriesSent.incrementAndGet()

                val outcome = provider.search(
                    AcademicSearchRequest(
                        researchId = researchId,
                        query = query,
                        page = page,
                        resultsPerPage = config.resultsPerApiPage,
                        contactEmail = contactEmail
                    )
                )

                when (outcome) {
                    is AcademicSearchOutcome.Success -> {
                        pagesFetched++
                        providerBytes += outcome.bytesReceived
                        totalBytes.addAndGet(outcome.bytesReceived)
                        val remainingSlots = config.maxCandidatesPerProvider?.let {
                            (it - collected.size).coerceAtLeast(0)
                        }
                        val toAdd = if (remainingSlots != null) {
                            outcome.candidates.take(remainingSlots)
                        } else {
                            outcome.candidates
                        }
                        collected.addAll(toAdd)

                        if (!outcome.hasMorePages || outcome.candidates.isEmpty()) {
                            break
                        }
                        page++
                    }
                    is AcademicSearchOutcome.RateLimited -> {
                        retryAfterSeconds = outcome.retryAfterSeconds
                        errorMessage = outcome.message
                        // Respetar Retry-After: no reintentar en bucle dentro de la misma sesión
                        break
                    }
                    is AcademicSearchOutcome.AuthError -> {
                        errorMessage = outcome.message
                        break
                    }
                    is AcademicSearchOutcome.NetworkError -> {
                        errorMessage = outcome.message
                        break
                    }
                    is AcademicSearchOutcome.InvalidQuery -> {
                        errorMessage = outcome.reason
                        break
                    }
                    is AcademicSearchOutcome.Cancelled -> {
                        wasCancelled = true
                        cancelledFlag.set(true)
                        break
                    }
                }
            }
        } catch (_: CancellationException) {
            wasCancelled = true
            cancelledFlag.set(true)
        }

        return collected to ProviderExecutionSummary(
            provider = provider.providerId,
            candidatesFound = collected.size,
            pagesFetched = pagesFetched,
            bytesReceived = providerBytes,
            errorMessage = errorMessage,
            rateLimitedRetryAfterSeconds = retryAfterSeconds,
            wasCancelled = wasCancelled
        )
    }
}
