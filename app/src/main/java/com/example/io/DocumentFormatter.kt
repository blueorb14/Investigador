package com.example.io

import com.example.AppInfo
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DocumentFormatter {

    fun formatDateTime(epochMillis: Long?): String {
        if (epochMillis == null || epochMillis <= 0L) return "No registrada"
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("es-ES"))
        return sdf.format(Date(epochMillis))
    }

    fun formatIsoDate(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(Date(epochMillis))
    }

    fun buildSummaryFromExtraction(record: ResearchRecord, source: ResearchSource): String {
        return when (source.extractionStatus) {
            SourceExtractionStatus.EXTRACTED -> {
                val snippet = source.extractedContent
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(280)
                val titlePart = if (source.title.isNotBlank()) " de «${source.title}»" else ""
                "Se extrajo contenido textual$titlePart (${source.extractedContent.length} caracteres). " +
                    "Estado de verificación: solo extraído, no contrastado. Vista previa: $snippet" +
                    if (source.extractedContent.length > 280) "…" else ""
            }
            else -> {
                "No fue posible extraer contenido útil de la fuente (${source.extractionStatus.label}). " +
                    (source.errorDetail ?: "Sin detalle adicional.")
            }
        }
    }

    fun buildProvisionalSynthesis(record: ResearchRecord, source: ResearchSource): String {
        return when (source.extractionStatus) {
            SourceExtractionStatus.EXTRACTED -> {
                "Síntesis provisional (no verificada): la fuente consultada aportó ${source.extractedContent.length} caracteres " +
                    "de texto extraído el ${formatDateTime(source.consultedAt)}. " +
                    "Este contenido no ha sido contrastado automáticamente con otras fuentes ni validado en su veracidad; " +
                    "revísalo antes de considerarlo definitivo."
            }
            else -> {
                "Síntesis provisional: sin contenido extraído suficiente para redactar conclusiones " +
                    "(${source.extractionStatus.label})."
            }
        }
    }

    fun toMarkdown(record: ResearchRecord): String = buildString {
        appendLine("# ${record.title}")
        appendLine()
        appendLine("- **ID:** `${record.id}`")
        appendLine("- **Estado:** ${record.status.label}")
        appendLine("- **Fecha de creación:** ${formatDateTime(record.createdAt)}")
        appendLine("- **Última actualización:** ${formatDateTime(record.updatedAt)}")
        appendLine("- **Investigación solicitada:** ${record.queryDescription}")
        if (record.expectedResults.isNotBlank()) {
            appendLine("- **Resultados esperados:** ${record.expectedResults}")
        }
        if (!record.importedFrom.isNullOrBlank()) {
            appendLine("- **Origen de importación:** ${record.importedFrom}")
        }
        if (!record.errorMessage.isNullOrBlank()) {
            appendLine("- **Error registrado:** ${record.errorMessage}")
        }
        appendLine("- **Generado con:** ${AppInfo.APP_NAME} ${AppInfo.PUBLIC_VERSION} (${AppInfo.FULL_VERSION})")
        appendLine()

        appendLine("## 1. Resumen breve")
        appendLine()
        appendLine(record.summary.ifBlank { "Sin resumen registrado." })
        appendLine()

        appendLine("## 2. Fuentes")
        appendLine()
        if (record.sources.isEmpty()) {
            appendLine("No hay fuentes asociadas a esta investigación.")
        } else {
            record.sources.forEachIndexed { index, source ->
                appendLine("### Fuente ${index + 1}: ${source.title.ifBlank { source.originalUrl }}")
                appendLine("- **Tipo de entrada:** ${source.inputType.label}")
                appendLine("- **URL original:** ${source.originalUrl}")
                if (!source.finalUrl.isNullOrBlank() && source.finalUrl != source.originalUrl) {
                    appendLine("- **URL final (tras redirección):** ${source.finalUrl}")
                }
                appendLine("- **Fecha de consulta:** ${formatDateTime(source.consultedAt)}")
                source.httpStatusCode?.let { appendLine("- **Código HTTP:** $it") }
                appendLine("- **Estado de extracción:** ${source.extractionStatus.label}")
                appendLine("- **Estado de verificación:** ${source.verificationStatus.label}")
                if (!source.errorDetail.isNullOrBlank()) {
                    appendLine("- **Detalle de incidencia:** ${source.errorDetail}")
                }
                appendLine()
            }
        }

        appendLine("## 3. Desarrollo")
        appendLine()
        if (record.development.isNotBlank()) {
            appendLine(record.development)
        } else {
            val extractedSources = record.sources.filter {
                it.extractionStatus == SourceExtractionStatus.EXTRACTED && it.extractedContent.isNotBlank()
            }
            if (extractedSources.isEmpty()) {
                appendLine("Sin contenido extraído disponible para el desarrollo.")
            } else {
                extractedSources.forEach { source ->
                    appendLine("### Contenido extraído de: ${source.title.ifBlank { source.originalUrl }}")
                    appendLine()
                    appendLine("> Nota: texto extraído automáticamente; su veracidad no ha sido contrastada.")
                    appendLine()
                    appendLine(source.extractedContent)
                    appendLine()
                }
            }
        }
        appendLine()

        appendLine("## 4. Material complementario")
        appendLine()
        appendLine(
            record.supplementaryMaterial.ifBlank {
                "Sin material complementario registrado en esta versión."
            }
        )
        appendLine()

        appendLine("## 5. Síntesis provisional")
        appendLine()
        appendLine(
            record.provisionalSynthesis.ifBlank {
                "Síntesis provisional pendiente de revisión por parte del usuario."
            }
        )
        appendLine()
        appendLine("---")
        appendLine("*Aviso: ${VerificationStatus.EXTRACTED_ONLY.label}. Contrasta la información con fuentes adicionales.*")
    }

    fun sanitizeFileName(raw: String, extension: String): String {
        val base = raw
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9áéíóúñü]+"), "_")
            .trim('_')
            .take(48)
            .ifEmpty { "investigacion" }
        val asciiBase = base
            .replace('á', 'a').replace('é', 'e').replace('í', 'i')
            .replace('ó', 'o').replace('ú', 'u').replace('ñ', 'n').replace('ü', 'u')
        return "$asciiBase.$extension"
    }
}
