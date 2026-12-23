package com.playlists.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.app.Application
import android.widget.Toast
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.playlists.app.PlaylistsApp
import com.playlists.app.R
import com.playlists.app.remote.PlayRemoteController
import com.playlists.app.ui.AppUpdateInProgressBanner
import com.playlists.app.ui.AppUpdateUiState
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.ui.screens.AdjustPageScreen
import com.playlists.app.ui.screens.ChartAssistantScreen
import com.playlists.app.ui.screens.ImportSongScreen
import com.playlists.app.ui.screens.MainTabsScreen
import com.playlists.app.ui.screens.PlaylistDetailScreen
import com.playlists.app.ui.screens.PlaylistPlaybackScreen
import com.playlists.app.ui.screens.QuickstartScreen
import com.playlists.app.ui.screens.SettingsScreen
import com.playlists.app.ui.screens.ChartRetransposeScreen
import com.playlists.app.ui.screens.SongViewScreen
import com.playlists.app.util.SongFileIntegrity
import java.io.File

object Routes {
    const val MAIN = "main"
    const val IMPORT = "import"
    const val ADJUST_PAGE = "adjust-page"
    const val QUICKSTART = "quickstart"
    const val SETTINGS = "settings"
    const val SONG = "song/{songId}"
    const val SONG_RETRANSPOSE = "song/{songId}/retranspose"
    const val PLAYLIST = "playlist/{playlistId}"
    const val PLAYBACK = "playlist/{playlistId}/play"
    const val CHART_ASSISTANT = "assistant"
    const val CHART_ASSISTANT_PLAYLIST = "playlist/{playlistId}/assistant"

    fun song(songId: Long) = "song/$songId"
    fun songRetranspose(songId: Long) = "song/$songId/retranspose"
    fun playlist(playlistId: Long) = "playlist/$playlistId"
    fun playback(playlistId: Long) = "playlist/$playlistId/play"
    fun chartAssistant(playlistId: Long? = null): String =
        if (playlistId != null) "playlist/$playlistId/assistant" else CHART_ASSISTANT
}

internal fun openPlaylistIdFromRoute(entry: NavBackStackEntry?): Long? {
    val route = entry?.destination?.route ?: return null
    return when (route) {
        Routes.PLAYLIST, Routes.PLAYBACK, Routes.CHART_ASSISTANT_PLAYLIST ->
            entry.arguments?.getLong("playlistId")?.takeIf { it > 0L }
        else -> null
    }
}

@Composable
private fun rememberGuardedBackHandler(
    entry: NavBackStackEntry,
    onBack: () -> Unit,
): () -> Unit {
    var handled by remember(entry) { mutableStateOf(false) }
    val currentOnBack by rememberUpdatedState(onBack)
    BackHandler {
        if (!handled) {
            handled = true
            currentOnBack()
        }
    }
    return remember(entry) {
        {
            if (!handled) {
                handled = true
                currentOnBack()
            }
        }
    }
}

private fun NavController.popBackToMain() {
    if (!popBackStack(Routes.MAIN, inclusive = false)) {
        if (currentDestination?.route != Routes.MAIN) {
            navigate(Routes.MAIN) {
                popUpTo(Routes.MAIN) { inclusive = true }
                launchSingleTop = true
            }
        }
    }
}

