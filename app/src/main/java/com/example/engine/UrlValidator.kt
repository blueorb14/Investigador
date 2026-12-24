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

        val uri = try {
            URI(trimmed)
        } catch (e: Exception) {
            return UrlValidationResult.Invalid("Formato de URL no válido: ${e.message ?: "sintaxis incorrecta"}.")
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme == null) {
            return UrlValidationResult.Invalid(
                "La URL debe incluir el esquema http:// o https://."
            )
        }
        if (scheme != "http" && scheme != "https") {
            return UrlValidationResult.Invalid(
                "Esquema no permitido ($scheme). Solo se admiten URLs HTTP o HTTPS."
            )
        }

        val host = uri.host
        if (host.isNullOrBlank()) {
            return UrlValidationResult.Invalid("La URL no contiene un dominio o host válido.")
        }

        return UrlValidationResult.Valid(
            normalizedUrl = uri.toString(),
            scheme = scheme,
            host = host.lowercase()
        )
    }
}
