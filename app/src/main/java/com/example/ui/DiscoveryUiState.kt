package com.example.ui

import com.example.model.AcademicProviderId
import com.example.model.DiscoveryExecutionConfig
import com.example.model.ProviderExecutionSummary

data class DiscoveryUiState(
    val activeResearchId: String? = null,
    val isSearching: Boolean = false,
    val progressLabel: String = "",
    val lastQuery: String = "",
    val lastSummaries: List<ProviderExecutionSummary> = emptyList(),
    val lastStoppedReason: String? = null,
    val lastMergedDuplicatesCount: Int = 0,
    val lastAmbiguousDuplicatesCount: Int = 0,
    val lastElapsedMs: Long = 0L,
    val lastBytesReceived: Long = 0L,
    val activeConfig: DiscoveryExecutionConfig = DiscoveryExecutionConfig(
        maxApiResultPagesPerProvider = 1,
        resultsPerApiPage = 10,
        maxConcurrency = 2,
        isCalibratedForDevice = false
    )
) {
    fun isRunningFor(researchId: String): Boolean = isSearching && activeResearchId == researchId

    fun summariesFor(researchId: String): List<ProviderExecutionSummary> =
        if (activeResearchId == researchId) lastSummaries else emptyList()
}

data class OpenAlexSettingsState(
    val hasApiKey: Boolean = false,
    val recoveryWarning: String? = null
)

data class AcademicConsentSelection(
    val query: String,
    val enabledProviders: Set<AcademicProviderId> = setOf(
        AcademicProviderId.CROSSREF,
        AcademicProviderId.OPENALEX
    )
)
