package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppInfo
import com.example.data.ResearchDatabase
import com.example.data.ResearchRepository
import com.example.engine.ImageAssetManager
import com.example.engine.UrlExtractor
import com.example.engine.UrlValidationResult
import com.example.engine.UrlValidator
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.io.ShareHelper
import com.example.io.TextImportManager
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchStatus
import com.example.model.SourceExtractionStatus
import com.example.model.VerificationStatus
import com.example.updater.ApkCompatibilityReport
import com.example.updater.ApkInstallerHelper
import com.example.updater.ApkUpdateDownloader
import com.example.updater.AvailableReleaseInfo
import com.example.updater.GitHubUpdateClient
import com.example.updater.LaunchInstallResult
import com.example.updater.SecureTokenStore
import com.example.updater.Sha256VerificationResult
import com.example.updater.SigningInfoHelper
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateDownloadState
import com.example.updater.VersionComparator
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ActiveTaskState(
    val researchId: String,
    val title: String,
    val progressPercent: Int,
    val stepLabel: String
)

data class UpdaterUiState(
    val hasStoredToken: Boolean = false,
    val isValidatingToken: Boolean = false,
    val isCheckingUpdates: Boolean = false,
    val validationMessage: String? = null,
    val validationSuccess: Boolean? = null,
    val checkResult: UpdateCheckResult = UpdateCheckResult.NotConfigured,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val needsUnknownSourcesPermission: Boolean = false,
    val installedCertSha256: String? = null
)

class ResearchViewModel(application: Application) : AndroidViewModel(application) {

    private val database = ResearchDatabase.getInstance(application)
    val repository = ResearchRepository(database.researchDao())
    private val extractor = UrlExtractor()
    private val rhubManager = RhubFormatManager()
    private val textImportManager = TextImportManager(rhubManager)
    private val tokenStore = SecureTokenStore(application)
    private val installedCertSha256 = SigningInfoHelper.getInstalledCertSha256(application)
    private val updateClient = GitHubUpdateClient(
        installedCertSha256 = installedCertSha256
    )
    private val imagesRootDir = File(application.filesDir, ImageAssetManager.RHUB_IMAGES_DIR_NAME)
    private val imageAssetManager = ImageAssetManager(imagesRootDir)
    private val apkDownloader = ApkUpdateDownloader(
        updatesDir = File(application.cacheDir, "updates")
    )

