package com.example.updater

/**
 * Comparador para el esquema de versionado de Research Hub:
 * "principal.subversion.agregados.correcciones.pruebas.año"
 *
 * El sexto segmento (año) es informativo; la comparación de versión real
 * se realiza de izquierda a derecha sobre los cinco primeros segmentos.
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

    /**
     * Devuelve > 0 si [candidate] es más reciente que [current],
     * 0 si son equivalentes, o < 0 si [candidate] es anterior.
     */
    fun compareVersions(candidate: String, current: String): Int {
        val candParts = parseSegments(candidate) ?: return 0
        val currParts = parseSegments(current) ?: return 0

        // Ignoramos el 6º segmento (año) para no provocar falsos positivos al cambiar de año
        val candSignificant = if (candParts.size >= 6) candParts.take(5) else candParts
        val currSignificant = if (currParts.size >= 6) currParts.take(5) else currParts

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

    fun publicVersionLabel(fullOrTag: String): String {
        val parts = parseSegments(fullOrTag) ?: return fullOrTag
        return if (parts.size >= 2) "${parts[0]}.${parts[1]}" else fullOrTag
    }

    /**
     * Etiqueta legible que conserva los segmentos significativos sin ceros finales innecesarios
     * ni el año (p. ej. "0.1.0.0.0.2026" -> "0.1", "v0.1.1.2.0.2026-vc4-abc" -> "0.1.1.2").
     */
    fun displayVersionLabel(fullOrTag: String): String {
        val parts = parseSegments(fullOrTag) ?: return fullOrTag.removePrefix("v").removePrefix("V")
        val significant = (if (parts.size >= 6) parts.take(5) else parts).toMutableList()
        while (significant.size > 2 && significant.last() == 0) {
            significant.removeAt(significant.lastIndex)
        }
        return significant.joinToString(".")
    }
}
