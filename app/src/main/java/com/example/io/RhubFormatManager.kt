package com.example.io

import com.example.AppInfo
import com.example.engine.ImageAssetManager
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchSource
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import com.example.model.SourceInputType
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

        // Preparar imágenes locales verificadas para empaquetar bajo images/ sin filtrar rutas del dispositivo
        val imageBinaries = LinkedHashMap<String, ByteArray>()
        val pathToArchiveEntry = LinkedHashMap<String, String>()
        var totalImageBytes = 0L
        val packagedSources = record.sources.mapIndexed { srcIdx, source ->
            val diag = source.diagnostics
            val updatedDiag = if (diag != null && diag.extractedImages.isNotEmpty()) {
                val mappedImages = diag.extractedImages.mapIndexed { imgIdx, img ->
                    val localPath = img.localPath
                    if (!localPath.isNullOrBlank()) {
                        val file = File(localPath)
                        if (!file.isFile) {
                            img.copy(
                                localPath = null,
                                byteSize = null,
                                downloadStatus = ImageDownloadStatus.FAILED,
                                errorReason = "El archivo local de la imagen no existía al exportar el paquete RHUB."
                            )
                        } else {
                            val fileLen = file.length()
                            if (fileLen <= 0L) {
                                img.copy(
                                    localPath = null,
                                    byteSize = null,
                                    downloadStatus = ImageDownloadStatus.FAILED,
                                    errorReason = "El archivo local de la imagen estaba vacío al exportar el paquete RHUB."
                                )
                            } else if (fileLen > ImageAssetManager.MAX_IMAGE_BYTES) {
                                img.copy(
                                    localPath = null,
                                    byteSize = fileLen,
                                    downloadStatus = ImageDownloadStatus.SKIPPED_LIMIT,
                                    errorReason = "Imagen omitida del paquete RHUB por superar el límite individual (${ImageAssetManager.MAX_IMAGE_BYTES / (1024 * 1024)} MB)."
                                )
                            } else {
                                val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
                                val existingEntry = pathToArchiveEntry[canonical]
                                if (existingEntry != null) {
                                    val existingBytes = imageBinaries[existingEntry]
                                    val existingMagic = existingBytes?.let { ImageAssetManager.detectImageMagic(it) }
                                    img.copy(
                                        localPath = "$RHUB_ZIP_PREFIX$existingEntry",
                                        mimeType = existingMagic?.mimeType ?: img.mimeType,
                                        byteSize = existingBytes?.size?.toLong() ?: img.byteSize,
                                        downloadStatus = ImageDownloadStatus.DOWNLOADED,
                                        errorReason = null
                                    )
                                } else {
                                    val bytes = runCatching { file.readBytes() }.getOrNull()
                                    if (bytes == null) {
                                        img.copy(
                                            localPath = null,
                                            byteSize = null,
                                            downloadStatus = ImageDownloadStatus.FAILED,
                                            errorReason = "No se pudo leer el archivo local de la imagen al exportar el paquete RHUB."
                                        )
                                    } else {
                                        val magic = ImageAssetManager.detectImageMagic(bytes)
                                        if (magic == null) {
                                            img.copy(
                                                localPath = null,
                                                byteSize = null,
                                                downloadStatus = ImageDownloadStatus.UNSUPPORTED_FORMAT,
                                                errorReason = "El archivo local no tiene un formato de imagen compatible al exportar el paquete RHUB."
                                            )
                                        } else if (totalImageBytes + bytes.size > MAX_TOTAL_IMAGES_ARCHIVE_BYTES) {
                                            img.copy(
                                                localPath = null,
                                                byteSize = bytes.size.toLong(),
                                                downloadStatus = ImageDownloadStatus.SKIPPED_LIMIT,
                                                errorReason = "Imagen omitida del paquete RHUB por alcanzar el límite total de imágenes (${MAX_TOTAL_IMAGES_ARCHIVE_BYTES / (1024 * 1024)} MB)."
                                            )
                                        } else {
                                            val safeId = ImageAssetManager.sanitizeSegment(img.id.ifBlank { "img_${imgIdx + 1}" })
                                            val entryName = "images/s${srcIdx + 1}_$safeId.${magic.extension}"
                                            imageBinaries[entryName] = bytes
                                            totalImageBytes += bytes.size
                                            pathToArchiveEntry[canonical] = entryName
                                            img.copy(
                                                localPath = "$RHUB_ZIP_PREFIX$entryName",
                                                mimeType = magic.mimeType,
                                                byteSize = bytes.size.toLong(),
                                                downloadStatus = ImageDownloadStatus.DOWNLOADED,
                                                errorReason = null
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (img.downloadStatus == ImageDownloadStatus.DOWNLOADED) {
                        img.copy(
                            localPath = null,
                            downloadStatus = ImageDownloadStatus.DETECTED,
                            errorReason = img.errorReason ?: "Metadatos sin archivo local disponible al exportar el paquete RHUB."
                        )
                    } else {
                        img
                    }
                }
                diag.copy(
                    extractedImages = mappedImages,
                    imagesDownloadedCount = mappedImages.count {
                        it.downloadStatus == ImageDownloadStatus.DOWNLOADED && !it.localPath.isNullOrBlank()
                    },
                    imagesFailedCount = mappedImages.count { it.downloadStatus == ImageDownloadStatus.FAILED }
                )
            } else {
                diag
            }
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
                diagnostics = updatedDiag
            )
        }

        val sourcesDoc = RhubSourcesDocument(
            formatVersion = AppInfo.RHUB_FORMAT_VERSION,
            sources = packagedSources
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
            imageBinaries.forEach { (entryName, bytes) ->
                val entry = ZipEntry(entryName)
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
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
        sourceFileName: String = "investigacion.rhub",
        targetImagesDir: File? = null
    ): Result<ResearchRecord> {
        return try {
            val entriesContent = LinkedHashMap<String, ByteArray>()
            val imageEntries = LinkedHashMap<String, ByteArray>()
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
                        val remainingGlobal = MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytes
                        val isImageEntry = name.startsWith("images/") && !name.endsWith("/")
                        val allowedForEntry = if (isImageEntry) {
                            minOf(remainingGlobal, ImageAssetManager.MAX_IMAGE_BYTES)
                        } else {
                            remainingGlobal
                        }
                        val content = readEntrySafely(zis, allowedForEntry)
                        totalBytes += content.size
                        when {
                            name == "manifest.json" || name == "sources.json" || name == "investigation.md" ->
                                entriesContent[name] = content
                            isImageEntry && content.isNotEmpty() ->
                                imageEntries[name] = content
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

            // Restaurar imágenes verificadas en targetImagesDir/<researchId>/ si se proporcionó directorio
            val restoredPaths = LinkedHashMap<String, Pair<File, ImageAssetManager.ImageMagic>>()
            if (targetImagesDir != null && imageEntries.isNotEmpty()) {
                val destDir = File(targetImagesDir, ImageAssetManager.sanitizeSegment(researchId)).apply { mkdirs() }
                for ((entryName, bytes) in imageEntries) {
                    val magic = ImageAssetManager.detectImageMagic(bytes) ?: continue
                    val baseName = ImageAssetManager.sanitizeSegment(
                        entryName.removePrefix("images/").substringBeforeLast('.')
                    )
                    val targetFile = File(destDir, "$baseName.${magic.extension}")
                    if (!ImageAssetManager.isInsideDirectory(targetFile, destDir)) continue
                    targetFile.writeBytes(bytes)
                    restoredPaths[entryName] = targetFile to magic
                }
            }

            val domainSources = sourcesDoc?.sources.orEmpty().map { s ->
                val rawDiag = s.diagnostics
                val restoredDiag = if (rawDiag != null && rawDiag.extractedImages.isNotEmpty()) {
                    val remappedImages = rawDiag.extractedImages.map { img ->
                        val ref = img.localPath
                        if (!ref.isNullOrBlank() && ref.startsWith(RHUB_ZIP_PREFIX)) {
                            val entryName = ref.removePrefix(RHUB_ZIP_PREFIX)
                            val restored = restoredPaths[entryName]
                            if (restored != null) {
                                img.copy(
                                    localPath = restored.first.absolutePath,
                                    mimeType = restored.second.mimeType,
                                    byteSize = restored.first.length(),
                                    downloadStatus = ImageDownloadStatus.DOWNLOADED,
                                    errorReason = null
                                )
                            } else {
                                img.copy(
                                    localPath = null,
                                    downloadStatus = if (targetImagesDir != null) ImageDownloadStatus.FAILED else ImageDownloadStatus.DETECTED,
                                    errorReason = if (targetImagesDir != null) "Imagen no incluida o inválida dentro del paquete RHUB." else null
                                )
                            }
                        } else if (!ref.isNullOrBlank()) {
                            // Seguridad 0.3: nunca confiar en rutas locales arbitrarias provenientes de un archivo .rhub externo
                            img.copy(
                                localPath = null,
                                downloadStatus = if (img.downloadStatus == ImageDownloadStatus.DOWNLOADED) {
                                    ImageDownloadStatus.DETECTED
                                } else {
                                    img.downloadStatus
                                }
                            )
                        } else if (img.downloadStatus == ImageDownloadStatus.DOWNLOADED) {
                            // Compatibilidad con paquetes RHUB antiguos que conservaban DOWNLOADED sin binario
                            img.copy(
                                localPath = null,
                                downloadStatus = ImageDownloadStatus.DETECTED,
                                errorReason = img.errorReason ?: "El paquete RHUB no contenía el archivo binario de esta imagen."
                            )
                        } else {
                            img
                        }
                    }
                    rawDiag.copy(
                        extractedImages = remappedImages,
                        imagesDownloadedCount = remappedImages.count {
                            it.downloadStatus == ImageDownloadStatus.DOWNLOADED && !it.localPath.isNullOrBlank()
                        },
                        imagesFailedCount = remappedImages.count { it.downloadStatus == ImageDownloadStatus.FAILED }
                    )
                } else {
                    rawDiag
                }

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
                    diagnostics = restoredDiag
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
        const val MAX_ZIP_ENTRIES = 128
        const val MAX_TOTAL_UNCOMPRESSED_BYTES = 25L * 1024L * 1024L // 25 MB
        const val MAX_TOTAL_IMAGES_ARCHIVE_BYTES = 12L * 1024L * 1024L // 12 MB
        const val RHUB_ZIP_PREFIX = "rhub-zip:"
    }
}
