package com.example.engine.discovery

import com.example.model.AcademicCandidate
import java.util.Locale

data class DeduplicationResult(
    val candidates: List<AcademicCandidate>,
    val mergedDuplicatesCount: Int,
    val ambiguousDuplicatesCount: Int
)

/**
 * Deduplicación determinista en tres niveles con prevención estricta de falsos positivos:
 * 1. DOI normalizado exacto (fusión automática segura).
 * 2. URL canónica exacta (fusión automática segura).
 * 3. Título normalizado + año exacto (heurística determinista con umbrales configurables).
 *
 * Los umbrales Jaccard son experimentales, no garantías de identidad.
 * Ante cualquier duda o contradicción no se fusiona automáticamente: se conserva ambos
 * registros y se señala `possibleDuplicateOf` para decisión manual del usuario.
 */
class CandidateDeduplicator(
    private val autoMergeThreshold: Double = 0.90,
    private val ambiguousThreshold: Double = 0.75
) {

    init {
        require(ambiguousThreshold in 0.0..1.0) { "ambiguousThreshold debe estar entre 0.0 y 1.0." }
        require(autoMergeThreshold in 0.0..1.0) { "autoMergeThreshold debe estar entre 0.0 y 1.0." }
        require(ambiguousThreshold <= autoMergeThreshold) {
            "ambiguousThreshold no puede ser mayor que autoMergeThreshold."
        }
    }

    fun deduplicate(input: List<AcademicCandidate>): DeduplicationResult {
        if (input.isEmpty()) {
            return DeduplicationResult(emptyList(), 0, 0)
        }

        val accepted = mutableListOf<AcademicCandidate>()
        val doiIndex = mutableMapOf<String, Int>()
        val urlIndex = mutableMapOf<String, Int>()
        var mergedCount = 0
        var ambiguousCount = 0

        for (raw in input) {
            val normalized = raw.copy(
                doiNormalized = raw.doiNormalized ?: CandidateNormalizer.normalizeDoi(raw.doiRaw),
                canonicalUrl = raw.canonicalUrl ?: CandidateNormalizer.canonicalizeUrl(raw.candidateUrl)
            )

            // Nivel 1: DOI normalizado exacto
            val doiMatchIdx = normalized.doiNormalized?.let { doiIndex[it] }
            if (doiMatchIdx != null) {
                val merged = mergeCandidates(accepted[doiMatchIdx], normalized)
                accepted[doiMatchIdx] = merged
                merged.doiNormalized?.let { doiIndex[it] = doiMatchIdx }
                merged.canonicalUrl?.let { urlIndex.putIfAbsent(it, doiMatchIdx) }
                mergedCount++
                continue
            }

            // Nivel 2: URL canónica exacta
            val urlMatchIdx = normalized.canonicalUrl?.let { urlIndex[it] }
            if (urlMatchIdx != null && !hasConflictingDois(accepted[urlMatchIdx], normalized)) {
                val merged = mergeCandidates(accepted[urlMatchIdx], normalized)
                accepted[urlMatchIdx] = merged
                merged.doiNormalized?.let { doiIndex.putIfAbsent(it, urlMatchIdx) }
                merged.canonicalUrl?.let { urlIndex[it] = urlMatchIdx }
                mergedCount++
                continue
            }

            // Nivel 3: Título normalizado + año exacto
            var mergedByTitle = false
            var bestAmbiguousTargetId: String? = null
            var bestAmbiguousScore = -1.0

            for (i in accepted.indices) {
                val existing = accepted[i]
                if (hasConflictingDois(existing, normalized)) continue

                val decision = compareByTitleAndYear(existing, normalized)
                when (decision) {
                    is TitleMatchDecision.SafeAutoMerge -> {
                        val merged = mergeCandidates(existing, normalized)
                        accepted[i] = merged
                        merged.doiNormalized?.let { doiIndex.putIfAbsent(it, i) }
                        merged.canonicalUrl?.let { urlIndex.putIfAbsent(it, i) }
                        mergedCount++
                        mergedByTitle = true
                        break
                    }
                    is TitleMatchDecision.Ambiguous -> {
                        if (decision.similarity > bestAmbiguousScore) {
                            bestAmbiguousScore = decision.similarity
                            bestAmbiguousTargetId = existing.id
                        }
                    }
                    TitleMatchDecision.Distinct -> Unit
                }
            }

            if (!mergedByTitle) {
                val finalCandidate = if (bestAmbiguousTargetId != null) {
                    ambiguousCount++
                    normalized.copy(possibleDuplicateOf = normalized.possibleDuplicateOf ?: bestAmbiguousTargetId)
                } else {
                    normalized
                }
                val newIdx = accepted.size
                accepted.add(finalCandidate)
                finalCandidate.doiNormalized?.let { doiIndex.putIfAbsent(it, newIdx) }
                finalCandidate.canonicalUrl?.let { urlIndex.putIfAbsent(it, newIdx) }
            }
        }

        return DeduplicationResult(
            candidates = accepted,
            mergedDuplicatesCount = mergedCount,
            ambiguousDuplicatesCount = ambiguousCount
        )
    }

    private sealed class TitleMatchDecision {
        data object SafeAutoMerge : TitleMatchDecision()
        data class Ambiguous(val similarity: Double) : TitleMatchDecision()
        data object Distinct : TitleMatchDecision()
    }

    private fun compareByTitleAndYear(
        first: AcademicCandidate,
        second: AcademicCandidate
    ): TitleMatchDecision {
        val normA = CandidateNormalizer.normalizeTitle(first.title)
        val normB = CandidateNormalizer.normalizeTitle(second.title)
        if (normA.isEmpty() || normB.isEmpty()) return TitleMatchDecision.Distinct

        val tokensA = CandidateNormalizer.extractSignificantTokens(normA)
        val tokensB = CandidateNormalizer.extractSignificantTokens(normB)
        if (tokensA.isEmpty() || tokensB.isEmpty()) return TitleMatchDecision.Distinct

        val jaccard = jaccardSimilarity(tokensA, tokensB)
        if (jaccard < ambiguousThreshold && normA != normB) {
            return TitleMatchDecision.Distinct
        }

        val isGenericOrTooShort =
            normA in GENERIC_TITLES ||
                normB in GENERIC_TITLES ||
                normA.length < MIN_NORMALIZED_TITLE_LENGTH ||
                normB.length < MIN_NORMALIZED_TITLE_LENGTH ||
                tokensA.size < MIN_SIGNIFICANT_TOKENS ||
                tokensB.size < MIN_SIGNIFICANT_TOKENS

        if (isGenericOrTooShort) {
            // Nunca fusionar títulos cortos o genéricos automáticamente
            return if (first.publicationYear != null && first.publicationYear == second.publicationYear && normA == normB) {
                TitleMatchDecision.Ambiguous(jaccard)
            } else {
                TitleMatchDecision.Distinct
            }
        }

        // Año: ambos deben estar presentes y coincidir exactamente para fusión automática
        val yearA = first.publicationYear
        val yearB = second.publicationYear
        if (yearA == null || yearB == null) {
            return if (jaccard >= ambiguousThreshold) {
                TitleMatchDecision.Ambiguous(jaccard)
            } else {
                TitleMatchDecision.Distinct
            }
        }
        if (yearA != yearB) {
            return TitleMatchDecision.Distinct
        }

        // Contradicción de primer autor conocido bloquea fusión automática
        val surnameA = CandidateNormalizer.extractFirstAuthorSurname(first.authors)
        val surnameB = CandidateNormalizer.extractFirstAuthorSurname(second.authors)
        if (surnameA != null && surnameB != null && surnameA != surnameB) {
            return TitleMatchDecision.Ambiguous(jaccard)
        }

        // Diferenciadores de parte, edición, versión, corrección, errata, etc.
        if (hasConflictingDifferentiators(normA, normB)) {
            return TitleMatchDecision.Distinct
        }

        val similarity = if (normA == normB) 1.0 else jaccard
        return when {
            similarity >= autoMergeThreshold -> TitleMatchDecision.SafeAutoMerge
            similarity >= ambiguousThreshold -> TitleMatchDecision.Ambiguous(similarity)
            else -> TitleMatchDecision.Distinct
        }
    }

    private fun hasConflictingDois(a: AcademicCandidate, b: AcademicCandidate): Boolean =
        a.doiNormalized != null && b.doiNormalized != null && a.doiNormalized != b.doiNormalized

    private fun hasConflictingDifferentiators(normA: String, normB: String): Boolean {
        val tokensA = normA.split(' ').filter { it.isNotEmpty() }.toSet()
        val tokensB = normB.split(' ').filter { it.isNotEmpty() }.toSet()

        // Palabras de enmienda/adenda/comentario presentes en uno y no en el otro
        for (keyword in ASYMMETRIC_DIFFERENTIATORS) {
            if ((keyword in tokensA) != (keyword in tokensB)) {
                return true
            }
        }

        // Números explícitos o versiones (e.g. "1" vs "2", "v1" vs "v2", "i" vs "ii")
        val markersA = extractSequenceMarkers(normA)
        val markersB = extractSequenceMarkers(normB)
        if (markersA != markersB) {
            return true
        }
        return false
    }

    private fun extractSequenceMarkers(normalizedTitle: String): Set<String> {
        val result = mutableSetOf<String>()
        PART_VERSION_REGEX.findAll(normalizedTitle).forEach { match ->
            result.add(match.value.lowercase(Locale.ROOT).replace(" ", ""))
        }
        STANDALONE_NUMBER_REGEX.findAll(normalizedTitle).forEach { match ->
            result.add("num:${match.value}")
        }
        return result
    }

    private fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.intersect(b).size
        val union = a.union(b).size
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    private fun mergeCandidates(
        existing: AcademicCandidate,
        incoming: AcademicCandidate
    ): AcademicCandidate {
        val mergedProviders = (existing.providers + incoming.providers).distinct()
        val mergedAuthors = if (incoming.authors.size > existing.authors.size) {
            incoming.authors
        } else {
            existing.authors.ifEmpty { incoming.authors }
        }
        val mergedAbstract = listOfNotNull(existing.abstractSnippet, incoming.abstractSnippet)
            .maxByOrNull { it.length }
        val mergedTitle = if (existing.title.length >= incoming.title.length) existing.title else incoming.title
        val mergedVenue = listOfNotNull(existing.venueOrJournal, incoming.venueOrJournal)
            .maxByOrNull { it.length }

        return existing.copy(
            providers = mergedProviders,
            title = mergedTitle,
            authors = mergedAuthors,
            publicationYear = existing.publicationYear ?: incoming.publicationYear,
            venueOrJournal = mergedVenue,
            doiRaw = existing.doiRaw ?: incoming.doiRaw,
            doiNormalized = existing.doiNormalized ?: incoming.doiNormalized,
            candidateUrl = existing.candidateUrl ?: incoming.candidateUrl,
            canonicalUrl = existing.canonicalUrl ?: incoming.canonicalUrl,
            abstractSnippet = mergedAbstract,
            discoveredAt = minOf(existing.discoveredAt, incoming.discoveredAt)
        )
    }

    companion object {
        private const val MIN_NORMALIZED_TITLE_LENGTH = 18
        private const val MIN_SIGNIFICANT_TOKENS = 3

        private val GENERIC_TITLES: Set<String> = setOf(
            "editorial",
            "preface",
            "introduction",
            "erratum",
            "corrigendum",
            "appendix",
            "foreword",
            "acknowledgements",
            "acknowledgments",
            "index",
            "notes",
            "abstract",
            "review",
            "comment",
            "reply",
            "addendum",
            "correction",
            "supplement",
            "table of contents"
        )

        private val ASYMMETRIC_DIFFERENTIATORS: Set<String> = setOf(
            "erratum",
            "correction",
            "corrigendum",
            "addendum",
            "reply",
            "comment",
            "supplement",
            "retraction",
            "retracted",
            "errata",
            "corrigenda"
        )

        private val PART_VERSION_REGEX = Regex(
            "\\b(?:part|parte|vol|volume|volumen|ed|edition|edicion|sec|section|ch|chapter|rev|revision)\\s+(?:\\d+|i{1,3}|iv|vi{0,3}|ix|x)\\b|\\bv\\d+\\b"
        )
        private val STANDALONE_NUMBER_REGEX = Regex("\\b\\d+\\b")
    }
}
