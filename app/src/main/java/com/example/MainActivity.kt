package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.io.DocumentFormatter
import com.example.model.ResearchRecord
import com.example.ui.ResearchViewModel
import com.example.ui.navigation.AppRoutes
import com.example.ui.navigation.TopLevelDestination
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NewResearchScreen
import com.example.ui.screens.ResearchDetailScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ResearchHubTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ResearchHubApp()
        }
    }
}

@Composable
fun ResearchHubApp(
    viewModel: ResearchViewModel = viewModel()
) {
    val darkOverride by viewModel.darkThemeOverride.collectAsStateWithLifecycle()
    val useDark = darkOverride ?: isSystemInDarkTheme()
    val researchSummaries by viewModel.researchSummaries.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val updaterState by viewModel.updaterState.collectAsStateWithLifecycle()
    val discoveryState by viewModel.discoveryState.collectAsStateWithLifecycle()
    val openAlexState by viewModel.openAlexState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = TopLevelDestination.entries.any { it.route == currentRoute }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Zero-permission SAF launchers for import and export
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importFromUri(uri) { importedId ->
                navController.navigate(AppRoutes.detailRoute(importedId))
            }
        }
    }

    var pendingMarkdownExport by remember { mutableStateOf<ResearchRecord?>(null) }
    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val record = pendingMarkdownExport
        pendingMarkdownExport = null
        if (uri != null && record != null) {
            viewModel.exportMarkdownToUri(record, uri)
        }
    }

    var pendingRhubExport by remember { mutableStateOf<ResearchRecord?>(null) }
    val exportRhubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val record = pendingRhubExport
        pendingRhubExport = null
        if (uri != null && record != null) {
            viewModel.exportRhubToUri(record, uri)
        }
    }

    fun launchImportPicker() {
        importLauncher.launch(
            arrayOf(
                "application/zip",
                "application/octet-stream",
                "text/markdown",
                "text/plain",
                "application/json",
                "*/*"
            )
        )
    }

    ResearchHubTheme(darkTheme = useDark) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        TopLevelDestination.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                NavHost(
                    navController = navController,
                    startDestination = TopLevelDestination.HOME.route
                ) {
                    composable(TopLevelDestination.HOME.route) {
                        HomeScreen(
                            researches = researchSummaries,
                            activeTask = activeTask,
                            onNewResearchClick = {
                                navController.navigate(TopLevelDestination.NEW.route)
                            },
                            onImportClick = { launchImportPicker() },
                            onOpenHistory = {
                                navController.navigate(TopLevelDestination.HISTORY.route)
                            },
                            onOpenResearch = { id ->
                                navController.navigate(AppRoutes.detailRoute(id))
                            },
                            onCancelTask = viewModel::cancelExtraction,
                            availableUpdate = if (updaterState.shouldShowHomeBanner) updaterState.availableRelease else null,
                            onOpenUpdate = {
                                navController.navigate(TopLevelDestination.SETTINGS.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onDismissUpdate = viewModel::dismissUpdateBanner
                        )
                    }

                    composable(TopLevelDestination.NEW.route) {
                        NewResearchScreen(
                            onSaveAndExtract = { query, expected, url ->
                                viewModel.createAndOptionallyExtract(query, expected, url) { newId ->
                                    navController.navigate(AppRoutes.detailRoute(newId))
                                }
                            }
                        )
                    }

                    composable(TopLevelDestination.HISTORY.route) {
                        HistoryScreen(
                            researches = researchSummaries,
                            onOpenResearch = { id ->
                                navController.navigate(AppRoutes.detailRoute(id))
                            },
                            onDeleteResearch = { id ->
                                viewModel.deleteResearch(id)
                            }
                        )
                    }

                    composable(TopLevelDestination.LIBRARY.route) {
                        LibraryScreen(
                            researches = researchSummaries,
                            onImportFileClick = { launchImportPicker() },
                            onOpenResearch = { id ->
                                navController.navigate(AppRoutes.detailRoute(id))
                            },
                            onShareMarkdown = viewModel::shareMarkdownById,
                            onShareRhub = viewModel::shareRhubById
                        )
                    }

                    composable(TopLevelDestination.SETTINGS.route) {
                        SettingsScreen(
                            updaterState = updaterState,
                            darkThemeOverride = darkOverride,
                            onDarkThemeOverrideChange = viewModel::setDarkThemeOverride,
                            onCheckUpdates = { viewModel.checkForUpdates(isManual = true) },
                            onDownloadUpdate = { release, resume ->
                                viewModel.startApkDownload(release, resumeIfPossible = resume)
                            },
                            onPauseOrCancelDownload = viewModel::pauseOrCancelApkDownload,
                            onDiscardDownload = viewModel::discardDownloadedUpdate,
                            onInstallUpdate = viewModel::installVerifiedUpdate,
                            onOpenUnknownSourcesSettings = viewModel::openUnknownSourcesSettings,
                            onRefreshInstallPermission = viewModel::refreshInstallPermissionState,
                            formatAssetSize = viewModel::formatAssetSize,
                            onUpdateChannelChange = viewModel::setUpdateChannel,
                            openAlexState = openAlexState,
                            onSaveOpenAlexApiKey = viewModel::saveOpenAlexApiKey,
                            onClearOpenAlexApiKey = viewModel::clearOpenAlexApiKey,
                            onDismissOpenAlexRecoveryWarning = viewModel::dismissOpenAlexRecoveryWarning
                        )
                    }

                    composable(
                        route = AppRoutes.DETAIL,
                        arguments = listOf(navArgument("researchId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val researchId = backStackEntry.arguments?.getString("researchId").orEmpty()
                        val recordState = remember(researchId) { viewModel.observeResearch(researchId) }
                        val record by recordState.collectAsStateWithLifecycle()
                        val candidatesState = remember(researchId) { viewModel.observeCandidates(researchId) }
                        val candidates by candidatesState.collectAsStateWithLifecycle()

                        ResearchDetailScreen(
                            record = record,
                            activeTask = activeTask,
                            onBack = { navController.popBackStack() },
                            onRetryExtract = viewModel::startExtraction,
                            onCancelExtract = viewModel::cancelExtraction,
                            onCopyMarkdown = viewModel::copyMarkdown,
                            onShareMarkdown = viewModel::shareMarkdown,
                            onShareRhub = viewModel::shareRhub,
                            onExportMarkdownFile = { rec ->
                                pendingMarkdownExport = rec
                                exportMarkdownLauncher.launch(
                                    DocumentFormatter.sanitizeFileName(rec.title, "md")
                                )
                            },
                            onExportRhubFile = { rec ->
                                pendingRhubExport = rec
                                exportRhubLauncher.launch(
                                    DocumentFormatter.sanitizeFileName(rec.title, "rhub")
                                )
                            },
                            onSaveEdits = viewModel::updateResearchContent,
                            onDelete = { id ->
                                viewModel.deleteResearch(id) {
                                    navController.popBackStack()
                                }
                            },
                            onOpenUrl = viewModel::openExternalUrl,
                            candidates = candidates,
                            discoveryState = discoveryState,
                            openAlexState = openAlexState,
                            onStartAcademicDiscovery = { query, providers ->
                                viewModel.startAcademicDiscovery(
                                    researchId = researchId,
                                    query = query,
                                    enabledProviders = providers,
                                    consentGranted = true
                                )
                            },
                            onCancelAcademicDiscovery = viewModel::cancelAcademicDiscovery,
                            onPromoteCandidate = { candidateId, extractAfter ->
                                viewModel.promoteCandidate(candidateId, researchId, extractAfter)
                            },
                            onDismissCandidate = viewModel::dismissCandidate
                        )
                    }
                }
            }
        }
    }
}