    private val extractionJobs = mutableMapOf<String, Job>()
    private var updateDownloadJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            apkDownloader.cleanupOldUpdates()
            imageAssetManager.cleanupTempFiles()
        }
    }

    val researches: StateFlow<List<ResearchRecord>> = repository.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _activeTask = MutableStateFlow<ActiveTaskState?>(null)
    val activeTask: StateFlow<ActiveTaskState?> = _activeTask.asStateFlow()

    private val _updaterState = MutableStateFlow(
        UpdaterUiState(
            hasStoredToken = tokenStore.hasToken(),
            checkResult = if (tokenStore.hasToken()) {
                UpdateCheckResult.UpToDate(latestTag = null)
            } else {
                UpdateCheckResult.NotConfigured
            },
            needsUnknownSourcesPermission = !ApkInstallerHelper.canInstallPackages(application),
            installedCertSha256 = installedCertSha256
        )
    )
    val updaterState: StateFlow<UpdaterUiState> = _updaterState.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private val _darkThemeOverride = MutableStateFlow<Boolean?>(null)
    val darkThemeOverride: StateFlow<Boolean?> = _darkThemeOverride.asStateFlow()

    fun setDarkThemeOverride(enabled: Boolean?) {
        _darkThemeOverride.value = enabled
    }

    fun observeResearch(id: String): StateFlow<ResearchRecord?> =
        repository.observeById(id)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = null
            )

    fun createAndOptionallyExtract(
        queryDescription: String,
        expectedResults: String,
        rawUrl: String,
        onCreated: (String) -> Unit
    ) {
        val cleanQuery = queryDescription.trim()
        if (cleanQuery.isEmpty()) {
            emitMessage("Describe qué deseas investigar antes de guardar.")
            return
        }

        val cleanUrl = rawUrl.trim()
        if (cleanUrl.isNotEmpty()) {
            val validation = UrlValidator.validate(cleanUrl)
            if (validation is UrlValidationResult.Invalid) {
                emitMessage(validation.reason)
                return
            }
        }

        viewModelScope.launch {
            val created = repository.createInitialRecord(
                queryDescription = cleanQuery,
                expectedResults = expectedResults,
                url = cleanUrl
            )
            onCreated(created.id)
            if (cleanUrl.isNotEmpty()) {
                startExtraction(created.id)
            } else {
                emitMessage("Investigación guardada localmente.")
            }
        }
    }

    fun startExtraction(researchId: String) {
        extractionJobs[researchId]?.cancel()
        val job = viewModelScope.launch {
            val current = repository.getById(researchId) ?: return@launch
            val firstSource = current.sources.firstOrNull()
            if (firstSource == null) {
                emitMessage("Esta investigación no tiene una URL configurada para extraer.")
                return@launch
            }

            _activeTask.value = ActiveTaskState(
                researchId = researchId,
                title = current.title,
                progressPercent = 5,
                stepLabel = "Iniciando extracción…"
            )
            repository.updateTaskState(researchId, ResearchStatus.IN_PROGRESS, 5, null)

            try {
                val result = extractor.extract(firstSource.originalUrl) { pct, step ->
                    _activeTask.update { prev ->
                        if (prev?.researchId == researchId) {
                            prev.copy(progressPercent = pct, stepLabel = step)
                        } else {
                            prev
                        }
                    }
                    viewModelScope.launch {
                        repository.updateTaskState(researchId, ResearchStatus.IN_PROGRESS, pct, null)
                    }
                }

                val rawDiagnostics = result.diagnostics
                val finalDiagnostics = if (
                    result.status == SourceExtractionStatus.EXTRACTED &&
                    rawDiagnostics != null &&
                    rawDiagnostics.extractedImages.isNotEmpty()
                ) {
                    _activeTask.update { prev ->
                        if (prev?.researchId == researchId) {
                            prev.copy(
                                progressPercent = 90,
                                stepLabel = "Descargando y validando imágenes (${rawDiagnostics.extractedImages.size})…"
                            )
                        } else {
                            prev
                        }
                    }
                    val downloadedImages = imageAssetManager.downloadImagesForResearch(
                        researchId = researchId,
                        images = rawDiagnostics.extractedImages,
                        refererUrl = result.finalUrl ?: firstSource.originalUrl
                    )
                    rawDiagnostics.copy(
                        extractedImages = downloadedImages,
                        imagesDownloadedCount = downloadedImages.count { it.downloadStatus == ImageDownloadStatus.DOWNLOADED },
                        imagesFailedCount = downloadedImages.count { it.downloadStatus == ImageDownloadStatus.FAILED }
                    )
                } else {
                    rawDiagnostics
                }

                val latest = repository.getById(researchId) ?: return@launch
                val updatedSource = firstSource.copy(
                    finalUrl = result.finalUrl,
                    title = result.title,
                    consultedAt = result.consultedAt,
                    httpStatusCode = result.httpStatusCode,
                    extractedContent = result.extractedText,
                    extractionStatus = result.status,
                    verificationStatus = if (result.status == SourceExtractionStatus.EXTRACTED) {
                        VerificationStatus.EXTRACTED_ONLY
                    } else {
                        VerificationStatus.UNVERIFIED
                    },
                    errorDetail = result.errorDetail,
                    contentMimeType = result.contentMimeType,
                    diagnostics = finalDiagnostics
                )

                val newStatus = when (result.status) {
                    SourceExtractionStatus.EXTRACTED -> ResearchStatus.COMPLETED
                    SourceExtractionStatus.CANCELLED -> ResearchStatus.CANCELLED
                    else -> ResearchStatus.ERROR
                }

                val supplementary = DocumentFormatter.buildSupplementaryMaterial(updatedSource)
                val updatedRecord = latest.copy(
                    title = if (latest.title == "Investigación sin título" && result.title.isNotBlank()) {
                        result.title
                    } else {
                        latest.title
                    },
                    status = newStatus,
                    progressPercent = if (newStatus == ResearchStatus.COMPLETED) 100 else 0,
                    errorMessage = if (newStatus == ResearchStatus.COMPLETED) null else result.errorDetail,
                    updatedAt = System.currentTimeMillis(),
                    sources = listOf(updatedSource) + latest.sources.drop(1),
                    summary = DocumentFormatter.buildSummaryFromExtraction(latest, updatedSource),
                    development = if (newStatus == ResearchStatus.COMPLETED) {
                        result.extractedText
                    } else {
                        latest.development
                    },
                    supplementaryMaterial = supplementary.ifBlank { latest.supplementaryMaterial },
                    provisionalSynthesis = DocumentFormatter.buildProvisionalSynthesis(
                        latest,
                        updatedSource
                    )
                )
                repository.save(updatedRecord)

                emitMessage(
                    when (newStatus) {
                        ResearchStatus.COMPLETED -> "Extracción completada y guardada localmente."
                        ResearchStatus.CANCELLED -> "Extracción cancelada."
                        else -> "Incidencia: ${result.errorDetail ?: result.status.label}"
                    }
                )
            } catch (_: CancellationException) {
                val latest = repository.getById(researchId)
                if (latest != null) {
                    val cancelledSource = firstSource.copy(
                        extractionStatus = SourceExtractionStatus.CANCELLED,
                        errorDetail = "Operación cancelada por el usuario."
                    )
                    repository.save(
                        latest.copy(
                            status = ResearchStatus.CANCELLED,
                            progressPercent = 0,
                            errorMessage = "Operación cancelada por el usuario.",
                            updatedAt = System.currentTimeMillis(),
                            sources = listOf(cancelledSource) + latest.sources.drop(1)
                        )
                    )
                }
                emitMessage("Operación cancelada.")
            } finally {
                extractionJobs.remove(researchId)
                if (_activeTask.value?.researchId == researchId) {
                    _activeTask.value = null
                }
            }
        }
        extractionJobs[researchId] = job
    }

    fun cancelExtraction(researchId: String) {
        val job = extractionJobs[researchId]
        if (job != null && job.isActive) {
            job.cancel()
        } else {
            viewModelScope.launch {
                repository.updateTaskState(
                    researchId,
                    ResearchStatus.CANCELLED,
                    0,
                    "Operación cancelada por el usuario."
                )
                emitMessage("Estado actualizado a cancelada.")
            }
        }
    }

    fun updateResearchContent(
        id: String,
        title: String,
        queryDescription: String,
        expectedResults: String,
        summary: String,
        development: String,
        supplementaryMaterial: String,
        provisionalSynthesis: String
    ) {
        viewModelScope.launch {
            repository.updateMetadata(
                id = id,
                title = title,
                queryDescription = queryDescription,
                expectedResults = expectedResults,
                summary = summary,
                development = development,
                supplementaryMaterial = supplementaryMaterial,
                provisionalSynthesis = provisionalSynthesis
            )
            emitMessage("Cambios guardados en la base de datos local.")
        }
    }

    fun deleteResearch(id: String, onDeleted: () -> Unit = {}) {
        extractionJobs[id]?.cancel()
        viewModelScope.launch {
            repository.deleteById(id)
            withContext(Dispatchers.IO) {
                imageAssetManager.cleanupResearchImages(id)
            }
            emitMessage("Investigación eliminada.")
            onDeleted()
        }
    }

    fun importFromUri(uri: Uri, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                val fileName = ShareHelper.resolveDisplayName(ctx, uri)
                val mime = ctx.contentResolver.getType(uri)
                val stream = ctx.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure<ResearchRecord>(
                        IllegalArgumentException("No se pudo abrir el archivo seleccionado.")
                    )
                stream.use { input ->
                    textImportManager.importByExtension(
                        inputStream = input,
                        fileName = fileName,
                        mimeType = mime,
                        targetImagesDir = imagesRootDir
                    )
                }
            }

            result.fold(
                onSuccess = { record ->
                    repository.save(record)
                    emitMessage("Archivo importado: ${record.title}")
                    onImported(record.id)
                },
                onFailure = { error ->
                    emitMessage(error.message ?: "No se pudo importar el archivo.")
                }
            )
        }
    }

    fun exportMarkdownToUri(record: ResearchRecord, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("No se pudo abrir destino de guardado.")
                    out.use { stream ->
                        stream.write(DocumentFormatter.toMarkdown(record).toByteArray(Charsets.UTF_8))
                    }
                }
            }
            emitMessage(
                result.fold(
                    onSuccess = { "Documento Markdown (.md) exportado correctamente." },
                    onFailure = { "Error al exportar Markdown: ${it.message ?: "error desconocido"}." }
                )
            )
        }
    }

    fun exportRhubToUri(record: ResearchRecord, uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("No se pudo abrir destino de guardado.")
                    out.use { stream ->
                        rhubManager.exportToStream(record, stream)
                    }
                }
            }
            emitMessage(
                result.fold(
                    onSuccess = { "Paquete RHUB (.rhub) exportado correctamente." },
                    onFailure = { "Error al exportar RHUB: ${it.message ?: "error desconocido"}." }
                )
            )
        }
    }

    fun copyMarkdown(record: ResearchRecord) {
        ShareHelper.copyMarkdownToClipboard(getApplication(), record)
        emitMessage("Contenido Markdown copiado al portapapeles.")
    }

    fun shareMarkdown(record: ResearchRecord) {
        ShareHelper.shareMarkdown(getApplication(), record).onFailure {
            emitMessage("No se pudo abrir Sharesheet: ${it.message ?: "error"}.")
        }
    }

    fun shareRhub(record: ResearchRecord) {
        ShareHelper.shareRhub(getApplication(), record, rhubManager).onFailure {
            emitMessage("No se pudo compartir paquete RHUB: ${it.message ?: "error"}.")
        }
    }

    fun saveAndValidateGitHubToken(rawToken: String) {
        val clean = rawToken.trim()
        if (clean.isEmpty()) {
            _updaterState.update {
                it.copy(
                    validationMessage = "Introduce un token personal de GitHub.",
                    validationSuccess = false
                )
            }
            return
        }

        viewModelScope.launch {
            _updaterState.update {
                it.copy(
                    isValidatingToken = true,
                    validationMessage = null,
                    validationSuccess = null
                )
            }
            val validation = updateClient.validateToken(clean)
            if (validation.isValid) {
                val saveResult = tokenStore.saveToken(clean)
                if (saveResult.isSuccess) {
                    _updaterState.update {
                        it.copy(
                            hasStoredToken = true,
                            isValidatingToken = false,
                            validationMessage = "${validation.message} Token cifrado con Android Keystore.",
                            validationSuccess = true
                        )
                    }
                } else {
                    _updaterState.update {
                        it.copy(
                            isValidatingToken = false,
                            validationMessage = saveResult.exceptionOrNull()?.message
                                ?: "Error al cifrar el token.",
                            validationSuccess = false
                        )
                    }
                }
            } else {
                _updaterState.update {
                    it.copy(
                        isValidatingToken = false,
                        validationMessage = validation.message,
                        validationSuccess = false
                    )
                }
            }
        }
    }

    fun checkGitHubUpdates() {
        val token = tokenStore.getToken()
        if (token.isNullOrBlank()) {
            _updaterState.update {
                it.copy(
                    hasStoredToken = false,
                    checkResult = UpdateCheckResult.NotConfigured
                )
            }
            emitMessage("Configura primero un token de acceso de GitHub.")
            return
        }

        viewModelScope.launch {
            _updaterState.update { it.copy(isCheckingUpdates = true) }
            val result = updateClient.checkForUpdates(token)
            _updaterState.update {
                it.copy(
                    isCheckingUpdates = false,
                    checkResult = result
                )
            }
            when (result) {
                is UpdateCheckResult.UpdateAvailable ->
                    emitMessage("Nueva versión disponible: ${VersionComparator.displayVersionLabel(result.release.tagName)}")
                is UpdateCheckResult.UpToDate ->
                    emitMessage(
                        if (result.latestTag != null) {
                            "Tienes la versión más reciente (${AppInfo.PUBLIC_VERSION})."
                        } else {
                            "No hay releases publicadas todavía en ${AppInfo.REPO_FULL_NAME}."
                        }
                    )
                is UpdateCheckResult.Error -> emitMessage(result.message)
                UpdateCheckResult.NotConfigured -> Unit
            }
        }
    }

    fun clearGitHubToken() {
        updateDownloadJob?.cancel()
        tokenStore.clearToken()
        viewModelScope.launch(Dispatchers.IO) { apkDownloader.cleanupOldUpdates() }
        _updaterState.value = UpdaterUiState(
            hasStoredToken = false,
            checkResult = UpdateCheckResult.NotConfigured,
            validationMessage = "Credenciales de GitHub eliminadas del dispositivo.",
            validationSuccess = null,
            downloadState = UpdateDownloadState.Idle,
            needsUnknownSourcesPermission = !ApkInstallerHelper.canInstallPackages(getApplication()),
            installedCertSha256 = installedCertSha256
        )
        emitMessage("Token eliminado.")
    }

    fun startApkDownload(release: AvailableReleaseInfo, resumeIfPossible: Boolean = true) {
        val token = tokenStore.getToken()
        if (token.isNullOrBlank()) {
            emitMessage("Configura primero un token de acceso de GitHub.")
            return
        }
        updateDownloadJob?.cancel()
        val fileName = apkDownloader.safeApkFileName(release)
        val initialBytes = if (resumeIfPossible) apkDownloader.getPartialBytes(release) else 0L
        _updaterState.update {
            it.copy(
                downloadState = UpdateDownloadState.Downloading(
                    releaseTag = release.tagName,
                    fileName = fileName,
                    bytesDownloaded = initialBytes,
                    totalBytes = release.apkSizeBytes ?: 0L,
                    isResumed = initialBytes > 0L
                )
            )
        }

        updateDownloadJob = viewModelScope.launch {
            try {
                val outcome = apkDownloader.downloadAndVerify(
                    release = release,
                    token = token,
                    allowResume = resumeIfPossible,
                    onProgress = { downloaded, total, isResumed ->
                        _updaterState.update { prev ->
                            prev.copy(
                                downloadState = UpdateDownloadState.Downloading(
                                    releaseTag = release.tagName,
                                    fileName = fileName,
                                    bytesDownloaded = downloaded,
                                    totalBytes = total,
                                    isResumed = isResumed
                                )
                            )
                        }
                    },
                    onVerifying = { stepLabel ->
                        _updaterState.update { prev ->
                            prev.copy(
                                downloadState = UpdateDownloadState.Verifying(
                                    releaseTag = release.tagName,
                                    stepLabel = stepLabel
                                )
                            )
                        }
                    }
                )

                val apkFile = outcome.apkFile
                val shaResult = outcome.sha256Result
                if (apkFile != null && shaResult is Sha256VerificationResult.Match) {
                    _updaterState.update { prev ->
                        prev.copy(
                            downloadState = UpdateDownloadState.Verifying(
                                releaseTag = release.tagName,
                                stepLabel = "Comprobando paquete, versionCode y firma…"
                            )
                        )
                    }
                    val compatibility = withContext(Dispatchers.IO) {
                        ApkInstallerHelper.inspectApkCompatibility(
                            context = getApplication(),
                            apkFile = apkFile,
                            installedVersionCodeOverride = AppInfo.VERSION_CODE.toLong(),
                            installedCertSha256Override = installedCertSha256
                        )
                    }

                    if (compatibility.isCompatible) {
                        _updaterState.update { prev ->
                            prev.copy(
                                downloadState = UpdateDownloadState.ReadyToInstall(
                                    releaseTag = release.tagName,
                                    apkFile = apkFile,
                                    fileSizeBytes = apkFile.length(),
                                    verifiedSha256 = shaResult.computedSha256,
                                    sha256SourceLabel = shaResult.sourceLabel,
                                    compatibility = compatibility
                                ),
                                needsUnknownSourcesPermission = !ApkInstallerHelper.canInstallPackages(getApplication())
                            )
                        }
                        emitMessage("Actualización descargada y verificada. Revisa y confirma la instalación.")
                    } else {
                        // Elimina APK incompatible por seguridad para no dejar residuos inservibles
                        withContext(Dispatchers.IO) { apkFile.delete() }
                        _updaterState.update { prev ->
                            prev.copy(
                                downloadState = UpdateDownloadState.Failed(
                                    releaseTag = release.tagName,
                                    reason = compatibility.message,
                                    computedSha256 = shaResult.computedSha256,
                                    expectedSha256 = shaResult.expectedSha256,
                                    compatibility = compatibility,
                                    canRetry = false
                                )
                            )
                        }
                        emitMessage(compatibility.message)
                    }
                } else if (outcome.wasInterrupted) {
                    _updaterState.update { prev ->
                        prev.copy(
                            downloadState = UpdateDownloadState.PausedOrInterrupted(
                                releaseTag = release.tagName,
                                fileName = fileName,
                                bytesDownloaded = outcome.bytesDownloaded,
                                totalBytes = outcome.totalBytes,
                                reason = outcome.errorMessage ?: "Descarga interrumpida.",
                                canResume = outcome.canResume
                            )
                        )
                    }
                    emitMessage("Descarga interrumpida. Puedes reanudarla.")
                } else {
                    val computed = when (shaResult) {
                        is Sha256VerificationResult.Mismatch -> shaResult.computedSha256
                        is Sha256VerificationResult.MissingReference -> shaResult.computedSha256
                        else -> null
                    }
                    val expected = (shaResult as? Sha256VerificationResult.Mismatch)?.expectedSha256
                    _updaterState.update { prev ->
                        prev.copy(
                            downloadState = UpdateDownloadState.Failed(
                                releaseTag = release.tagName,
                                reason = outcome.errorMessage ?: "No se pudo completar la descarga.",
                                computedSha256 = computed,
                                expectedSha256 = expected,
                                canRetry = true
                            )
                        )
                    }
                    emitMessage(outcome.errorMessage ?: "No se pudo completar la descarga.")
                }
            } catch (_: CancellationException) {
                val savedBytes = apkDownloader.getPartialBytes(release)
                _updaterState.update { prev ->
                    prev.copy(
                        downloadState = UpdateDownloadState.PausedOrInterrupted(
                            releaseTag = release.tagName,
                            fileName = fileName,
                            bytesDownloaded = savedBytes,
                            totalBytes = release.apkSizeBytes ?: 0L,
                            reason = "Descarga pausada por el usuario.",
                            canResume = savedBytes > 0L
                        )
                    )
                }
                emitMessage("Descarga pausada.")
            } finally {
                updateDownloadJob = null
            }
        }
    }

    fun pauseOrCancelApkDownload() {
        updateDownloadJob?.cancel()
    }

    fun discardDownloadedUpdate() {
        updateDownloadJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            apkDownloader.cleanupOldUpdates()
        }
        _updaterState.update { it.copy(downloadState = UpdateDownloadState.Idle) }
        emitMessage("Archivo temporal de actualización eliminado.")
    }

    fun refreshInstallPermissionState() {
        _updaterState.update {
            it.copy(needsUnknownSourcesPermission = !ApkInstallerHelper.canInstallPackages(getApplication()))
        }
    }

    fun openUnknownSourcesSettings() {
        runCatching {
            val intent = ApkInstallerHelper.createUnknownSourcesSettingsIntent(getApplication())
            getApplication<Application>().startActivity(intent)
        }.onFailure {
            emitMessage("No se pudieron abrir los ajustes de instalación de apps desconocidas.")
        }
    }

    fun installVerifiedUpdate() {
        val state = _updaterState.value.downloadState
        if (state !is UpdateDownloadState.ReadyToInstall) {
            emitMessage("No hay una actualización verificada lista para instalar.")
            return
        }
        when (val result = ApkInstallerHelper.launchInstaller(getApplication(), state.apkFile)) {
            LaunchInstallResult.Launched -> {
                emitMessage("Abriendo instalador de Android. Confirma para actualizar sin perder tus datos.")
            }
            LaunchInstallResult.NeedsUnknownSourcesPermission -> {
                _updaterState.update { it.copy(needsUnknownSourcesPermission = true) }
                emitMessage("Autoriza la instalación de apps desconocidas para continuar.")
                openUnknownSourcesSettings()
            }
            is LaunchInstallResult.Error -> {
                emitMessage(result.message)
            }
        }
    }

    fun formatAssetSize(bytes: Long?): String = updateClient.formatBytes(bytes)

    fun openExternalUrl(url: String) {
        ShareHelper.openExternalUrl(getApplication(), url).onFailure {
            emitMessage("No se encontró un navegador para abrir el enlace.")
        }
    }

    fun emitMessage(message: String) {
        _uiMessages.tryEmit(message)
    }

    override fun onCleared() {
        extractionJobs.values.forEach { it.cancel() }
        updateDownloadJob?.cancel()
        super.onCleared()
    }
}
