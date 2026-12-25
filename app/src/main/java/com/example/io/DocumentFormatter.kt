package com.example.io

import com.example.AppInfo
import com.example.model.ImageDownloadStatus
import com.example.model.LinkKind
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DocumentFormatter {

    const val RHUB_IMAGE_SCHEME = "rhub-img:"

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
                val diag = source.diagnostics
                val titlePart = if (source.title.isNotBlank()) " de «${source.title}»" else ""
                val structurePart = if (diag != null) {
                    buildString {
                        append(" Contenedor detectado: ${diag.contentSourceKind} (${diag.selectedContainer}). ")
                        append(
                            "Elementos extraídos: ${diag.headingsCount} encabezados, " +
                                "${diag.paragraphsCount} párrafos, ${diag.listItemsCount} ítems de lista, " +
                                "${diag.codeBlocksCount} bloques de código, ${diag.tablesCount} tablas. "
                        )
                        if (diag.discardedElementsCount > 0) {
                            append("Elementos descartados por limpieza: ${diag.discardedElementsCount}. ")
                        }
                        if (diag.potentiallyIncomplete) {
                            append("Advertencia: la extracción podría estar incompleta (HTTP ${source.httpStatusCode ?: "?"} no garantiza completitud). ")
                        }
                    }
                } else {
                    " "
                }
                val snippet = source.extractedContent
                    .replace(Regex("```[a-z]*"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(240)
                "Se extrajo contenido estructurado$titlePart (${source.extractedContent.length} caracteres).$structurePart" +
                    "Estado: solo extraído (no verificado). Vista previa: $snippet" +
                    if (source.extractedContent.length > 240) "…" else ""
            }
            else -> {
                "No fue posible extraer contenido útil de la fuente (${source.extractionStatus.label}). " +
                    (source.errorDetail ?: "Sin detalle adicional.")
            }
        }
    }

    fun buildSupplementaryMaterial(source: ResearchSource): String {
        val diag = source.diagnostics ?: return ""
        if (diag.extractedLinks.isEmpty() && diag.extractedImages.isEmpty() && diag.unprocessedNotes.isEmpty()) {
            return ""
        }
        val externalLinks = diag.extractedLinks.filter { it.kind == LinkKind.EXTERNAL }
        val internalRefs = diag.extractedLinks.filter { it.kind == LinkKind.INTERNAL_REFERENCE }
        return buildString {
            if (externalLinks.isNotEmpty()) {
                appendLine("### Enlaces relevantes encontrados en el contenido (${externalLinks.size})")
                externalLinks.forEach { link ->
                    appendLine("- [${link.text}](${link.url})")
                }
                if (diag.linksTruncated && diag.omittedLinksCount > 0) {
                    appendLine("- *Nota:* se omitieron ${diag.omittedLinksCount} enlace(s)/referencia(s) por el límite actual de extracción.")
                }
                appendLine()
            }
            if (internalRefs.isNotEmpty()) {
                appendLine("### Referencias internas / citas detectadas (${internalRefs.size})")
                internalRefs.forEach { ref ->
                    val target = ref.resolvedTargetText?.takeIf { it.isNotBlank() }?.let { " → $it" }.orEmpty()
                    val dest = ref.citationTargetId?.let { " (`#$it`)" } ?: " (`${ref.url}`)"
                    appendLine("- **${ref.text}**$dest$target")
                }
                appendLine()
            }
            if (diag.extractedImages.isNotEmpty()) {
                appendLine("### Imágenes y descripciones detectadas (${diag.extractedImages.size})")
                diag.extractedImages.forEach { img ->
                    val desc = img.caption?.takeIf { it.isNotBlank() }
                        ?: img.alt.takeIf { it.isNotBlank() }
                        ?: "Imagen sin descripción"
                    val stateNote = when (img.downloadStatus) {
                        ImageDownloadStatus.DOWNLOADED -> "Descargada localmente"
                        ImageDownloadStatus.DETECTED -> "Detectada (sin descargar)"
                        ImageDownloadStatus.UNSUPPORTED_FORMAT -> "Formato no compatible${img.errorReason?.let { ": $it" }.orEmpty()}"
                        ImageDownloadStatus.SKIPPED_LIMIT -> "Omitida por límite${img.errorReason?.let { ": $it" }.orEmpty()}"
                        ImageDownloadStatus.FAILED -> "Error al descargar${img.errorReason?.let { ": $it" }.orEmpty()}"
                    }
                    appendLine("- $desc — ${img.url} [$stateNote]")
                }
                if (diag.imagesTruncated && diag.omittedImagesCount > 0) {
                    appendLine("- *Nota:* se omitieron ${diag.omittedImagesCount} imagen(es) por el límite actual de extracción.")
                }
                appendLine()
            }
            if (diag.unprocessedNotes.isNotEmpty()) {
                appendLine("### Elementos no procesables")
                diag.unprocessedNotes.forEach { note ->
                    appendLine("- $note")
                }
            }
        }.trim()
    }

    fun buildProvisionalSynthesis(record: ResearchRecord, source: ResearchSource): String {
        return when (source.extractionStatus) {
            SourceExtractionStatus.EXTRACTED -> {
                val diag = source.diagnostics
                val warningsPart = if (diag != null && diag.warnings.isNotEmpty()) {
                    " Se registraron ${diag.warnings.size} advertencia(s) de extracción que conviene revisar en el apartado Fuentes."
                } else {
                    ""
                }
                val incompleteNote = if (diag?.potentiallyIncomplete == true) {
                    " El contenido está marcado como potencialmente incompleto."
                } else {
                    ""
                }
                "Síntesis final provisional (no verificada): página accesible e identificada, con ${source.extractedContent.length} caracteres " +
                    "extraídos el ${formatDateTime(source.consultedAt)}.$incompleteNote$warningsPart " +
                    "La información proviene únicamente de la fuente extraída; no ha sido contrastada ni validada en su veracidad."
            }
            else -> {
                "Síntesis final provisional: sin contenido extraído suficiente para redactar conclusiones " +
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
                source.diagnostics?.let { diag ->
                    appendLine()
                    appendLine("#### Diagnóstico de extracción")
                    appendLine("- **1. Página accesible:** ${if (diag.pageAccessible) "Sí" else "No"}")
                    appendLine("- **2. Fuente identificada:** ${if (diag.sourceIdentified) "Sí" else "No"} — ${diag.contentSourceKind} (`${diag.selectedContainer}`)")
                    appendLine(
                        "- **3. Contenido extraído:** ${diag.extractedChars} caracteres · " +
                            "${diag.headingsCount} encabezados · ${diag.paragraphsCount} párrafos · " +
                            "${diag.listItemsCount} ítems de lista · ${diag.codeBlocksCount} bloques de código · " +
                            "${diag.tablesCount} tablas · ${diag.blockquotesCount} citas"
                    )
                    appendLine(
                        "- **4. Conservados / descartados / no procesables:** " +
                            "${diag.relevantLinksCount} enlaces (${diag.referenceLinksCount} citas internas) · " +
                            "${diag.extractedImages.size} imágenes (${diag.imagesDownloadedCount} desc., ${diag.imagesFailedCount} err., ${diag.imagesWithAltCount} con desc.) · " +
                            "${diag.discardedElementsCount} elementos descartados · " +
                            "${diag.discardedLinksCount} enlaces filtrados · " +
                            "${diag.unprocessedElementsCount} no procesables"
                    )
                    appendLine("- **5. Integridad de extracción:** ${diag.integrityState}")
                    appendLine("- **6. Verificación factual:** ${diag.factualVerificationState}")
                    if (diag.rawBodyBytes != null) {
                        appendLine("- **Tamaño HTML descargado:** ${diag.rawBodyBytes} bytes${if (diag.downloadTruncated) " (truncado)" else ""}")
                    }
                    if (diag.truncations.isNotEmpty()) {
                        appendLine("- **Límites/truncamientos aplicados:**")
                        diag.truncations.forEach { t -> appendLine("  - [${t.kind}] ${t.note}") }
                    }
                    if (diag.auditEntries.isNotEmpty() || diag.omittedAuditEntriesCount > 0) {
                        val omittedSuffix = if (diag.omittedAuditEntriesCount > 0) {
                            " (+${diag.omittedAuditEntriesCount} omitidos por límite)"
                        } else {
                            ""
                        }
                        appendLine("- **Auditoría por elemento:** ${diag.auditEntries.size} registro(s)$omittedSuffix")
                    }
                    if (diag.potentiallyIncomplete) {
                        appendLine("- **Aviso de integridad:** Potencialmente incompleta (HTTP ${source.httpStatusCode ?: "?"} no garantiza extracción completa).")
                    }
                    if (diag.discardedCategories.isNotEmpty()) {
                        appendLine("- **Categorías descartadas:** ${diag.discardedCategories.joinToString(", ")}")
                    }
                    if (diag.warnings.isNotEmpty()) {
                        appendLine("- **Advertencias:**")
                        diag.warnings.forEach { w -> appendLine("  - $w") }
                    }
                    if (diag.unprocessedNotes.isNotEmpty()) {
                        appendLine("- **No procesados:**")
                        diag.unprocessedNotes.forEach { n -> appendLine("  - $n") }
                    }
                }
                appendLine()
            }
        }

        appendLine("## 3. Desarrollo")
        appendLine()
        val imageUrlById = record.sources
            .flatMap { it.diagnostics?.extractedImages.orEmpty() }
            .filter { it.id.isNotBlank() }
            .associate { it.id to it.url }
        fun resolveImageTokens(text: String): String =
            Regex("""!\[([^\]]*)\]\(rhub-img:([a-zA-Z0-9_-]+)\)""").replace(text) { m ->
                val url = imageUrlById[m.groupValues[2]]
                if (url != null) "![${m.groupValues[1]}]($url)" else m.value
            }

        if (record.development.isNotBlank()) {
            appendLine(resolveImageTokens(record.development))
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
                    appendLine(resolveImageTokens(source.extractedContent))
                    appendLine()
                }
            }
        }
        appendLine()

        appendLine("## 4. Material complementario")
        appendLine()
        appendLine(
            record.supplementaryMaterial.ifBlank {
                "No se recuperó material complementario adicional (enlaces relevantes o imágenes con descripción)."
            }
        )
        appendLine()

        appendLine("## 5. Síntesis final provisional")
        appendLine()
        appendLine(
            record.provisionalSynthesis.ifBlank {
                "Síntesis final provisional pendiente de revisión por parte del usuario."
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
