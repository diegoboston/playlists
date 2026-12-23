package com.playlists.app.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.saveable.rememberSaveable
import com.playlists.app.ui.components.rememberSongMenuActions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.playlists.app.R
import com.playlists.app.data.Playlist
import com.playlists.app.data.PlaylistSongWithDetails
import com.playlists.app.data.Song
import com.playlists.app.remote.PlayRemoteController
import com.playlists.app.remote.RemotePlayStartedDialog
import com.playlists.app.remote.TunnelTransport
import com.playlists.app.remote.TunnelConnectionException
import com.playlists.app.remote.RemotePlayErrorDialog
import com.playlists.app.remote.RemotePlayErrors
import com.playlists.app.remote.RemotePlayFlowDialog
import com.playlists.app.remote.RemotePlayFlowState
import com.playlists.app.remote.RemotePlayMode
import com.playlists.app.remote.RemotePlayStartPhase
import com.playlists.app.remote.RemotePlayStartingDialog
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.ui.rememberActiveAiProvider
import com.playlists.app.ui.NotesText
import com.playlists.app.ui.SongDisplay
import com.playlists.app.ui.SongTitleWithKey
import com.playlists.app.ui.components.PlaylistActionsMenu
import com.playlists.app.ui.components.PlaylistColorDialog
import com.playlists.app.ui.components.RemotePlayIconButton
import com.playlists.app.ui.components.TextInputDialog
import com.playlists.app.ui.reorder.DraggableItem
import com.playlists.app.ui.reorder.GridReorderDragState
import com.playlists.app.ui.reorder.syncDisplayedKeys
import com.playlists.app.util.AppPrefs
import com.playlists.app.util.PlaylistExportShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlistId: Long,
    viewModel: PlaylistsViewModel,
    onBack: () -> Unit,
    onPlay: (Long) -> Unit,
    onOpenSong: (Long) -> Unit,
    onNavigateToDuplicate: (Long) -> Unit,
    onFindChart: (Long) -> Unit,
) {
    val context = LocalContext.current
    val chartSearchReady = rememberActiveAiProvider() != null
    var twoColumns by rememberSaveable { mutableStateOf(false) }
    val songActions = rememberSongMenuActions(viewModel, chartSearchReady, twoColumns) {
        twoColumns = !twoColumns
    }
    val scope = rememberCoroutineScope()
    var playlist by remember { mutableStateOf<Playlist?>(null) }
    val loadedEntries by viewModel.observePlaylistSongs(playlistId).collectAsStateWithLifecycle()
    val entries = loadedEntries.orEmpty()
    val listState = rememberLazyGridState()
    val displayedKeys = remember { mutableStateListOf<String>() }
    val dragState = remember { GridReorderDragState() }
    var showRename by remember { mutableStateOf(false) }
    var showDuplicate by remember { mutableStateOf(false) }
    var showColor by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showAddSong by remember { mutableStateOf(false) }
    var replacementTarget by remember { mutableStateOf<PlaylistSongWithDetails?>(null) }
    var songColorTarget by remember { mutableStateOf<PlaylistSongWithDetails?>(null) }
    var orphanDeleteTarget by remember { mutableStateOf<Song?>(null) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    var retryRemoteTcp by remember { mutableStateOf<(() -> Unit)?>(null) }
    var remoteFlow by remember { mutableStateOf<RemotePlayFlowState?>(null) }
    var remoteStartGeneration by remember { mutableIntStateOf(0) }
    var showRemoteDebug by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pushingToServer by remember { mutableStateOf(false) }
    var pushToServerJob by remember { mutableStateOf<Job?>(null) }

    fun exportPlaylistPdf() {
        if (exporting || entries.isEmpty()) return
        exporting = true
        scope.launch {
            val result = runCatching { viewModel.exportPlaylistPdf(playlistId) }
            exporting = false
            val export = result.getOrNull()
            when {
                export == null -> {
                    Toast.makeText(
                        context,
                        result.exceptionOrNull()?.message ?: context.getString(R.string.export_playlist_failed),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                else -> {
                    PlaylistExportShare.sharePdf(context, export.file)
                    if (export.skippedMissing > 0) {
                        Toast.makeText(
                            context,
                            context.getString(
                                R.string.export_playlist_skipped_missing,
                                export.bodyPages,
                                export.skippedMissing,
                            ),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }
    }

    fun pushPlaylistToServer() {
        if (
            pushingToServer ||
            exporting ||
            entries.isEmpty() ||
            !AppPrefs.isStableRedirectReady(context)
        ) {
            return
        }
        pushingToServer = true
        pushToServerJob = scope.launch {
            val list = viewModel.getPlaylistSongs(playlistId)
            val name = playlist?.name.orEmpty()
            val result = withContext(Dispatchers.IO) {
                PlayRemoteController.pushPlaylistPdfToServer(
                    context = context,
                    playlistId = playlistId,
                    playlistName = name,
                    entries = list,
                )
            }
            pushingToServer = false
            pushToServerJob = null
            result.onFailure { error ->
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.push_playlist_to_server_failed,
                        error.message ?: context.getString(R.string.export_playlist_failed),
                    ),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun cancelPushToServer() {
        pushToServerJob?.cancel()
        pushToServerJob = null
        pushingToServer = false
    }

    LaunchedEffect(playlistId) {
        playlist = viewModel.getPlaylist(playlistId)
        withContext(Dispatchers.IO) {
            AppPrefs.setLastPlaylistId(context, playlistId)
        }
    }

    val remoteRunning by PlayRemoteController.running.collectAsStateWithLifecycle()

    LaunchedEffect(entries, dragState.draggingKey) {
        syncDisplayedKeys(displayedKeys, dragState.draggingKey, entries.map { "e:${it.id}" })
    }

    LaunchedEffect(loadedEntries, remoteRunning, playlistId) {
        val list = loadedEntries ?: return@LaunchedEffect
        if (remoteRunning) {
            PlayRemoteController.refreshSongs(playlistId, list)
        }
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
        mode: RemotePlayMode,
        uploadPlaylistPdf: Boolean,
        transport: TunnelTransport = TunnelTransport.AUTO,
        targetPlaylistId: Long? = playlistId,
    ) {
        remoteError = null
        retryRemoteTcp = null
        val generation = remoteStartGeneration + 1
        remoteStartGeneration = generation
        remoteFlow = RemotePlayFlowState.Starting(mode)
        scope.launch {
            val remotePlaylist = targetPlaylistId?.let { viewModel.getPlaylist(it) }
            if (targetPlaylistId != null && remotePlaylist == null) {
                if (generation == remoteStartGeneration) {
                    remoteFlow = null
                    Toast.makeText(context, R.string.remote_playlist_gone, Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val list = targetPlaylistId?.let { viewModel.getPlaylistSongs(it) }.orEmpty()
            if (targetPlaylistId != null && list.isEmpty()) {
                if (generation == remoteStartGeneration) {
                    remoteFlow = null
                    Toast.makeText(context, R.string.remote_empty, Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val name = remotePlaylist?.name ?: context.getString(R.string.app_name)
            val result = withContext(Dispatchers.IO) {
                PlayRemoteController.start(
                    context = context,
                    playlistId = targetPlaylistId,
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
                        retryRemoteTcp = { startRemote(mode, uploadPlaylistPdf, TunnelTransport.TCP, targetPlaylistId) }
                    }
                }
        }
    }

    Scaffold(
        topBar = {
            val accentColor = playlist?.colorArgb?.let { Color(it) }
            val titleBg = accentColor ?: MaterialTheme.colorScheme.surface
            val onTitleBg = when {
                accentColor != null && accentColor.luminance() > 0.5f -> Color.Black
                accentColor != null -> Color.White
                else -> MaterialTheme.colorScheme.onSurface
            }
            Surface(shadowElevation = 3.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(titleBg)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                tint = onTitleBg,
                            )
                        }
                        Text(
                            text = playlist?.name.orEmpty(),
                            style = MaterialTheme.typography.titleLarge,
                            color = onTitleBg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showAddSong = true }) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_song))
                        }
                        if (chartSearchReady) {
                            IconButton(onClick = { onFindChart(playlistId) }) {
                                Icon(Icons.Default.Bolt, contentDescription = stringResource(R.string.find_chart))
                            }
                        }
                        IconButton(onClick = { onPlay(playlistId) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.play))
                        }
                        RemotePlayIconButton(
                            active = remoteRunning,
                            onClick = {
                                if (remoteRunning) {
                                    showRemoteDebug = true
                                } else {
                                    remoteFlow = RemotePlayFlowState.ChooseMode
                                }
                            },
                        )
                        PlaylistActionsMenu(
                            songActions = songActions,
                            onRename = { showRename = true },
                            onColor = { showColor = true },
                            onDelete = { showDelete = true },
                            onDuplicate = { showDuplicate = true },
                            onExport = { exportPlaylistPdf() },
                            exportEnabled = entries.isNotEmpty() && !exporting && !pushingToServer,
                            showPushToServer = AppPrefs.isStableRedirectReady(context),
                            pushToServerEnabled = entries.isNotEmpty() && !exporting && !pushingToServer,
                            onPushToServer = { pushPlaylistToServer() },
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (loadedEntries == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            }
        } else if (entries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.empty_playlist))
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (twoColumns) 2 else 1),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                state = listState,
                userScrollEnabled = !dragState.isDragging,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                items(displayedKeys.toList(), key = { it }) { key ->
                    val entryId = key.removePrefix("e:").toLongOrNull() ?: return@items
                    val entry = entries.find { it.id == entryId } ?: return@items
                    DraggableItem(
                        isDragging = dragState.draggingKey == key,
                        dragOffset = dragState.currentDragOffset(listState),
                        onTap = { onOpenSong(entry.songId) },
                        onDragStart = { dragState.onDragStart(key, listState) },
                        onDrag = { delta -> dragState.onDrag(delta, listState, displayedKeys) },
                        onDragEnd = {
                            dragState.finishDrag {
                                val ids = displayedKeys.mapNotNull { it.removePrefix("e:").toLongOrNull() }
                                viewModel.reorderPlaylistSongs(playlistId, ids)
                            }
                        },
                        onDragCancel = { dragState.cancelDrag() },
                    ) {
                        PlaylistSongRow(
                            entry = entry,
                            onReplace = { replacementTarget = entry },
                            onColor = { songColorTarget = entry },
                            onRemove = {
                                viewModel.removeSongFromPlaylist(entry.id) { orphan ->
                                    orphanDeleteTarget = orphan
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (exporting) {
        BasicAlertDialog(onDismissRequest = {}) {
            Surface(shape = MaterialTheme.shapes.large) {
                Row(
                    modifier = Modifier.padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    Text(stringResource(R.string.export_playlist_working))
                }
            }
        }
    }

    if (pushingToServer) {
        RemotePlayStartingDialog(
            mode = RemotePlayMode.STABLE,
            phase = RemotePlayStartPhase.UPLOADING_PDF,
            onCancel = { cancelPushToServer() },
        )
    }

    if (showRename) {
        TextInputDialog(
            title = stringResource(R.string.rename_playlist),
            initialValue = playlist?.name.orEmpty(),
            confirmLabel = stringResource(R.string.save),
            onDismiss = { showRename = false },
            onConfirm = { name ->
                showRename = false
                viewModel.renamePlaylist(playlistId, name)
                playlist = playlist?.copy(name = name)
            },
        )
    }

    if (showDuplicate) {
        TextInputDialog(
            title = stringResource(R.string.duplicate),
            initialValue = stringResource(R.string.duplicate_default_name, playlist?.name.orEmpty()),
            confirmLabel = stringResource(R.string.create),
            onDismiss = { showDuplicate = false },
            onConfirm = { name ->
                showDuplicate = false
                viewModel.duplicatePlaylist(playlistId, name) { newId ->
                    onNavigateToDuplicate(newId)
                }
            },
        )
    }

    if (showColor) {
        PlaylistColorDialog(
            currentColor = playlist?.colorArgb,
            onDismiss = { showColor = false },
            onColorSelected = { color ->
                showColor = false
                viewModel.setPlaylistColor(playlistId, color)
                playlist = playlist?.copy(colorArgb = color)
            },
        )
    }

    if (showDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.delete_playlist)) },
            text = { Text(stringResource(R.string.delete_playlist_confirm, playlist?.name.orEmpty())) },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    if (PlayRemoteController.startupPlaylistId() == playlistId) {
                        scope.launch(Dispatchers.IO) { PlayRemoteController.stop() }
                    }
                    viewModel.deletePlaylist(playlistId)
                    onBack()
                }) {
                    Text(stringResource(R.string.delete_playlist))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    orphanDeleteTarget?.let { song ->
        AlertDialog(
            onDismissRequest = { orphanDeleteTarget = null },
            title = { Text(stringResource(R.string.delete_orphan_song_title)) },
            text = {
                Text(stringResource(R.string.delete_orphan_song_confirm, song.title))
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSong(song.id)
                    orphanDeleteTarget = null
                }) {
                    Text(stringResource(R.string.delete_song))
                }
            },
            dismissButton = {
                TextButton(onClick = { orphanDeleteTarget = null }) {
                    Text(stringResource(R.string.delete_orphan_song_keep))
                }
            },
        )
    }

    if (showAddSong) {
        SongPickerDialog(
            viewModel = viewModel,
            title = stringResource(R.string.add_song),
            onDismiss = { showAddSong = false },
            onAdd = { songId ->
                viewModel.addSongToPlaylist(playlistId, songId)
                showAddSong = false
            },
            onAddPlaceholder = { title ->
                viewModel.addPlaceholderToPlaylist(playlistId, title) {
                    showAddSong = false
                }
            },
        )
    }

    replacementTarget?.let { entry ->
        SongPickerDialog(
            viewModel = viewModel,
            title = stringResource(R.string.replace_playlist_song),
            excludedSongId = entry.songId,
            onDismiss = { replacementTarget = null },
            onAdd = { replacementId ->
                replacementTarget = null
                viewModel.replacePlaylistSong(entry, replacementId) {
                    Toast.makeText(context, R.string.playlist_song_replace_unavailable, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    songColorTarget?.let { entry ->
        PlaylistColorDialog(
            currentColor = entry.colorArgb,
            onDismiss = { songColorTarget = null },
            onColorSelected = { color ->
                songColorTarget = null
                viewModel.setPlaylistSongColor(entry.id, color)
            },
        )
    }

    remoteError?.let { message ->
        RemotePlayErrorDialog(message = message, onDismiss = { remoteError = null }, onRetryTcp = retryRemoteTcp)
    }

    remoteFlow?.let { flow ->
        RemotePlayFlowDialog(
            state = flow,
            onRetryTcp = { mode ->
                startRemote(mode, false, TunnelTransport.TCP, PlayRemoteController.startupPlaylistId())
            },
            onCancel = { cancelRemoteFlow() },
            onCloseStarted = { closeRemoteStartedDialog() },
            onStopRemote = { stopRemoteFlow() },
            canUploadPlaylistPdf = !loadedEntries.isNullOrEmpty(),
            onSelectMode = { mode, uploadPdf -> startRemote(mode, uploadPdf) },
        )
    }

    if (showRemoteDebug) {
        val statusMode = PlayRemoteController.sessionSnapshot()?.mode ?: RemotePlayMode.CLOUDFLARE
        RemotePlayStartedDialog(
            mode = statusMode,
            titleRes = R.string.remote_debug_title,
            onRetryTcp = {
                showRemoteDebug = false
                startRemote(statusMode, false, TunnelTransport.TCP, PlayRemoteController.startupPlaylistId())
            },
            onDismiss = { showRemoteDebug = false },
            onStop = {
                showRemoteDebug = false
                stopRemoteFlow()
            },
        )
    }
}

@Composable
private fun PlaylistSongRow(
    entry: PlaylistSongWithDetails,
    onReplace: () -> Unit,
    onColor: () -> Unit,
    onRemove: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant
    val highlight = entry.colorArgb?.let { Color(it).copy(alpha = 0.35f).compositeOver(surfaceColor) }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = highlight ?: surfaceColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SongTitleWithKey(
                    title = entry.title,
                    keySignature = entry.keySignature,
                )
                val notes = SongDisplay.notesLine(entry.notes)
                if (notes.isNotEmpty()) {
                    NotesText(
                        notes = entry.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.playlist_song_actions, entry.title),
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.replace_playlist_song)) },
                        onClick = {
                            showMenu = false
                            onReplace()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_song_color)) },
                        onClick = {
                            showMenu = false
                            onColor()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        onClick = {
                            showMenu = false
                            onRemove()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SongPickerDialog(
    viewModel: PlaylistsViewModel,
    title: String,
    onDismiss: () -> Unit,
    onAdd: (Long) -> Unit,
    excludedSongId: Long? = null,
    onAddPlaceholder: ((String) -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Song>?>(null) }

    LaunchedEffect(query, excludedSongId) {
        results = viewModel.searchSongs(query).filter { it.id != excludedSongId }
    }

    val trimmedQuery = query.trim()

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_songs)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (onAddPlaceholder != null && trimmedQuery.isNotEmpty()) {
                        item(key = "placeholder") {
                            Text(
                                text = stringResource(R.string.add_placeholder, trimmedQuery) +
                                    SongDisplay.PLACEHOLDER_MARKER,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAddPlaceholder(trimmedQuery) }
                                    .padding(8.dp),
                            )
                        }
                    }
                    if (excludedSongId != null && results?.isEmpty() == true) {
                        item {
                            Text(stringResource(R.string.no_replacement_songs), modifier = Modifier.padding(8.dp))
                        }
                    }
                    items(results.orEmpty(), key = { it.id }) { song ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAdd(song.id) }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SongTitleWithKey(
                                title = song.title,
                                keySignature = song.keySignature,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
