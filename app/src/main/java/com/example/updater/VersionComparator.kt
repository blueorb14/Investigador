package com.example.updater

/**
 * Comparador para el esquema de versionado de Research Hub:
 * "principal.subversion.agregados.correcciones.pruebas.año"
 * y variantes correctivas de 5+ segmentos antes del año (p. ej. "0.2.1.4.1.0.2026").
 *
 * El último segmento de año (>= 2000) es informativo y se omite al comparar
 * para evitar falsos positivos al cambiar de año.
 */
object VersionComparator {

    fun parseSegments(rawTag: String): List<Int>? {
        val cleaned = rawTag.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.')
        if (parts.isEmpty() || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) {
            return null
        }
        return parts.map { it.toIntOrNull() ?: return null }
    }

    private fun significantSegments(parts: List<Int>): List<Int> {
        return if (parts.size >= 2 && parts.last() >= 2000) {
            parts.dropLast(1)
        } else {
            parts
        }
    }

    /**
     * Devuelve > 0 si [candidate] es más reciente que [current],
     * 0 si son equivalentes o no comparables, o < 0 si [candidate] es anterior.
     */
    fun compareVersions(candidate: String, current: String): Int {
        val candParts = parseSegments(candidate) ?: return 0
        val currParts = parseSegments(current) ?: return 0

        val candSignificant = significantSegments(candParts)
        val currSignificant = significantSegments(currParts)

        val maxLen = maxOf(candSignificant.size, currSignificant.size)
        for (i in 0 until maxLen) {
            val a = candSignificant.getOrElse(i) { 0 }
            val b = currSignificant.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isNewer(candidateTag: String, currentFullVersion: String): Boolean {
        return compareVersions(candidateTag, currentFullVersion) > 0
    }

    fun isValidVersionTag(rawTag: String): Boolean = parseSegments(rawTag) != null

    fun publicVersionLabel(fullOrTag: String): String {
        val parts = parseSegments(fullOrTag) ?: return fullOrTag
        return if (parts.size >= 2) "${parts[0]}.${parts[1]}" else fullOrTag
    }

    /**
     * Etiqueta legible que conserva los segmentos significativos sin ceros finales innecesarios
     * ni el año (p. ej. "0.1.0.0.0.2026" -> "0.1", "v0.2.1.4.1.0.2026-vc11-abc" -> "0.2.1.4.1").
     */
    fun displayVersionLabel(fullOrTag: String): String {
        val parts = parseSegments(fullOrTag) ?: return fullOrTag.removePrefix("v").removePrefix("V")
        val significant = significantSegments(parts).toMutableList()
        while (significant.size > 2 && significant.last() == 0) {
            significant.removeAt(significant.lastIndex)
        }
        return significant.joinToString(".")
    }
}
