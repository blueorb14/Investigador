package com.example.engine

import java.net.URI

sealed class UrlValidationResult {
    data class Valid(val normalizedUrl: String, val scheme: String, val host: String) :
        UrlValidationResult()

    data class Invalid(val reason: String) : UrlValidationResult()
}

object UrlValidator {

    fun validate(rawUrl: String): UrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid("La URL está vacía.")
        }
        if (trimmed.any { it.isWhitespace() }) {
            return UrlValidationResult.Invalid("La URL no debe contener espacios.")
        }

        val blockedReason = NetworkSecurityGuard.hasBlockedReason(trimmed)
        if (blockedReason != null) {
            return UrlValidationResult.Invalid(blockedReason)
        }

        val uri = URI(trimmed)
        val scheme = uri.scheme.lowercase()
        val host = uri.host.lowercase()

        return UrlValidationResult.Valid(
            normalizedUrl = uri.toString(),
            scheme = scheme,
            host = host
        )
    }
}
