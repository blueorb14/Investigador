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
import com.example.engine.discovery.AcademicDiscoveryOrchestrator
import com.example.engine.discovery.CrossrefSearchProvider
import com.example.engine.discovery.OpenAlexKeyReadResult
import com.example.engine.discovery.OpenAlexKeyStore
import com.example.engine.discovery.OpenAlexSearchProvider
import com.example.io.DocumentFormatter
import com.example.io.RhubFormatManager
import com.example.io.ShareHelper
import com.example.io.TextImportManager
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.CandidateState
import com.example.model.DiscoveryExecutionConfig
import com.example.model.DiscoverySessionResult
import com.example.model.ImageDownloadStatus
import com.example.model.ResearchRecord
import com.example.model.ResearchStatus
import com.example.model.ResearchSummary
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
import com.example.updater.UpdateChannel
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateDownloadState
import com.example.updater.UpdatePreferences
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
    val isCheckingUpdates: Boolean = false,
    val selectedChannel: UpdateChannel = if (AppInfo.IS_BETA_CHANNEL) UpdateChannel.BETA else UpdateChannel.STABLE,
    val checkResult: UpdateCheckResult = UpdateCheckResult.Idle,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val needsUnknownSourcesPermission: Boolean = false,
    val lastCheckedAtMs: Long = 0L,
    val dismissedReleaseTag: String? = null
) {
    val availableRelease: AvailableReleaseInfo?
        get() = (checkResult as? UpdateCheckResult.UpdateAvailable)?.release

    val shouldShowHomeBanner: Boolean
        get() {
            val rel = availableRelease ?: return false
            return rel.tagName != dismissedReleaseTag &&
                rel.hasDownloadableApk &&
                rel.certCompatible != false
        }
}

class ResearchViewModel(application: Application) : AndroidViewModel(application) {

    private val database = ResearchDatabase.getInstance(application)
    val repository = ResearchRepository(
        dao = database.researchDao(),
        candidateDao = database.academicCandidateDao()
    )
    private val openAlexKeyStore = OpenAlexKeyStore(application)
    private val discoveryOrchestrator = AcademicDiscoveryOrchestrator(
        providers = listOf(
            CrossrefSearchProvider(),
            OpenAlexSearchProvider(
                apiKeyProvider = { openAlexKeyStore.getApiKeyOrNull() }
            )
        )
    )
    private val extractor = UrlExtractor()
    private val rhubManager = RhubFormatManager()
    private val textImportManager = TextImportManager(rhubManager)
    private val tokenStore = SecureTokenStore(application)
    private val updatePreferences = UpdatePreferences(application)
    private val defaultUpdateChannel = if (AppInfo.IS_BETA_CHANNEL) UpdateChannel.BETA else UpdateChannel.STABLE
    private val initialUpdateChannel = if (AppInfo.IS_BETA_CHANNEL) {
        UpdateChannel.BETA
    } else {
        updatePreferences.selectedChannel(defaultUpdateChannel)
    }
    private val installedCertSha256 = SigningInfoHelper.getInstalledCertSha256(application)
    private var updateClient = createUpdateClient(initialUpdateChannel)
    private val imagesRootDir = File(application.filesDir, ImageAssetManager.RHUB_IMAGES_DIR_NAME)
    private val imageAssetManager = ImageAssetManager(imagesRootDir)
    private val apkDownloader = ApkUpdateDownloader(
        updatesDir = File(application.cacheDir, "updates")
    )

    private fun createUpdateClient(channel: UpdateChannel): GitHubUpdateClient =
        GitHubUpdateClient(
            installedCertSha256 = installedCertSha256,
            allowPrereleases = channel.includesPrereleases,
            channel = channel
        )

    private val extractionJobs = mutableMapOf<String, Job>()
    private var discoveryJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var updateCheckJob: Job? = null

    val researches: StateFlow<List<ResearchRecord>> = repository.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val researchSummaries: StateFlow<List<ResearchSummary>> = repository.observeSummaries()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _activeTask = MutableStateFlow<ActiveTaskState?>(null)
    val activeTask: StateFlow<ActiveTaskState?> = _activeTask.asStateFlow()

