package com.example

import com.example.engine.discovery.CandidateDeduplicator
import com.example.engine.discovery.CandidateNormalizer
import com.example.engine.discovery.CandidateRanker
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.CandidateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicDeduplicationAndRankingTest {

    @Test
    fun `canonicalizeUrl strips explicit tracking params and preserves resource identifiers`() {
        val url = "HTTPS://Example.ORG:443/article/?utm_source=twitter&version=2&fbclid=abc&id=42#section"
        val canonical = CandidateNormalizer.canonicalizeUrl(url)
        assertEquals("https://example.org/article?id=42&version=2", canonical)

        val v1 = CandidateNormalizer.canonicalizeUrl("https://example.org/paper?v=1&utm_campaign=x")
        val v2 = CandidateNormalizer.canonicalizeUrl("https://example.org/paper?v=2&utm_campaign=y")
        assertTrue(v1 != v2)

        assertNull(CandidateNormalizer.canonicalizeUrl("http://127.0.0.1/secret"))
        assertNull(CandidateNormalizer.canonicalizeUrl("https://user:pass@example.org/paper"))
    }

    @Test
    fun `deduplicator merges exact DOI and preserves complementary metadata across providers`() {
        val c1 = candidate(
            id = "c1",
            provider = AcademicProviderId.CROSSREF,
            title = "Android Room Optimization",
            doiRaw = "https://doi.org/10.1000/XYZ.2024",
            abstractSnippet = null,
            url = "https://publisher.example/a"
        )
        val c2 = candidate(
            id = "c2",
            provider = AcademicProviderId.OPENALEX,
            title = "Android Room Optimization",
            doiRaw = "doi:10.1000/xyz.2024",
            abstractSnippet = "Detailed abstract from OpenAlex.",
            url = "https://openalex.org/W123"
        )

        val result = CandidateDeduplicator().deduplicate(listOf(c1, c2))
        assertEquals(1, result.candidates.size)
        assertEquals(1, result.mergedDuplicatesCount)
        assertEquals(0, result.ambiguousDuplicatesCount)
        val merged = result.candidates.first()
        assertEquals(setOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX), merged.providers.toSet())
        assertEquals("Detailed abstract from OpenAlex.", merged.abstractSnippet)
    }

    @Test
    fun `deduplicator merges normalized title with exact year and blocks false positives`() {
        val exactTitleA = candidate(
            id = "a",
            provider = AcademicProviderId.CROSSREF,
            title = "Evaluación sistemática de seguridad en redes móviles",
            authors = listOf("María Pérez"),
            year = 2025,
            url = "https://publisher-a.example/item1"
        )
        val exactTitleB = candidate(
            id = "b",
            provider = AcademicProviderId.OPENALEX,
            title = "Evaluacion sistematica de seguridad en redes moviles!",
            authors = listOf("Perez, Maria"),
            year = 2025,
            url = "https://publisher-b.example/item2"
        )

        val mergedResult = CandidateDeduplicator().deduplicate(listOf(exactTitleA, exactTitleB))
        assertEquals(1, mergedResult.candidates.size)
        assertEquals(1, mergedResult.mergedDuplicatesCount)

        // Different year must NOT merge
        val diffYear = exactTitleB.copy(id = "c", publicationYear = 2024)
        val diffYearResult = CandidateDeduplicator().deduplicate(listOf(exactTitleA, diffYear))
        assertEquals(2, diffYearResult.candidates.size)
        assertEquals(0, diffYearResult.mergedDuplicatesCount)

        // Missing year must NOT auto-merge (flagged ambiguous)
        val missingYear = exactTitleB.copy(id = "d", publicationYear = null)
        val missingYearResult = CandidateDeduplicator().deduplicate(listOf(exactTitleA, missingYear))
        assertEquals(2, missingYearResult.candidates.size)
        assertEquals(0, missingYearResult.mergedDuplicatesCount)
        assertEquals("a", missingYearResult.candidates[1].possibleDuplicateOf)

        // Conflicting first author must NOT auto-merge (flagged ambiguous)
        val diffAuthor = exactTitleB.copy(id = "e", authors = listOf("Carlos Gómez"))
        val diffAuthorResult = CandidateDeduplicator().deduplicate(listOf(exactTitleA, diffAuthor))
        assertEquals(2, diffAuthorResult.candidates.size)
        assertEquals("a", diffAuthorResult.candidates[1].possibleDuplicateOf)

        // Parts, versions and errata must NOT merge
        val part1 = candidate("p1", AcademicProviderId.CROSSREF, "Security Analysis of Protocols Part 1", year = 2025, url = "https://ex.org/p1")
        val part2 = candidate("p2", AcademicProviderId.OPENALEX, "Security Analysis of Protocols Part 2", year = 2025, url = "https://ex.org/p2")
        val erratum = candidate("err", AcademicProviderId.OPENALEX, "Erratum: Security Analysis of Protocols Part 1", year = 2025, url = "https://ex.org/err")
        val diffRes = CandidateDeduplicator().deduplicate(listOf(part1, part2, erratum))
        assertEquals(3, diffRes.candidates.size)
        assertEquals(0, diffRes.mergedDuplicatesCount)

        // Generic short title must NOT auto-merge
        val gen1 = candidate("g1", AcademicProviderId.CROSSREF, "Editorial", year = 2025, url = "https://ex.org/g1")
        val gen2 = candidate("g2", AcademicProviderId.OPENALEX, "Editorial", year = 2025, url = "https://ex.org/g2")
        val genRes = CandidateDeduplicator().deduplicate(listOf(gen1, gen2))
        assertEquals(2, genRes.candidates.size)
        assertEquals(0, genRes.mergedDuplicatesCount)
    }

    @Test
    fun `ambiguous jaccard band marks possibleDuplicateOf without silent merging`() {
        // 8 shared tokens / 10 union tokens = 0.80 (within 0.75..0.90)
        val c1 = candidate(
            id = "amb-1",
            provider = AcademicProviderId.CROSSREF,
            title = "machine learning methods for clinical diagnostic imaging systems alpha",
            year = 2024,
            url = "https://ex.org/amb1"
        )
        val c2 = candidate(
            id = "amb-2",
            provider = AcademicProviderId.OPENALEX,
            title = "machine learning methods for clinical diagnostic imaging systems beta",
            year = 2024,
            url = "https://ex.org/amb2"
        )

        val res = CandidateDeduplicator(autoMergeThreshold = 0.90, ambiguousThreshold = 0.75)
            .deduplicate(listOf(c1, c2))
        assertEquals(2, res.candidates.size)
        assertEquals(0, res.mergedDuplicatesCount)
        assertEquals(1, res.ambiguousDuplicatesCount)
        assertNotNull(res.candidates[1].possibleDuplicateOf)
        assertEquals("amb-1", res.candidates[1].possibleDuplicateOf)
    }

    @Test
    fun `ranker is deterministic and records explainable factors`() {
        val strong = candidate(
            id = "r1",
            provider = AcademicProviderId.CROSSREF,
            title = "Android Room Query Optimization",
            doiRaw = "10.1000/room.2025",
            abstractSnippet = "Detailed study on Android Room optimization.",
            year = 2025,
            url = "https://ex.org/r1"
        ).copy(providers = listOf(AcademicProviderId.CROSSREF, AcademicProviderId.OPENALEX))

        val weak = candidate(
            id = "r2",
            provider = AcademicProviderId.CROSSREF,
            title = "Unrelated Botanical Survey",
            year = 2022,
            url = "https://ex.org/r2"
        )

        val ranked = CandidateRanker.rank("Android Room optimization", listOf(weak, strong))
        assertEquals("r1", ranked.first().id)
        assertTrue(ranked.first().relevanceScore > ranked.last().relevanceScore)
        assertTrue(ranked.first().relevanceFactors.any { it.key == "multi_provider" })
        assertTrue(ranked.first().relevanceFactors.any { it.key == "has_doi" })
        assertEquals(CandidateState.DISCOVERED, ranked.first().state)
    }

    private fun candidate(
        id: String,
        provider: AcademicProviderId,
        title: String,
        authors: List<String> = emptyList(),
        year: Int? = 2024,
        doiRaw: String? = null,
        abstractSnippet: String? = null,
        url: String? = null
    ): AcademicCandidate = AcademicCandidate(
        id = id,
        researchId = "res-1",
        providers = listOf(provider),
        queryOrigin = "test",
        title = title,
        authors = authors,
        publicationYear = year,
        doiRaw = doiRaw,
        doiNormalized = CandidateNormalizer.normalizeDoi(doiRaw),
        candidateUrl = url,
        canonicalUrl = CandidateNormalizer.canonicalizeUrl(url),
        abstractSnippet = abstractSnippet,
        state = CandidateState.DISCOVERED
    )
}
