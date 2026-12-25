package com.example.io

import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.io.File
import java.io.InputStream
import java.util.UUID

class TextImportManager(
    private val rhubFormatManager: RhubFormatManager = RhubFormatManager(),
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun importByExtension(
        inputStream: InputStream,
        fileName: String,
        mimeType: String?,
        targetImagesDir: File? = null
    ): Result<ResearchRecord> {
        val lowerName = fileName.lowercase()
        return when {
            lowerName.endsWith(".rhub") || mimeType == "application/zip" ->
                rhubFormatManager.importFromStream(inputStream, fileName, targetImagesDir)
            lowerName.endsWith(".md") || lowerName.endsWith(".markdown") ->
                importMarkdown(inputStream, fileName)
            lowerName.endsWith(".json") || mimeType == "application/json" ->
                importJson(inputStream, fileName)
            lowerName.endsWith(".txt") || mimeType?.startsWith("text/") == true ->
                importPlainText(inputStream, fileName)
            else -> Result.failure(
                IllegalArgumentException(
                    "Formato no admitido ($fileName). Usa archivos .rhub, .md, .json o .txt."
                )
            )
        }
    }

    fun importMarkdown(inputStream: InputStream, fileName: String): Result<ResearchRecord> {
        return try {
            val content = readTextSafely(inputStream)
            if (content.isBlank()) {
                return Result.failure(IllegalArgumentException("El archivo Markdown está vacío."))
            }
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val headingTitle = content.lineSequence()
                .firstOrNull { it.trim().startsWith("# ") }
                ?.removePrefix("# ")
                ?.trim()
                ?.take(100)
                ?: fileName.substringBeforeLast('.').ifBlank { "Documento Markdown importado" }

            val summary = extractMarkdownSection(content, "1. Resumen breve")
                ?: extractMarkdownSection(content, "Resumen breve")
                ?: "Resumen no especificado en el archivo Markdown importado."
            val development = extractMarkdownSection(content, "3. Desarrollo")
                ?: extractMarkdownSection(content, "Desarrollo")
                ?: content.trim()
            val supplementary = extractMarkdownSection(content, "4. Material complementario")
                ?: extractMarkdownSection(content, "Material complementario")
                ?: ""
            val synthesis = extractMarkdownSection(content, "5. Síntesis final provisional")
                ?: extractMarkdownSection(content, "5. Síntesis provisional")
                ?: extractMarkdownSection(content, "Síntesis final provisional")
                ?: extractMarkdownSection(content, "Síntesis provisional")
                ?: "Síntesis final provisional no incluida en el archivo importado."

            val extractedUrls = Regex("https?://[^\\s)>\"']+")
                .findAll(content)
                .map { it.value.trimEnd('.', ',', ';') }
                .distinct()
                .take(10)
                .toList()

            val sources = extractedUrls.map { url ->
                ResearchSource(
                    id = UUID.randomUUID().toString(),
                    researchId = id,
                    inputType = SourceInputType.URL,
                    originalUrl = url,
                    title = "",
                    consultedAt = null,
                    extractionStatus = SourceExtractionStatus.PENDING,
                    verificationStatus = VerificationStatus.UNVERIFIED
                )
            }

            Result.success(
                ResearchRecord(
                    id = id,
                    title = headingTitle,
                    queryDescription = "Importado desde Markdown ($fileName). Tema original no especificado.",
                    expectedResults = "",
                    createdAt = now,
                    updatedAt = now,
                    status = ResearchStatus.COMPLETED,
                    progressPercent = 100,
                    summary = summary,
                    development = development,
                    supplementaryMaterial = supplementary,
                    provisionalSynthesis = synthesis,
                    importedFrom = "Markdown: $fileName",
                    sources = sources
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException("Error al leer archivo Markdown: ${e.message ?: "error desconocido"}.")
            )
        }
    }

    fun importJson(inputStream: InputStream, fileName: String): Result<ResearchRecord> {
        return try {
            val content = readTextSafely(inputStream)
            if (content.isBlank()) {
                return Result.failure(IllegalArgumentException("El archivo JSON está vacío."))
            }
            val parsed = mapAdapter.fromJson(content)
                ?: return Result.failure(IllegalArgumentException("Estructura JSON no válida (se esperaba un objeto)."))

            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val title = (parsed["title"] as? String)
                ?: (parsed["titulo"] as? String)
                ?: fileName.substringBeforeLast('.').ifBlank { "JSON importado" }
            val query = (parsed["queryDescription"] as? String)
                ?: (parsed["description"] as? String)
                ?: (parsed["consulta"] as? String)
                ?: "No especificado en el archivo JSON importado."
            val expected = (parsed["expectedResults"] as? String)
                ?: (parsed["resultadosEsperados"] as? String)
                ?: ""
            val summary = (parsed["summary"] as? String)
                ?: (parsed["resumen"] as? String)
                ?: "Resumen no especificado en el archivo JSON importado."
            val development = (parsed["development"] as? String)
                ?: (parsed["desarrollo"] as? String)
                ?: content.trim()
            val supplementary = (parsed["supplementaryMaterial"] as? String)
                ?: ""
            val synthesis = (parsed["provisionalSynthesis"] as? String)
                ?: (parsed["sintesis"] as? String)
                ?: "Síntesis provisional no incluida en el archivo JSON importado."

            val singleUrl = (parsed["url"] as? String) ?: (parsed["originalUrl"] as? String)
            val sources = if (!singleUrl.isNullOrBlank()) {
                listOf(
                    ResearchSource(
                        id = UUID.randomUUID().toString(),
                        researchId = id,
                        originalUrl = singleUrl.trim(),
                        extractionStatus = SourceExtractionStatus.PENDING,
                        verificationStatus = VerificationStatus.UNVERIFIED
                    )
                )
            } else {
                emptyList()
            }

            Result.success(
                ResearchRecord(
                    id = id,
                    title = title.trim().ifEmpty { "JSON importado" },
                    queryDescription = query.trim(),
                    expectedResults = expected.trim(),
                    createdAt = now,
                    updatedAt = now,
                    status = ResearchStatus.COMPLETED,
                    progressPercent = 100,
                    summary = summary.trim(),
                    development = development.trim(),
                    supplementaryMaterial = supplementary.trim(),
                    provisionalSynthesis = synthesis.trim(),
                    importedFrom = "JSON: $fileName",
                    sources = sources
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException("No se pudo interpretar el archivo JSON: ${e.message ?: "sintaxis inválida"}.")
            )
        }
    }

    fun importPlainText(inputStream: InputStream, fileName: String): Result<ResearchRecord> {
        return try {
            val content = readTextSafely(inputStream)
            if (content.isBlank()) {
                return Result.failure(IllegalArgumentException("El archivo de texto está vacío."))
            }
            val now = System.currentTimeMillis()
            val id = UUID.randomUUID().toString()
            val firstLine = content.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(90)
                ?: fileName.substringBeforeLast('.')

            Result.success(
                ResearchRecord(
                    id = id,
                    title = firstLine.ifBlank { "Texto importado" },
                    queryDescription = "Importado desde archivo de texto plano ($fileName). Tema original no especificado.",
                    expectedResults = "",
                    createdAt = now,
                    updatedAt = now,
                    status = ResearchStatus.COMPLETED,
                    progressPercent = 100,
                    summary = "Contenido importado desde archivo .txt sin metadatos estructurados.",
                    development = content.trim(),
                    supplementaryMaterial = "",
                    provisionalSynthesis = "Síntesis provisional: texto importado manualmente; requiere revisión.",
                    importedFrom = "TXT: $fileName",
                    sources = emptyList()
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException("Error al leer archivo de texto: ${e.message ?: "error desconocido"}.")
            )
        }
    }

    private fun extractMarkdownSection(markdown: String, heading: String): String? {
        val pattern = Regex("(?ms)^##\\s+${Regex.escape(heading)}\\s*\\n(.*?)(?=^##\\s+|\\z)")
        return pattern.find(markdown)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun readTextSafely(inputStream: InputStream): String {
        val buffer = ByteArray(8 * 1024)
        val output = java.io.ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_IMPORT_BYTES) {
                throw IllegalArgumentException("El archivo supera el límite de tamaño permitido (5 MB).")
            }
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
    }
}
