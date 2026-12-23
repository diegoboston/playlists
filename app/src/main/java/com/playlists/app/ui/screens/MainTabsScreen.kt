package com.playlists.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.playlists.app.R
import com.playlists.app.remote.PlayRemoteController
import com.playlists.app.remote.RemotePlayErrorDialog
import com.playlists.app.remote.RemotePlayErrors
import com.playlists.app.remote.RemotePlayFlowDialog
import com.playlists.app.remote.RemotePlayFlowState
import com.playlists.app.remote.RemotePlayMode
import com.playlists.app.remote.RemotePlayStartedDialog
import com.playlists.app.remote.TunnelConnectionException
import com.playlists.app.remote.TunnelTransport
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.ui.components.MainOverflowMenu
import com.playlists.app.ui.components.PianoDialog
import com.playlists.app.ui.rememberActiveAiProvider
import com.playlists.app.ui.components.rememberSongMenuActions
import com.playlists.app.util.AppPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTabsScreen(
    viewModel: PlaylistsViewModel,
    onOpenSong: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onNewKey: (Long) -> Unit,
    onQuickstart: () -> Unit,
    onSettings: () -> Unit,
    onFindChart: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val remoteRunning by PlayRemoteController.running.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var retryRemoteTcp by remember { mutableStateOf<(() -> Unit)?>(null) }
    var remoteFlow by remember { mutableStateOf<RemotePlayFlowState?>(null) }
    var remoteStartGeneration by remember { mutableIntStateOf(0) }
    var showRemoteDebug by remember { mutableStateOf(false) }
    var showPiano by remember { mutableStateOf(false) }
    val chartSearchReady = rememberActiveAiProvider() != null
    var twoColumns by rememberSaveable { mutableStateOf(false) }
    val songActions = rememberSongMenuActions(
        viewModel, chartSearchReady, twoColumns,
        onToggleColumns = if (selectedTab == 0) ({ twoColumns = !twoColumns }) else null,
    )

    val startupPlaylistId =
        if (remoteRunning) PlayRemoteController.startupPlaylistId() else null
    val entries by viewModel.observePlaylistSongs(startupPlaylistId ?: 0L)
        .collectAsStateWithLifecycle()

    LaunchedEffect(entries, remoteRunning, startupPlaylistId) {
        val list = entries ?: return@LaunchedEffect
        if (!remoteRunning || startupPlaylistId == null) return@LaunchedEffect
        PlayRemoteController.refreshSongs(startupPlaylistId, list)
    }

    fun cancelRemoteFlow() {
        remoteStartGeneration++
        remoteFlow = null
        scope.launch(Dispatchers.IO) { PlayRemoteController.stop() }
    }

    fun closeRemoteStartedDialog() {
        remoteFlow = null
    }

    fun stopRemoteFlow() {
        cancelRemoteFlow()
        showRemoteDebug = false
        Toast.makeText(context, R.string.remote_stopped, Toast.LENGTH_SHORT).show()
    }

    fun startRemote(
        playlistId: Long?,
        mode: RemotePlayMode,
        uploadPlaylistPdf: Boolean,
        transport: TunnelTransport = TunnelTransport.AUTO,
    ) {
        remoteError = null
        retryRemoteTcp = null
        val generation = remoteStartGeneration + 1
        remoteStartGeneration = generation
        remoteFlow = RemotePlayFlowState.Starting(mode)
        scope.launch {
            val playlist = playlistId?.let { viewModel.getPlaylist(it) }
            if (playlistId != null && playlist == null) {
                if (generation == remoteStartGeneration) {
                    remoteFlow = null
                    Toast.makeText(context, R.string.remote_playlist_gone, Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val list = if (playlistId != null) viewModel.getPlaylistSongs(playlistId) else emptyList()
            val name = playlist?.name ?: context.getString(R.string.app_name)
            val result = withContext(Dispatchers.IO) {
                PlayRemoteController.start(
                    context = context,
                    playlistId = playlistId,
                    playlistName = name,
                    entries = list,
                    mode = mode,
                    uploadPlaylistPdf = uploadPlaylistPdf,
                    transport = transport,
                    onPhase = { phase ->
                        scope.launch(Dispatchers.Main.immediate) {
                            if (generation == remoteStartGeneration) {
                                remoteFlow = RemotePlayFlowState.Starting(mode, phase)
                            }
                        }
                    },
                )
            }
            if (generation != remoteStartGeneration) return@launch
            result
                .onSuccess { url -> remoteFlow = RemotePlayFlowState.Started(url, mode) }
                .onFailure { error ->
                    remoteFlow = null
                    remoteError = RemotePlayErrors.format(error)
                    if (error is TunnelConnectionException && mode != RemotePlayMode.LAN) {
                        retryRemoteTcp = { startRemote(playlistId, mode, uploadPlaylistPdf, TunnelTransport.TCP) }
                    }
                }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    MainOverflowMenu(
                        songActions = songActions,
                        showAiSearch = chartSearchReady,
                        showWebServer = true,
                        webServerActive = remoteRunning,
                        onAiSearch = onFindChart,
                        onWebServer = {
                            if (remoteRunning) {
                                showRemoteDebug = true
                            } else {
                                remoteFlow = RemotePlayFlowState.ChooseMode
                            }
                        },
                        onPiano = { showPiano = true },
                        onSettings = onSettings,
                    )
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.tab_songs)) },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.tab_playlists)) },
                )
            }
            when (selectedTab) {
                0 -> SongsScreen(viewModel, onOpenSong, onNewKey, twoColumns)
                1 -> PlaylistsScreen(viewModel, onOpenPlaylist, onQuickstart)
            }
        }
    }

    remoteError?.let { message ->
        RemotePlayErrorDialog(message = message, onDismiss = { remoteError = null }, onRetryTcp = retryRemoteTcp)
    }

    remoteFlow?.let { flow ->
        RemotePlayFlowDialog(
            state = flow,
            onRetryTcp = { mode -> startRemote(PlayRemoteController.startupPlaylistId(), mode, false, TunnelTransport.TCP) },
            onCancel = { cancelRemoteFlow() },
            onCloseStarted = { closeRemoteStartedDialog() },
            onStopRemote = { stopRemoteFlow() },
            canUploadPlaylistPdf = AppPrefs.getLastPlaylistId(context) != null,
            onSelectMode = { mode, uploadPdf ->
                startRemote(AppPrefs.getLastPlaylistId(context), mode, uploadPdf)
            },
        )
    }

    if (showRemoteDebug) {
        val statusMode = PlayRemoteController.sessionSnapshot()?.mode ?: RemotePlayMode.CLOUDFLARE
        RemotePlayStartedDialog(
            mode = statusMode,
            titleRes = R.string.remote_debug_title,
            onRetryTcp = {
                showRemoteDebug = false
                startRemote(PlayRemoteController.startupPlaylistId(), statusMode, false, TunnelTransport.TCP)
            },
            onDismiss = { showRemoteDebug = false },
            onStop = {
                showRemoteDebug = false
                stopRemoteFlow()
            },
        )
    }

    if (showPiano) {
        PianoDialog(onDismiss = { showPiano = false })
    }
}
