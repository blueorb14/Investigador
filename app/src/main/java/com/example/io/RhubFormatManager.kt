package com.example.io

import com.example.AppInfo
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.SourceInputType
import com.example.model.VerificationStatus
import com.squareup.moshi.Moshi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class RhubFormatManager(
    private val moshi: Moshi = Moshi.Builder().build()
) {
    private val manifestAdapter = moshi.adapter(RhubManifest::class.java).indent("  ")
    private val sourcesAdapter = moshi.adapter(RhubSourcesDocument::class.java).indent("  ")
    private val infoAdapter = moshi.adapter(RhubMetadataInfo::class.java).indent("  ")

    fun exportToStream(record: ResearchRecord, outputStream: OutputStream) {
        val now = System.currentTimeMillis()
        val manifest = RhubManifest(
            formatVersion = AppInfo.RHUB_FORMAT_VERSION,
            appVersion = AppInfo.FULL_VERSION,
            appPublicVersion = AppInfo.PUBLIC_VERSION,
            researchId = record.id,
            title = record.title,
            queryDescription = record.queryDescription,
            expectedResults = record.expectedResults,
            status = record.status.name,
            progressPercent = record.progressPercent,
            createdAt = record.createdAt,
            updatedAt = record.updatedAt,
            exportedAt = now,
            summary = record.summary,
            development = record.development,
            supplementaryMaterial = record.supplementaryMaterial,
            provisionalSynthesis = record.provisionalSynthesis,
            errorMessage = record.errorMessage,
            importedFrom = record.importedFrom,
            sourceCount = record.sources.size
        )

        val sourcesDoc = RhubSourcesDocument(
            formatVersion = AppInfo.RHUB_FORMAT_VERSION,
            sources = record.sources.map { source ->
                RhubSourceEntry(
                    id = source.id,
                    inputType = source.inputType.name,
                    originalUrl = source.originalUrl,
                    finalUrl = source.finalUrl,
                    title = source.title,
                    consultedAt = source.consultedAt,
                    httpStatusCode = source.httpStatusCode,
                    extractedContent = source.extractedContent,
                    extractionStatus = source.extractionStatus.name,
                    verificationStatus = source.verificationStatus.name,
                    errorDetail = source.errorDetail,
                    localAttachmentPath = source.localAttachmentPath,
                    contentMimeType = source.contentMimeType,
                    diagnostics = source.diagnostics
                )
            }
        )

        val metadataInfo = RhubMetadataInfo(
            fullVersion = AppInfo.FULL_VERSION,
            publicVersion = AppInfo.PUBLIC_VERSION,
            exportedAtIso = DocumentFormatter.formatIsoDate(now)
        )

        ZipOutputStream(outputStream.buffered()).use { zip ->
            writeZipTextEntry(zip, "manifest.json", manifestAdapter.toJson(manifest))
            writeZipTextEntry(zip, "investigation.md", DocumentFormatter.toMarkdown(record))
            writeZipTextEntry(zip, "sources.json", sourcesAdapter.toJson(sourcesDoc))
            writeZipTextEntry(zip, "metadata/info.json", infoAdapter.toJson(metadataInfo))
        }
    }

    fun exportToBytes(record: ResearchRecord): ByteArray {
        val out = ByteArrayOutputStream()
        exportToStream(record, out)
        return out.toByteArray()
    }

    /**
     * Importa un archivo .rhub aplicando validaciones contra Zip Slip,
     * rutas absolutas, exceso de entradas y descompresión desproporcionada.
     */
    fun importFromStream(
        inputStream: InputStream,
        sourceFileName: String = "investigacion.rhub"
    ): Result<ResearchRecord> {
        return try {
            val entriesContent = LinkedHashMap<String, ByteArray>()
            var entryCount = 0
            var totalBytes = 0L
            val sandboxRoot = File("/rhub_virtual_sandbox").canonicalFile

            ZipInputStream(inputStream.buffered()).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        return Result.failure(
                            SecurityException("El archivo RHUB supera el límite permitido de entradas ($MAX_ZIP_ENTRIES).")
                        )
                    }

                    val name = entry.name
                    validateSafeEntryName(sandboxRoot, name)

                    if (!entry.isDirectory) {
                        val content = readEntrySafely(zis, MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytes)
                        totalBytes += content.size
                        if (name == "manifest.json" || name == "sources.json" || name == "investigation.md") {
                            entriesContent[name] = content
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val manifestBytes = entriesContent["manifest.json"]
                ?: return Result.failure(
                    IllegalArgumentException("El paquete RHUB no contiene manifest.json válido.")
                )

            val manifestJson = String(manifestBytes, Charsets.UTF_8)
            val manifest = manifestAdapter.fromJson(manifestJson)
                ?: return Result.failure(
                    IllegalArgumentException("No se pudo interpretar manifest.json.")
                )

            if (!manifest.format.equals("RHUB", ignoreCase = true)) {
                return Result.failure(
                    IllegalArgumentException("Formato no reconocido en manifest.json: ${manifest.format}.")
                )
            }

            val researchId = UUID.randomUUID().toString()
            val sourcesDoc = entriesContent["sources.json"]?.let {
                sourcesAdapter.fromJson(String(it, Charsets.UTF_8))
            }

            val domainSources = sourcesDoc?.sources.orEmpty().map { s ->
                ResearchSource(
                    id = UUID.randomUUID().toString(),
                    researchId = researchId,
                    inputType = SourceInputType.fromName(s.inputType),
                    originalUrl = s.originalUrl,
                    finalUrl = s.finalUrl,
                    title = s.title,
                    consultedAt = s.consultedAt,
                    httpStatusCode = s.httpStatusCode,
                    extractedContent = s.extractedContent,
                    extractionStatus = SourceExtractionStatus.fromName(s.extractionStatus),
                    verificationStatus = VerificationStatus.fromName(s.verificationStatus),
                    errorDetail = s.errorDetail,
                    localAttachmentPath = s.localAttachmentPath,
                    contentMimeType = s.contentMimeType,
                    diagnostics = s.diagnostics
                )
            }

            val record = ResearchRecord(
                id = researchId,
                title = manifest.title.ifBlank { "Investigación importada (RHUB)" },
                queryDescription = manifest.queryDescription.ifBlank { "No especificado en el archivo importado." },
                expectedResults = manifest.expectedResults,
                createdAt = manifest.createdAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                status = ResearchStatus.fromName(manifest.status),
                progressPercent = manifest.progressPercent.coerceIn(0, 100),
                summary = manifest.summary,
                development = manifest.development,
                supplementaryMaterial = manifest.supplementaryMaterial,
                provisionalSynthesis = manifest.provisionalSynthesis,
                errorMessage = manifest.errorMessage,
                importedFrom = "RHUB: $sourceFileName",
                sources = domainSources
            )
            Result.success(record)
        } catch (se: SecurityException) {
            Result.failure(se)
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException(
                    "No se pudo importar el archivo RHUB: ${e.message ?: e.javaClass.simpleName}."
                )
            )
        }
    }

    internal fun validateSafeEntryName(baseDir: File, entryName: String) {
        if (entryName.isBlank()) {
            throw SecurityException("Entrada ZIP con nombre vacío.")
        }
        if (entryName.startsWith("/") || entryName.startsWith("\\") || entryName.contains(":\\")) {
            throw SecurityException("Ruta absoluta no permitida dentro del archivo RHUB: $entryName")
        }
        if (entryName.contains('\u0000') || entryName.contains("..")) {
            throw SecurityException("Secuencia de ruta insegura detectada en RHUB: $entryName")
        }
        val resolved = File(baseDir, entryName).canonicalFile
        val basePath = baseDir.canonicalPath + File.separator
        if (!resolved.path.startsWith(basePath) && resolved.path != baseDir.canonicalPath) {
            throw SecurityException("Intento de extracción fuera del almacenamiento (Zip Slip): $entryName")
        }
    }

    private fun readEntrySafely(input: InputStream, remainingAllowed: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var readTotal = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            readTotal += read
            if (readTotal > remainingAllowed) {
                throw SecurityException(
                    "El archivo RHUB descomprimido supera el límite de seguridad (${MAX_TOTAL_UNCOMPRESSED_BYTES / (1024 * 1024)} MB)."
                )
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun writeZipTextEntry(zip: ZipOutputStream, name: String, content: String) {
        val entry = ZipEntry(name)
        zip.putNextEntry(entry)
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    companion object {
        const val MAX_ZIP_ENTRIES = 64
        const val MAX_TOTAL_UNCOMPRESSED_BYTES = 10L * 1024L * 1024L // 10 MB
    }
}