    private val _updaterState = MutableStateFlow(
        UpdaterUiState(
            selectedChannel = initialUpdateChannel,
            checkResult = UpdateCheckResult.Idle,
            needsUnknownSourcesPermission = !ApkInstallerHelper.canInstallPackages(application),
            lastCheckedAtMs = updatePreferences.lastCheckAtMs(),
            dismissedReleaseTag = updatePreferences.dismissedReleaseTag()
        )
    )
    val updaterState: StateFlow<UpdaterUiState> = _updaterState.asStateFlow()

    private val _discoveryState = MutableStateFlow(DiscoveryUiState())
    val discoveryState: StateFlow<DiscoveryUiState> = _discoveryState.asStateFlow()

    private val _openAlexState = MutableStateFlow(OpenAlexSettingsState())
    val openAlexState: StateFlow<OpenAlexSettingsState> = _openAlexState.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // Limpiar cualquier credencial heredada de versiones anteriores
            if (tokenStore.hasToken()) {
                tokenStore.clearToken()
            }
            refreshOpenAlexKeyStateInternal()
            apkDownloader.cleanupOldUpdates()
            imageAssetManager.cleanupTempFiles()
        }
        if (updatePreferences.shouldAutoCheck()) {
            checkForUpdates(isManual = false)
        }
    }

    private fun refreshOpenAlexKeyStateInternal() {
        when (val readResult = openAlexKeyStore.readApiKey()) {
            is OpenAlexKeyReadResult.Present -> {
                _openAlexState.value = OpenAlexSettingsState(hasApiKey = true, recoveryWarning = null)
            }
            OpenAlexKeyReadResult.Absent -> {
                _openAlexState.value = OpenAlexSettingsState(hasApiKey = false, recoveryWarning = null)
            }
            is OpenAlexKeyReadResult.RecoveredCorrupted -> {
                _openAlexState.value = OpenAlexSettingsState(
                    hasApiKey = false,
                    recoveryWarning = readResult.userMessage
                )
            }
        }
    }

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

    fun observeCandidates(researchId: String): StateFlow<List<AcademicCandidate>> =
        repository.observeCandidates(researchId)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun saveOpenAlexApiKey(rawKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = openAlexKeyStore.saveApiKey(rawKey)
            refreshOpenAlexKeyStateInternal()
            emitMessage(
                when {
                    rawKey.trim().isEmpty() -> "API key de OpenAlex eliminada."
                    saved -> "API key de OpenAlex guardada y cifrada en este dispositivo."
                    else -> "No se pudo cifrar la API key en Android Keystore."
                }
            )
        }
    }

    fun clearOpenAlexApiKey() {
        viewModelScope.launch(Dispatchers.IO) {
            openAlexKeyStore.clearApiKey()
            refreshOpenAlexKeyStateInternal()
            emitMessage("API key de OpenAlex eliminada.")
        }
    }

    fun dismissOpenAlexRecoveryWarning() {
        viewModelScope.launch(Dispatchers.IO) {
            openAlexKeyStore.dismissRecoveryWarning()
            refreshOpenAlexKeyStateInternal()
        }
    }

    fun startAcademicDiscovery(
        researchId: String,
        query: String,
        enabledProviders: Set<AcademicProviderId>,
        consentGranted: Boolean,
        config: DiscoveryExecutionConfig = _discoveryState.value.activeConfig
    ) {
        if (!consentGranted) {
            emitMessage("Se requiere consentimiento explícito antes de consultar proveedores externos.")
            return
        }
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || enabledProviders.isEmpty()) {
            emitMessage("Indica una consulta académica y selecciona al menos un proveedor.")
            return
        }

        discoveryJob?.cancel()
        _discoveryState.update {
            it.copy(
                activeResearchId = researchId,
                isSearching = true,
                progressLabel = "Iniciando búsqueda académica…",
                lastQuery = cleanQuery,
                lastSummaries = emptyList(),
                lastStoppedReason = null,
                activeConfig = config
            )
        }

        discoveryJob = viewModelScope.launch {
            try {
                // Asegurar lectura/recuperación segura de clave antes de lanzar consulta
                withContext(Dispatchers.IO) { refreshOpenAlexKeyStateInternal() }
                val outcome = discoveryOrchestrator.discover(
                    researchId = researchId,
                    query = cleanQuery,
                    enabledProviders = enabledProviders,
                    consentGranted = true,
                    config = config,
                    onProviderProgress = { _, label ->
                        _discoveryState.update { prev ->
                            if (prev.activeResearchId == researchId) prev.copy(progressLabel = label) else prev
                        }
                    }
                )

                when (outcome) {
                    DiscoverySessionResult.ConsentRequired -> {
                        emitMessage("Se requiere consentimiento explícito antes de consultar proveedores externos.")
                    }
                    is DiscoverySessionResult.Completed -> {
                        repository.saveDiscoveredCandidates(researchId, outcome.candidates)
                        _discoveryState.update { prev ->
                            prev.copy(
                                isSearching = false,
                                progressLabel = "",
                                lastSummaries = outcome.providerSummaries,
                                lastStoppedReason = outcome.stoppedByConfigReason,
                                lastMergedDuplicatesCount = outcome.mergedDuplicatesCount,
                                lastAmbiguousDuplicatesCount = outcome.ambiguousDuplicatesCount,
                                lastElapsedMs = outcome.elapsedMs,
                                lastBytesReceived = outcome.totalBytesReceived
                            )
                        }
                        val hadErrors = outcome.providerSummaries.any { it.errorMessage != null }
                        emitMessage(
                            when {
                                outcome.wasCancelled -> "Búsqueda cancelada. Se conservaron ${outcome.candidates.size} candidatos."
                                hadErrors -> "Búsqueda completada con resultados parciales (${outcome.candidates.size} candidatos)."
                                else -> "Se descubrieron ${outcome.candidates.size} candidatos académicos (sin extraer ni verificar)."
                            }
                        )
                    }
                }
            } catch (_: CancellationException) {
                _discoveryState.update { it.copy(isSearching = false, progressLabel = "") }
                emitMessage("Búsqueda académica cancelada.")
            } finally {
                _discoveryState.update { prev ->
                    if (prev.activeResearchId == researchId) prev.copy(isSearching = false) else prev
                }
                discoveryJob = null
            }
        }
    }

    fun cancelAcademicDiscovery() {
        discoveryJob?.cancel()
    }

    fun promoteCandidate(candidateId: String, researchId: String, extractAfterPromote: Boolean) {
        viewModelScope.launch {
            val source = repository.promoteCandidateToSource(candidateId)
            if (source == null) {
                emitMessage("No se pudo promover el candidato (ya fue promovido o no tiene URL/DOI válido).")
                return@launch
            }
            if (extractAfterPromote) {
                emitMessage("Candidato promovido. Iniciando extracción de contenido…")
                extractSpecificSource(researchId, source.id)
            } else {
                emitMessage("Candidato promovido a fuente (sin extraer ni verificar).")
            }
        }
    }

    fun dismissCandidate(candidateId: String) {
        viewModelScope.launch {
            repository.updateCandidateState(candidateId, CandidateState.DISMISSED)
            emitMessage("Candidato descartado.")
        }
    }

    fun extractSpecificSource(researchId: String, sourceId: String) {
        val jobKey = "$researchId:$sourceId"
        extractionJobs[jobKey]?.cancel()
        val job = viewModelScope.launch {
            val current = repository.getById(researchId) ?: return@launch
            val target = current.sources.firstOrNull { it.id == sourceId } ?: return@launch

            _activeTask.value = ActiveTaskState(
                researchId = researchId,
                title = target.title.ifBlank { current.title },
                progressPercent = 10,
                stepLabel = "Extrayendo fuente promovida…"
            )
            try {
                val result = extractor.extract(target.originalUrl) { pct, step ->
                    _activeTask.update { prev ->
                        if (prev?.researchId == researchId) {
                            prev.copy(progressPercent = pct, stepLabel = step)
                        } else {
                            prev
                        }
                    }
                }
                val latest = repository.getById(researchId) ?: return@launch
                val updatedSource = target.copy(
                    finalUrl = result.finalUrl,
                    title = result.title.ifBlank { target.title },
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
                    diagnostics = result.diagnostics
                )
                val updatedSources = latest.sources.map { if (it.id == sourceId) updatedSource else it }
                repository.save(
                    latest.copy(
                        updatedAt = System.currentTimeMillis(),
                        sources = updatedSources
                    )
                )
                emitMessage(
                    if (result.status == SourceExtractionStatus.EXTRACTED) {
                        "Fuente extraída y guardada (solo extraída, no verificada)."
                    } else {
                        "No se pudo extraer la fuente: ${result.errorDetail ?: result.status.label}"
                    }
                )
            } finally {
                extractionJobs.remove(jobKey)
                if (_activeTask.value?.researchId == researchId) {
                    _activeTask.value = null
                }
            }
        }
        extractionJobs[jobKey] = job
    }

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

    fun shareMarkdownById(researchId: String) {
        viewModelScope.launch {
            val record = withContext(Dispatchers.IO) { repository.getById(researchId) }
            if (record == null) {
                emitMessage("No se encontró la investigación seleccionada.")
                return@launch
            }
            shareMarkdown(record)
        }
    }

    fun shareRhubById(researchId: String) {
        viewModelScope.launch {
            val record = withContext(Dispatchers.IO) { repository.getById(researchId) }
            if (record == null) {
                emitMessage("No se encontró la investigación seleccionada.")
                return@launch
            }
            shareRhub(record)
        }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        if (AppInfo.IS_BETA_CHANNEL && channel == UpdateChannel.STABLE) {
            emitMessage("El canal estable permanece bloqueado durante esta etapa de pruebas. Research Hub utiliza el canal Beta.")
            return
        }
        if (_updaterState.value.selectedChannel == channel) return
        updatePreferences.setSelectedChannel(channel)
        updateCheckJob?.cancel()
        updateCheckJob = null
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        updateClient = createUpdateClient(channel)
        _updaterState.update {
            it.copy(
                selectedChannel = channel,
                isCheckingUpdates = false,
                checkResult = UpdateCheckResult.Idle,
                downloadState = UpdateDownloadState.Idle
            )
        }
        checkForUpdates(isManual = true)
    }

    fun checkForUpdates(isManual: Boolean = true) {
        if (updateCheckJob?.isActive == true) return
        val activeChannel = _updaterState.value.selectedChannel
        val clientSnapshot = createUpdateClient(activeChannel)
        updateClient = clientSnapshot
        updateCheckJob = viewModelScope.launch {
            _updaterState.update { it.copy(isCheckingUpdates = true) }
            val result = try {
                clientSnapshot.checkForUpdates()
            } finally {
                // Siempre liberar estado activo aunque se cancele la corrutina
                if (_updaterState.value.selectedChannel == activeChannel) {
                    _updaterState.update { it.copy(isCheckingUpdates = false) }
                }
            }
            if (_updaterState.value.selectedChannel != activeChannel) return@launch
            val now = System.currentTimeMillis()
            if (result is UpdateCheckResult.UpToDate || result is UpdateCheckResult.UpdateAvailable) {
                updatePreferences.recordCheck(now)
            }
            val latestDismissed = updatePreferences.dismissedReleaseTag()
            if (result is UpdateCheckResult.UpdateAvailable && latestDismissed != result.release.tagName) {
                // Nueva versión distinta a la descartada: volver a mostrar el aviso
                if (latestDismissed != null) {
                    updatePreferences.clearDismissed()
                }
            }
            _updaterState.update { prev ->
                prev.copy(
                    isCheckingUpdates = false,
                    checkResult = result,
                    lastCheckedAtMs = if (result is UpdateCheckResult.UpToDate || result is UpdateCheckResult.UpdateAvailable) now else prev.lastCheckedAtMs,
                    dismissedReleaseTag = updatePreferences.dismissedReleaseTag()
                )
            }
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    if (isManual) {
                        val channelTag = if (result.release.isPrerelease) " (beta)" else " (estable)"
                        emitMessage("Hay una nueva versión disponible: ${result.release.displayVersion}$channelTag.")
                    }
                }
                is UpdateCheckResult.UpToDate -> {
                    if (isManual) {
                        val msg = when {
                            !result.hasAnyReleaseInChannel ->
                                "Aún no hay versiones publicadas en el canal ${result.channel.label.lowercase()}."
                            result.skippedReason != null ->
                                result.skippedReason
                            else ->
                                "Tienes la versión más reciente del canal ${result.channel.label.lowercase()}."
                        }
                        emitMessage(msg)
                    }
                }
                is UpdateCheckResult.Error -> {
                    if (isManual) {
                        emitMessage(result.message)
                    }
                }
                UpdateCheckResult.Idle -> Unit
            }
        }
    }

    fun dismissUpdateBanner() {
        val tag = _updaterState.value.availableRelease?.tagName ?: return
        updatePreferences.dismissRelease(tag)
        _updaterState.update { it.copy(dismissedReleaseTag = tag) }
    }

    fun startApkDownload(release: AvailableReleaseInfo, resumeIfPossible: Boolean = true) {
        if (!release.hasDownloadableApk) {
            emitMessage("Esta actualización no incluye un archivo de instalación disponible.")
            return
        }
        if (release.certCompatible == false) {
            emitMessage("Esta actualización tiene una firma incompatible y no se descargará para proteger tus datos.")
            return
        }
        val currentDownload = _updaterState.value.downloadState
        if (updateDownloadJob?.isActive == true) {
            val activeTag = when (currentDownload) {
                is UpdateDownloadState.Downloading -> currentDownload.releaseTag
                is UpdateDownloadState.Verifying -> currentDownload.releaseTag
                else -> null
            }
            if (activeTag == release.tagName) {
                return
            }
        }
        if (currentDownload is UpdateDownloadState.ReadyToInstall &&
            currentDownload.releaseTag == release.tagName &&
            currentDownload.apkFile.exists() &&
            currentDownload.apkFile.length() == currentDownload.fileSizeBytes
        ) {
            emitMessage("Esta actualización ya está descargada y verificada.")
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
                                stepLabel = "Comprobando compatibilidad con tu dispositivo…"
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
                        emitMessage("Actualización lista para instalar. Confirma en la pantalla de Android.")
                    } else {
                        withContext(Dispatchers.IO) { apkFile.delete() }
                        _updaterState.update { prev ->
                            prev.copy(
                                downloadState = UpdateDownloadState.Failed(
                                    releaseTag = release.tagName,
                                    reason = compatibility.userFriendlyMessage,
                                    compatibility = compatibility,
                                    canRetry = false
                                )
                            )
                        }
                        emitMessage(compatibility.userFriendlyMessage)
                    }
                } else if (outcome.wasInterrupted) {
                    _updaterState.update { prev ->
                        prev.copy(
                            downloadState = UpdateDownloadState.PausedOrInterrupted(
                                releaseTag = release.tagName,
                                fileName = fileName,
                                bytesDownloaded = outcome.bytesDownloaded,
                                totalBytes = outcome.totalBytes,
                                reason = outcome.errorMessage ?: "Se interrumpió la descarga.",
                                canResume = outcome.canResume
                            )
                        )
                    }
                    emitMessage("Descarga interrumpida. Puedes reanudarla.")
                } else {
                    _updaterState.update { prev ->
                        prev.copy(
                            downloadState = UpdateDownloadState.Failed(
                                releaseTag = release.tagName,
                                reason = outcome.errorMessage ?: "No se pudo completar la descarga.",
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
                            reason = "Descarga en pausa.",
                            canResume = savedBytes > 0L
                        )
                    )
                }
                emitMessage("Descarga en pausa.")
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
        emitMessage("Archivo temporal eliminado.")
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
            emitMessage("No se pudieron abrir los ajustes de instalación del sistema.")
        }
    }

    fun installVerifiedUpdate() {
        val state = _updaterState.value.downloadState
        if (state !is UpdateDownloadState.ReadyToInstall) {
            emitMessage("No hay una actualización lista para instalar.")
            return
        }
        when (ApkInstallerHelper.launchInstaller(getApplication(), state.apkFile)) {
            LaunchInstallResult.Launched -> {
                emitMessage("Confirma la actualización en Android para conservar tus datos.")
            }
            LaunchInstallResult.NeedsUnknownSourcesPermission -> {
                _updaterState.update { it.copy(needsUnknownSourcesPermission = true) }
                emitMessage("Permite instalar aplicaciones desde Research Hub para continuar.")
                openUnknownSourcesSettings()
            }
            is LaunchInstallResult.Error -> {
                emitMessage("No se pudo abrir el instalador de Android. Inténtalo de nuevo.")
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
        discoveryJob?.cancel()
        updateDownloadJob?.cancel()
        updateCheckJob?.cancel()
        super.onCleared()
    }
}
