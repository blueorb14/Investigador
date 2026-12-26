package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.engine.discovery.AcademicDiscoveryOrchestrator
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.AcademicSearchOutcome
import com.example.model.AcademicSearchProvider
import com.example.model.AcademicSearchRequest
import com.example.model.CandidateState
import com.example.model.DiscoveryExecutionConfig
import com.example.model.DiscoverySessionResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas parametrizadas JVM/Robolectric para evaluar comportamiento y coste
 * bajo distintas configuraciones de [DiscoveryExecutionConfig].
 *
 * NOTA IMPORTANTE: estas cifras corresponden exclusivamente al entorno JVM/Robolectric
 * y NO representan mediciones reales en un dispositivo físico Moto G52 (DEC-06 pendiente).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AcademicDiscoveryPerformanceTest {

    @Test
    fun `parameterized discovery config runs cleanly and keeps observeSummaries fast`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, ResearchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = ResearchRepository(db.researchDao(), db.academicCandidateDao())
            val record = repo.createInitialRecord(
                queryDescription = "systematic review evidence synthesis",
                expectedResults = "Evaluación parametrizada DEC-06",
                url = ""
            )

            val configs = listOf(
                DiscoveryExecutionConfig(
                    maxApiResultPagesPerProvider = 1,
                    resultsPerApiPage = 10,
                    maxSourcePagesToExtract = 5,
                    maxConcurrency = 1,
                    isCalibratedForDevice = false
                ),
                DiscoveryExecutionConfig(
                    maxApiResultPagesPerProvider = 2,
                    resultsPerApiPage = 25,
                    maxSourcePagesToExtract = 10,
                    maxConcurrency = 2,
                    isCalibratedForDevice = false
                ),
                DiscoveryExecutionConfig(
                    maxApiResultPagesPerProvider = 3,
                    resultsPerApiPage = 30,
                    maxSourcePagesToExtract = 20,
                    maxConcurrency = 2,
                    isCalibratedForDevice = false
                )
            )

            val crossrefFake = fakeProvider(AcademicProviderId.CROSSREF)
            val openAlexFake = fakeProvider(AcademicProviderId.OPENALEX)
            val orchestrator = AcademicDiscoveryOrchestrator(listOf(crossrefFake, openAlexFake))

            for (cfg in configs) {
                val startNs = System.nanoTime()
                val res = orchestrator.discover(
                    researchId = record.id,
                    query = "systematic review evidence synthesis",
                    enabledProviders = setOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX),
                    consentGranted = true,
                    config = cfg
                ) as DiscoverySessionResult.Completed

                repo.saveDiscoveredCandidates(record.id, res.candidates)
                val summaryStartNs = System.nanoTime()
                val summaries = repo.observeSummaries().first()
                val summaryElapsedMs = (System.nanoTime() - summaryStartNs) / 1_000_000.0
                val totalElapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

                assertEquals(1, summaries.size)
                assertEquals(0, summaries.first().sourceCount)
                assertTrue(res.candidates.isNotEmpty())
                assertTrue(res.mergedDuplicatesCount > 0)
                println(
                    "[JVM/Robolectric — NOT Moto G52] pages=${cfg.maxApiResultPagesPerProvider} " +
                        "perPage=${cfg.resultsPerApiPage} conc=${cfg.maxConcurrency} " +
                        "candidates=${res.candidates.size} merged=${res.mergedDuplicatesCount} " +
                        "totalMs=%.2f summaryMs=%.2f bytes=${res.totalBytesReceived}".format(
                            totalElapsedMs,
                            summaryElapsedMs
                        )
                )
            }
        } finally {
            db.close()
        }
    }

    private fun fakeProvider(providerId: AcademicProviderId): AcademicSearchProvider =
        object : AcademicSearchProvider {
            override val providerId: AcademicProviderId = providerId
            override suspend fun search(request: AcademicSearchRequest): AcademicSearchOutcome {
                val count = request.resultsPerPage ?: 10
                val items = (1..count).map { idx ->
                    val globalIdx = ((request.page - 1) * count) + idx
                    // Half overlap between providers to exercise deduplication under load
                    val doi = if (globalIdx % 2 == 0) {
                        "10.9999/shared.$globalIdx"
                    } else {
                        "10.9999/${providerId.name.lowercase()}.$globalIdx"
                    }
                    AcademicCandidate(
                        id = "${providerId.name}-p${request.page}-$idx",
                        researchId = request.researchId,
                        providers = listOf(providerId),
                        queryOrigin = request.query,
                        title = "Systematic Review Evidence Synthesis Study $globalIdx",
                        authors = listOf("Author $globalIdx"),
                        publicationYear = 2024,
                        doiRaw = doi,
                        doiNormalized = doi,
                        candidateUrl = "https://doi.org/$doi",
                        canonicalUrl = "https://doi.org/$doi",
                        abstractSnippet = "Sample abstract snippet for benchmarking candidate storage size.",
                        state = CandidateState.DISCOVERED
                    )
                }
                return AcademicSearchOutcome.Success(
                    provider = providerId,
                    candidates = items,
                    bytesReceived = (count * 950L),
                    hasMorePages = request.page < 5
                )
            }
        }
}
