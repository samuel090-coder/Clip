package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.notifications.ClipNotificationHelper
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.screens.ClipEditorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PresetsScreen
import com.example.ui.screens.ProcessingScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.ClipForgeTheme
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.NeonMint
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioSurface
import com.example.viewmodel.ClipForgeViewModel

object Routes {
    const val STUDIO = "studio"
    const val LIBRARY = "library"
    const val PRESETS = "presets"
    const val PROCESSING = "processing"
    const val EDITOR = "editor/{clipId}"

    fun editor(clipId: Long) = "editor/$clipId"
}

private data class TopLevelTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelTabs = listOf(
    TopLevelTab(
        route = Routes.STUDIO,
        labelRes = R.string.nav_studio,
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_studio"
    ),
    TopLevelTab(
        route = Routes.LIBRARY,
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Filled.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        testTag = "nav_library"
    ),
    TopLevelTab(
        route = Routes.PRESETS,
        labelRes = R.string.nav_export_hub,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_presets"
    )
)

class MainActivity : ComponentActivity() {
    private var pendingProjectId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before UI or Firebase operations.
        configureAppCheck(this, intent)
        ClipNotificationHelper.ensureChannel(this)
        pendingProjectId = extractProjectId(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(StudioBg.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(StudioSurface.toArgb())
        )

        setContent {
            ClipForgeTheme {
                ClipForgeApp(
                    pendingProjectId = pendingProjectId,
                    onConsumePendingProject = { pendingProjectId = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractProjectId(intent)?.let { pendingProjectId = it }
    }

    override fun onStart() {
        super.onStart()
        ClipNotificationHelper.isAppInForeground = true
    }

    override fun onStop() {
        ClipNotificationHelper.isAppInForeground = false
        super.onStop()
    }

    private fun extractProjectId(intent: Intent?): Long? {
        val id = intent?.getLongExtra(ClipNotificationHelper.EXTRA_OPEN_PROJECT_ID, -1L) ?: -1L
        return id.takeIf { it > 0L }
    }
}

@Composable
private fun ClipForgeApp(
    pendingProjectId: Long? = null,
    onConsumePendingProject: () -> Unit = {},
    viewModel: ClipForgeViewModel = viewModel()
) {
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Clipping proceeds regardless of whether notifications are allowed.
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ClipNotificationHelper.hasNotificationPermission(context)
        ) {
            kotlinx.coroutines.delay(900L)
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val showChrome = currentRoute == Routes.STUDIO ||
        currentRoute == Routes.LIBRARY ||
        currentRoute == Routes.PRESETS

    val studioState by viewModel.studioState.collectAsStateWithLifecycle()
    val processingState by viewModel.processingState.collectAsStateWithLifecycle()
    val allProjects by viewModel.allProjects.collectAsStateWithLifecycle()
    val filteredClips by viewModel.filteredClips.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val selectedProjectFilterId by viewModel.selectedProjectFilterId.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val isRegeneratingCaption by viewModel.isRegeneratingCaption.collectAsStateWithLifecycle()
    val editorMessage by viewModel.editorMessage.collectAsStateWithLifecycle()

    val navigateToTab: (String) -> Unit = { route ->
        val activeRoute = navController.currentBackStackEntry?.destination?.route
        if (activeRoute != route) {
            if (route == Routes.STUDIO) {
                val popped = navController.popBackStack(Routes.STUDIO, inclusive = false)
                if (!popped) {
                    navController.navigate(Routes.STUDIO) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            } else {
                navController.navigate(route) {
                    popUpTo(Routes.STUDIO) {
                        inclusive = false
                        saveState = false
                    }
                    launchSingleTop = true
                    restoreState = false
                }
            }
        }
    }

    LaunchedEffect(pendingProjectId) {
        val projectId = pendingProjectId
        if (projectId != null) {
            viewModel.filterByProject(projectId)
            navigateToTab(Routes.LIBRARY)
            onConsumePendingProject()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = showChrome && maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    containerColor = StudioSurface,
                    contentColor = Color.White
                ) {
                    topLevelTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateToTab(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = NeonMint,
                                selectedTextColor = NeonMint,
                                indicatorColor = ElectricViolet.copy(alpha = 0.25f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }

            Scaffold(
                containerColor = StudioBg,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (showChrome && !useRail) {
                        NavigationBar(
                            containerColor = StudioSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            topLevelTabs.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = NeonMint,
                                        selectedTextColor = NeonMint,
                                        indicatorColor = ElectricViolet.copy(alpha = 0.25f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = Routes.STUDIO,
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable(Routes.STUDIO) {
                        StudioScreen(
                            uiState = studioState,
                            recentProjects = allProjects,
                            onSourceTypeChanged = viewModel::setSourceType,
                            onLocalVideoPicked = viewModel::onLocalVideoPicked,
                            onClearLocalVideo = viewModel::clearLocalVideo,
                            onYouTubeUrlChanged = viewModel::onYouTubeUrlChanged,
                            onFetchYouTubeInfo = viewModel::fetchYouTubeInfo,
                            onYouTubeManualTitleChanged = viewModel::onYouTubeManualTitleChanged,
                            onYouTubeDurationChanged = viewModel::onYouTubeDurationChanged,
                            onContextNotesChanged = viewModel::onContextNotesChanged,
                            onClipCountChanged = viewModel::onClipCountChanged,
                            onTargetDurationChanged = viewModel::onTargetDurationChanged,
                            onCaptionStyleChanged = viewModel::onCaptionStyleChanged,
                            onAspectRatioChanged = viewModel::onAspectRatioChanged,
                            onFitModeChanged = viewModel::onFitModeChanged,
                            onExportQualityChanged = viewModel::onExportQualityChanged,
                            onGenerateClick = {
                                viewModel.startHighlightGeneration {
                                    navController.navigate(Routes.PROCESSING)
                                }
                            },
                            onOpenProjectInLibrary = { projectId ->
                                viewModel.filterByProject(projectId)
                                navigateToTab(Routes.LIBRARY)
                            },
                            onViewAllLibrary = {
                                viewModel.filterByProject(null)
                                navigateToTab(Routes.LIBRARY)
                            },
                            contentPadding = innerPadding
                        )
                    }

                    composable(Routes.PROCESSING) {
                        ProcessingScreen(
                            state = processingState,
                            onCompleted = { projectId ->
                                viewModel.resetProcessingState()
                                viewModel.filterByProject(projectId)
                                navController.navigate(Routes.LIBRARY) {
                                    popUpTo(Routes.STUDIO) {
                                        inclusive = false
                                        saveState = false
                                    }
                                    launchSingleTop = true
                                }
                            },
                            onCancel = {
                                viewModel.cancelGeneration()
                                val popped = navController.popBackStack(Routes.STUDIO, inclusive = false)
                                if (!popped) {
                                    navController.navigate(Routes.STUDIO) {
                                        popUpTo(0) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onRetry = {
                                viewModel.startHighlightGeneration { }
                            },
                            onFastRetry = {
                                viewModel.startHighlightGeneration(skipKeyframes = true) { }
                            }
                        )
                    }

                    composable(Routes.LIBRARY) {
                        LibraryScreen(
                            clips = filteredClips,
                            projects = allProjects,
                            searchQuery = searchQuery,
                            activeFilter = libraryFilter,
                            selectedProjectFilterId = selectedProjectFilterId,
                            onSearchChanged = viewModel::onSearchQueryChanged,
                            onFilterChanged = viewModel::onLibraryFilterChanged,
                            onClearProjectFilter = { viewModel.filterByProject(null) },
                            onDeleteProject = viewModel::deleteProject,
                            onClipRemainingParts = { projectId ->
                                viewModel.generateRemainingVideoClips(projectId) {
                                    navController.navigate(Routes.PROCESSING)
                                }
                            },
                            onClipClick = { clipId ->
                                navController.navigate(Routes.editor(clipId))
                            },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onDeleteClip = viewModel::deleteClip,
                            onGoToStudio = { navigateToTab(Routes.STUDIO) },
                            contentPadding = innerPadding
                        )
                    }

                    composable(Routes.PRESETS) {
                        PresetsScreen(
                            presets = presets,
                            onDefaultClipCountChanged = viewModel::updateDefaultClipCount,
                            onDefaultDurationChanged = viewModel::updateDefaultDuration,
                            onDefaultCaptionStyleChanged = viewModel::updateDefaultCaptionStyle,
                            onDefaultAspectRatioChanged = viewModel::updateDefaultAspectRatio,
                            onDefaultFitModeChanged = viewModel::updateDefaultFitMode,
                            onDefaultExportQualityChanged = viewModel::updateDefaultExportQuality,
                            contentPadding = innerPadding
                        )
                    }

                    composable(
                        route = Routes.EDITOR,
                        arguments = listOf(navArgument("clipId") { type = NavType.LongType })
                    ) { entry ->
                        val clipId = entry.arguments?.getLong("clipId") ?: -1L
                        val clip by viewModel.observeClip(clipId).collectAsStateWithLifecycle(initialValue = null)
                        ClipEditorScreen(
                            clip = clip,
                            exportState = exportState,
                            isRegeneratingCaption = isRegeneratingCaption,
                            editorMessage = editorMessage,
                            onBack = { navController.popBackStack() },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onSaveEdits = viewModel::saveClipEdits,
                            onRegenerateCaption = viewModel::regenerateCaption,
                            onExportClip = viewModel::exportLocalClip,
                            onAttachLocalVideo = viewModel::attachLocalVideoToClip,
                            onExportYouTubePlan = viewModel::exportYouTubePlan,
                            onClearMessage = viewModel::clearEditorMessage,
                            onResetExportState = viewModel::resetExportState
                        )
                    }
                }
            }
        }
    }
}