@Composable
fun AppNavigation(
    viewModel: PlaylistsViewModel,
    pendingInstallApk: (File) -> Unit,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val updateSnackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val updateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val pendingPageAdjust by viewModel.pendingPageAdjust.collectAsStateWithLifecycle()
    val pendingChartImport by viewModel.pendingChartImport.collectAsStateWithLifecycle()

    LaunchedEffect(navBackStackEntry) {
        viewModel.setOpenPlaylistId(openPlaylistIdFromRoute(navBackStackEntry))
    }

    LaunchedEffect(pendingPageAdjust) {
        if (pendingPageAdjust != null && navController.currentDestination?.route != Routes.ADJUST_PAGE) {
            navController.navigate(Routes.ADJUST_PAGE)
        }
    }

    LaunchedEffect(pendingImport) {
        if (pendingImport != null && navController.currentDestination?.route != Routes.IMPORT) {
            navController.navigate(Routes.IMPORT)
        }
    }

    LaunchedEffect(pendingChartImport) {
        val pending = pendingChartImport ?: return@LaunchedEffect
        navController.navigate(Routes.chartAssistant(pending.playlistId)) {
            launchSingleTop = true
        }
    }

    LaunchedEffect(Unit) {
        PlayRemoteController.tunnelRestartEvents.collect { event ->
            updateSnackbarHostState.showSnackbar(
                message = context.getString(R.string.remote_tunnel_restarted, event.publicUrl),
                duration = SnackbarDuration.Long,
            )
        }
    }

    LaunchedEffect(Unit) {
        val versionName = viewModel.fetchLaunchUpdateVersion(context)
        if (versionName != null) {
            val result = updateSnackbarHostState.showSnackbar(
                message = context.getString(R.string.update_app_snackbar_prompt, versionName),
                actionLabel = context.getString(R.string.update_app_snackbar_action),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.startAppUpdateDownload(context)
            }
        }
        val integrity = PlaylistsApp.from(context.applicationContext as Application)
            .lastIntegrityScan
        if (integrity != null && integrity.hasIssues) {
            updateSnackbarHostState.showSnackbar(
                message = SongFileIntegrity.snackbarMessage(context, integrity),
                duration = SnackbarDuration.Long,
            )
        }
    }

    val terminalAppUpdate = when (val state = updateState) {
        is AppUpdateUiState.UpToDate,
        is AppUpdateUiState.ReadyToInstall,
        is AppUpdateUiState.Failed -> state
        else -> null
    }
    LaunchedEffect(terminalAppUpdate) {
        when (val state = terminalAppUpdate ?: return@LaunchedEffect) {
            is AppUpdateUiState.UpToDate -> updateSnackbarHostState.showSnackbar(
                context.getString(R.string.update_app_up_to_date, state.versionName),
            )
            is AppUpdateUiState.ReadyToInstall -> {
                updateSnackbarHostState.showSnackbar(
                    context.getString(R.string.update_app_ready, state.versionName),
                )
                pendingInstallApk(state.apk)
            }
            is AppUpdateUiState.Failed -> updateSnackbarHostState.showSnackbar(
                context.getString(R.string.update_app_failed, state.message),
            )
            else -> Unit
        }
        viewModel.clearAppUpdateState()
    }

    Scaffold { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                AppUpdateInProgressBanner(
                    state = updateState,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                NavHost(
                    navController = navController,
                    startDestination = Routes.MAIN,
                    modifier = Modifier.fillMaxSize(),
                ) {
                composable(Routes.MAIN) {
                    MainTabsScreen(
                        viewModel = viewModel,
                        onOpenSong = { navController.navigate(Routes.song(it)) },
                        onOpenPlaylist = { navController.navigate(Routes.playlist(it)) },
                        onNewKey = { navController.navigate(Routes.songRetranspose(it)) },
                        onQuickstart = { navController.navigate(Routes.QUICKSTART) },
                        onSettings = { navController.navigate(Routes.SETTINGS) },
                        onFindChart = { navController.navigate(Routes.chartAssistant()) },
                    )
                }
                composable(Routes.IMPORT) { entry ->
                    val onBack = rememberGuardedBackHandler(entry) {
                        if (!navController.popBackStack()) {
                            navController.navigate(Routes.MAIN)
                        }
                    }
                    ImportSongScreen(
                        viewModel = viewModel,
                        onBack = onBack,
                        onSaved = { songId ->
                            val previous = navController.previousBackStackEntry
                            val playlistId = previous?.takeIf { it.destination.route == Routes.PLAYLIST }
                                ?.let { openPlaylistIdFromRoute(it) }
                            if (playlistId != null) {
                                viewModel.addSongToPlaylist(playlistId, songId)
                                navController.popBackStack()
                            } else {
                                navController.popBackStack(Routes.MAIN, false)
                                navController.navigate(Routes.song(songId))
                            }
                        },
                    )
                }
                composable(Routes.ADJUST_PAGE) { entry ->
                    val pending = pendingPageAdjust
                    if (pending == null) {
                        return@composable
                    }
                    val onBack = rememberGuardedBackHandler(entry) {
                        File(pending.filePath).delete()
                        viewModel.clearPendingPageAdjust()
                        if (!navController.popBackStack()) {
                            navController.navigate(Routes.MAIN)
                        }
                    }
                    AdjustPageScreen(
                        pending = pending,
                        onCancel = onBack,
                        onFinished = { outcome ->
                            viewModel.clearPendingPageAdjust()
                            if (!navController.popBackStack()) {
                                navController.navigate(Routes.MAIN)
                            }
                            val next = outcome.pending
                            if (next == null) {
                                Toast.makeText(
                                    context,
                                    R.string.import_file_failed,
                                    Toast.LENGTH_LONG,
                                ).show()
                            } else {
                                if (outcome.ocrFailed) {
                                    Toast.makeText(
                                        context,
                                        R.string.scan_image_ocr_failed,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                viewModel.setPendingImport(next)
                            }
                        },
                    )
                }
                composable(Routes.SETTINGS) { entry ->
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackToMain()
                    }
                    SettingsScreen(
                        viewModel = viewModel,
                        onBack = onBack,
                    )
                }
                composable(Routes.QUICKSTART) { entry ->
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackToMain()
                    }
                    QuickstartScreen(
                        viewModel = viewModel,
                        onBack = onBack,
                        onOpenPlaylist = { id ->
                            navController.popBackStack(Routes.MAIN, false)
                            navController.navigate(Routes.playlist(id))
                        },
                    )
                }
                composable(
                    route = Routes.SONG,
                    arguments = listOf(navArgument("songId") { type = NavType.LongType }),
                ) { entry ->
                    val songId = entry.arguments?.getLong("songId") ?: return@composable
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackStack()
                    }
                    SongViewScreen(
                        songId = songId,
                        viewModel = viewModel,
                        onBack = onBack,
                        onNewKey = { navController.navigate(Routes.songRetranspose(it)) },
                    )
                }
                composable(
                    route = Routes.SONG_RETRANSPOSE,
                    arguments = listOf(navArgument("songId") { type = NavType.LongType }),
                ) { entry ->
                    val songId = entry.arguments?.getLong("songId") ?: return@composable
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackStack()
                    }
                    ChartRetransposeScreen(
                        songId = songId,
                        onBack = onBack,
                        onSaved = {
                            navController.popBackStack()
                        },
                    )
                }
                composable(
                    route = Routes.PLAYLIST,
                    arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
                ) { entry ->
                    val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackToMain()
                    }
                    PlaylistDetailScreen(
                        playlistId = playlistId,
                        viewModel = viewModel,
                        onBack = onBack,
                        onPlay = { navController.navigate(Routes.playback(it)) },
                        onOpenSong = { navController.navigate(Routes.song(it)) },
                        onNavigateToDuplicate = { newId ->
                            navController.popBackStack()
                            navController.navigate(Routes.playlist(newId))
                        },
                        onFindChart = { navController.navigate(Routes.chartAssistant(it)) },
                    )
                }
                composable(Routes.CHART_ASSISTANT) { entry ->
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackStack()
                    }
                    ChartAssistantScreen(
                        playlistId = null,
                        playlistsViewModel = viewModel,
                        onBack = onBack,
                        onSaved = { songId ->
                            navController.popBackStack()
                            navController.navigate(Routes.song(songId))
                        },
                    )
                }
                composable(
                    route = Routes.CHART_ASSISTANT_PLAYLIST,
                    arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
                ) { entry ->
                    val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackStack()
                    }
                    ChartAssistantScreen(
                        playlistId = playlistId,
                        playlistsViewModel = viewModel,
                        onBack = onBack,
                        onSaved = { songId ->
                            navController.popBackStack()
                            navController.navigate(Routes.song(songId))
                        },
                    )
                }
                composable(
                    route = Routes.PLAYBACK,
                    arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
                ) { entry ->
                    val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                    val onBack = rememberGuardedBackHandler(entry) {
                        navController.popBackStack()
                    }
                    PlaylistPlaybackScreen(
                        playlistId = playlistId,
                        viewModel = viewModel,
                        onBack = onBack,
                    )
                }
                }
            }
            SnackbarHost(
                hostState = updateSnackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
