package com.example.engine.discovery

import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import java.net.URI
import java.text.Normalizer
import java.util.Locale

object CandidateNormalizer {

    /**
     * Lista explícita y conservadora de parámetros de seguimiento que pueden eliminarse.
     * Cualquier otro parámetro (id, v, version, page, format, doi, article, etc.) se conserva.
     */
    private val TRACKING_QUERY_PARAMS: Set<String> = setOf(
        "utm_source",
        "utm_medium",
        "utm_campaign",
        "utm_term",
        "utm_content",
        "utm_id",
        "fbclid",
        "gclid",
        "dclid",
        "msclkid",
        "mc_cid",
        "mc_eid",
        "_ga",
        "_gl"
    )

    private val DOI_REGEX = Regex("^10\\.\\d{4,9}/\\S+$")
    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_SPACE_REGEX = Regex("[^a-z0-9\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")

    private const val MAX_ABSTRACT_INDEX_POSITIONS = 2_000
    private const val MAX_ABSTRACT_CHARS = 2_000

    fun normalizeDoi(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var candidate = raw.trim()
        val prefixes = listOf(
            "https://doi.org/",
            "http://doi.org/",
            "https://dx.doi.org/",
            "http://dx.doi.org/",
            "doi:"
        )
        for (prefix in prefixes) {
            if (candidate.startsWith(prefix, ignoreCase = true)) {
                candidate = candidate.substring(prefix.length).trim()
                break
            }
        }
        val normalized = candidate.lowercase(Locale.ROOT)
        return if (DOI_REGEX.matches(normalized)) normalized else null
    }

    /**
     * Valida la URL mediante [UrlValidator] (incluye [com.example.engine.NetworkSecurityGuard])
     * y devuelve una forma canónica conservadora. Retorna `null` si la URL no es válida o está bloqueada.
     */
    fun canonicalizeUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val validation = UrlValidator.validate(raw)
        if (validation !is UrlValidationResult.Valid) return null

        val uri = try {
            URI(validation.normalizedUrl)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        val port = uri.port
        val normalizedPort = when {
            port == -1 -> -1
            scheme == "https" && port == 443 -> -1
            scheme == "http" && port == 80 -> -1
            else -> port
        }

        val rawPath = uri.rawPath.orEmpty()
        val normalizedPath = when {
            rawPath.isEmpty() -> "/"
            rawPath.length > 1 && rawPath.endsWith("/") -> rawPath.trimEnd('/')
            else -> rawPath
        }

        val normalizedQuery = normalizeQuery(uri.rawQuery)

        return try {
            val rebuilt = buildString {
                append(scheme)
                append("://")
                if (host.contains(':') && !host.startsWith("[")) {
                    append('[').append(host).append(']')
                } else {
                    append(host)
                }
                if (normalizedPort != -1) {
                    append(':').append(normalizedPort)
                }
                append(normalizedPath)
                if (!normalizedQuery.isNullOrEmpty()) {
                    append('?').append(normalizedQuery)
                }
            }
            val revalidated = UrlValidator.validate(rebuilt)
            if (revalidated is UrlValidationResult.Valid) revalidated.normalizedUrl else null
        } catch (_: Exception) {
            null
        }
    }

    private fun normalizeQuery(rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) return null
        val kept = rawQuery.split('&')
            .filter { it.isNotBlank() }
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
                val lowerKey = rawKey.lowercase(Locale.ROOT)
                if (lowerKey in TRACKING_QUERY_PARAMS) {
                    null
                } else {
                    pair
                }
            }
            .sorted()
        return if (kept.isEmpty()) null else kept.joinToString("&")
    }

    fun normalizeTitle(raw: String): String {
        if (raw.isBlank()) return ""
        val lowered = raw.trim().lowercase(Locale.ROOT)
        val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
        val withoutMarks = COMBINING_MARKS_REGEX.replace(decomposed, "")
        val cleaned = NON_ALNUM_SPACE_REGEX.replace(withoutMarks, " ")
        return MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
    }

    fun extractSignificantTokens(normalizedTitle: String): Set<String> =
        normalizedTitle
            .split(' ')
            .filter { it.length >= 2 }
            .toSet()

    fun extractFirstAuthorSurname(authors: List<String>): String? {
        val first = authors.firstOrNull { it.isNotBlank() } ?: return null
        val beforeComma = if (first.contains(',')) {
            first.substringBefore(',')
        } else {
            first.trim().substringAfterLast(' ')
        }
        val normalized = normalizeTitle(beforeComma)
        return normalized.takeIf { it.length >= 2 }
    }

    fun stripMarkup(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val plain = HTML_TAG_REGEX.replace(raw, " ")
        val collapsed = MULTI_SPACE_REGEX.replace(plain, " ").trim()
        return collapsed.takeIf { it.isNotEmpty() }?.take(MAX_ABSTRACT_CHARS)
    }

    /**
     * Reconstruye de forma segura el campo `abstract_inverted_index` de OpenAlex
     * aplicando un límite máximo de posiciones y caracteres para evitar asignaciones excesivas.
     */
    fun reconstructOpenAlexAbstract(invertedIndex: Map<String, List<Int>>?): String? {
        if (invertedIndex.isNullOrEmpty()) return null
        val positions = ArrayList<Pair<Int, String>>()
        for ((word, indices) in invertedIndex) {
            val cleanWord = word.trim()
            if (cleanWord.isEmpty()) continue
            for (idx in indices) {
                if (idx in 0 until MAX_ABSTRACT_INDEX_POSITIONS) {
                    positions.add(idx to cleanWord)
                    if (positions.size >= MAX_ABSTRACT_INDEX_POSITIONS) break
                }
            }
            if (positions.size >= MAX_ABSTRACT_INDEX_POSITIONS) break
        }
        if (positions.isEmpty()) return null
        positions.sortBy { it.first }
        val text = positions.joinToString(" ") { it.second }.trim()
        return text.takeIf { it.isNotEmpty() }?.take(MAX_ABSTRACT_CHARS)
    }
}
