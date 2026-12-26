package com.example.engine.discovery

import com.example.model.AcademicCandidate
import com.example.model.RelevanceFactor
import kotlin.math.roundToInt

/**
 * Clasificación heurística, determinista y explicable de candidatos académicos.
 *
 * IMPORTANTE: la puntuación producida sirve únicamente para ordenar resultados
 * por coincidencia con la consulta y completitud de metadatos. No mide veracidad
 * ni sustituye la revisión crítica de la fuente.
 */
object CandidateRanker {

    private const val WEIGHT_TITLE_MATCH = 50.0
    private const val WEIGHT_ABSTRACT_MATCH = 25.0
    private const val WEIGHT_HAS_DOI = 10.0
    private const val WEIGHT_HAS_ABSTRACT = 5.0
    private const val WEIGHT_MULTI_PROVIDER = 10.0

    fun rank(query: String, candidates: List<AcademicCandidate>): List<AcademicCandidate> {
        val normalizedQuery = CandidateNormalizer.normalizeTitle(query)
        val queryTokens = CandidateNormalizer.extractSignificantTokens(normalizedQuery)

        return candidates.map { candidate ->
            val factors = mutableListOf<RelevanceFactor>()
            var score = 0.0

            val titleTokens = CandidateNormalizer.extractSignificantTokens(
                CandidateNormalizer.normalizeTitle(candidate.title)
            )
            if (queryTokens.isNotEmpty()) {
                val titleHits = queryTokens.intersect(titleTokens).size
                if (titleHits > 0) {
                    val ratio = titleHits.toDouble() / queryTokens.size.toDouble()
                    val points = round2(ratio * WEIGHT_TITLE_MATCH)
                    score += points
                    factors.add(
                        RelevanceFactor(
                            key = "title_match",
                            label = "Coincidencia en título",
                            weight = points,
                            detail = "$titleHits de ${queryTokens.size} términos presentes en el título"
                        )
                    )
                }

                val abstractText = candidate.abstractSnippet
                if (!abstractText.isNullOrBlank()) {
                    val abstractTokens = CandidateNormalizer.extractSignificantTokens(
                        CandidateNormalizer.normalizeTitle(abstractText)
                    )
                    val abstractHits = queryTokens.intersect(abstractTokens).size
                    if (abstractHits > 0) {
                        val ratio = abstractHits.toDouble() / queryTokens.size.toDouble()
                        val points = round2(ratio * WEIGHT_ABSTRACT_MATCH)
                        score += points
                        factors.add(
                            RelevanceFactor(
                                key = "abstract_match",
                                label = "Coincidencia en resumen",
                                weight = points,
                                detail = "$abstractHits de ${queryTokens.size} términos presentes en el resumen"
                            )
                        )
                    }
                }
            }

            if (!candidate.doiNormalized.isNullOrBlank()) {
                score += WEIGHT_HAS_DOI
                factors.add(
                    RelevanceFactor(
                        key = "has_doi",
                        label = "Identificador DOI disponible",
                        weight = WEIGHT_HAS_DOI,
                        detail = "Permite trazabilidad bibliográfica estable"
                    )
                )
            }

            if (!candidate.abstractSnippet.isNullOrBlank()) {
                score += WEIGHT_HAS_ABSTRACT
                factors.add(
                    RelevanceFactor(
                        key = "has_abstract",
                        label = "Resumen incluido",
                        weight = WEIGHT_HAS_ABSTRACT,
                        detail = "Facilita evaluación previa antes de extraer la página"
                    )
                )
            }

            if (candidate.providers.size > 1) {
                score += WEIGHT_MULTI_PROVIDER
                factors.add(
                    RelevanceFactor(
                        key = "multi_provider",
                        label = "Reportado por ambos proveedores",
                        weight = WEIGHT_MULTI_PROVIDER,
                        detail = "Coincidencia en ${candidate.providers.joinToString(", ") { it.label }}"
                    )
                )
            }

            candidate.copy(
                relevanceScore = round2(score),
                relevanceFactors = factors
            )
        }.sortedWith(
            compareByDescending<AcademicCandidate> { it.relevanceScore }
                .thenByDescending { it.publicationYear ?: 0 }
                .thenBy { it.title.lowercase() }
        )
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0
}
