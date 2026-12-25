package com.example.engine

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.io.DocumentFormatter
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import java.io.File

/**
 * Worker persistente (WorkManager) para completar extracciones de URL
 * si el usuario minimiza la aplicación mientras la tarea está en curso.
 */
class ResearchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val researchId = inputData.getString(KEY_RESEARCH_ID) ?: return Result.failure()
        val repository = ResearchRepository(ResearchDatabase.getInstance(applicationContext).researchDao())
        val record = repository.getById(researchId) ?: return Result.failure()
        val targetSource = record.sources.firstOrNull() ?: return Result.success()

        repository.updateTaskState(researchId, ResearchStatus.IN_PROGRESS, 5, null)

        val extractor = UrlExtractor()
        val extraction = extractor.extract(targetSource.originalUrl) { pct, label ->
            setProgressAsync(workDataOf(KEY_PROGRESS to pct, KEY_STEP_LABEL to label))
        }

        if (isStopped || extraction.status == SourceExtractionStatus.CANCELLED) {
            val cancelledSource = targetSource.copy(
                extractionStatus = SourceExtractionStatus.CANCELLED,
                errorDetail = "Operación cancelada por el usuario."
            )
            repository.save(
                record.copy(
                    status = ResearchStatus.CANCELLED,
                    progressPercent = 0,
                    errorMessage = "Extracción cancelada.",
                    updatedAt = System.currentTimeMillis(),
                    sources = listOf(cancelledSource) + record.sources.drop(1)
                )
            )
            return Result.success()
        }

        val rawDiagnostics = extraction.diagnostics
        val finalDiagnostics = if (
            extraction.status == SourceExtractionStatus.EXTRACTED &&
            rawDiagnostics != null &&
            rawDiagnostics.extractedImages.isNotEmpty()
        ) {
            setProgressAsync(workDataOf(KEY_PROGRESS to 90, KEY_STEP_LABEL to "Descargando imágenes locales…"))
            val imageManager = ImageAssetManager(File(applicationContext.filesDir, ImageAssetManager.RHUB_IMAGES_DIR_NAME))
            val downloadedImages = imageManager.downloadImagesForResearch(
                researchId = researchId,
                images = rawDiagnostics.extractedImages,
                refererUrl = extraction.finalUrl ?: targetSource.originalUrl
            )
            rawDiagnostics.copy(
                extractedImages = downloadedImages,
                imagesDownloadedCount = downloadedImages.count { it.downloadStatus == ImageDownloadStatus.DOWNLOADED },
                imagesFailedCount = downloadedImages.count { it.downloadStatus == ImageDownloadStatus.FAILED }
            )
        } else {
            rawDiagnostics
        }

        val updatedSource = targetSource.copy(
            finalUrl = extraction.finalUrl,
            title = extraction.title,
            consultedAt = extraction.consultedAt,
            httpStatusCode = extraction.httpStatusCode,
            extractedContent = extraction.extractedText,
            extractionStatus = extraction.status,
            verificationStatus = if (extraction.status == SourceExtractionStatus.EXTRACTED) {
                VerificationStatus.EXTRACTED_ONLY
            } else {
                VerificationStatus.UNVERIFIED
            },
            errorDetail = extraction.errorDetail,
            contentMimeType = extraction.contentMimeType,
            diagnostics = finalDiagnostics
        )

        val isSuccess = extraction.status == SourceExtractionStatus.EXTRACTED
        val supplementary = DocumentFormatter.buildSupplementaryMaterial(updatedSource)
        val updatedRecord = record.copy(
            title = if (record.title.isBlank() && extraction.title.isNotBlank()) {
                extraction.title
            } else {
                record.title
            },
            status = if (isSuccess) ResearchStatus.COMPLETED else ResearchStatus.ERROR,
            progressPercent = if (isSuccess) 100 else 0,
            errorMessage = if (isSuccess) null else extraction.errorDetail,
            updatedAt = System.currentTimeMillis(),
            sources = listOf(updatedSource) + record.sources.drop(1),
            summary = DocumentFormatter.buildSummaryFromExtraction(record, updatedSource),
            development = if (isSuccess) extraction.extractedText else record.development,
            supplementaryMaterial = supplementary.ifBlank { record.supplementaryMaterial },
            provisionalSynthesis = DocumentFormatter.buildProvisionalSynthesis(record, updatedSource)
        )

        repository.save(updatedRecord)
        return Result.success()
    }

    companion object {
        const val KEY_RESEARCH_ID = "research_id"
        const val KEY_PROGRESS = "progress"
        const val KEY_STEP_LABEL = "step_label"
        const val UNIQUE_WORK_PREFIX = "research_extract_"
    }
}
