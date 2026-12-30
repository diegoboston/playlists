package com.playlists.app.ui.screens

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import com.playlists.app.R
import com.playlists.app.data.FileType
import com.playlists.app.data.Song
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.ui.SongDeletePrompt
import com.playlists.app.ui.SongTitleWithKey
import com.playlists.app.ui.PdfHelper
import com.playlists.app.ui.components.AnnotateHost
import com.playlists.app.ui.components.EditSongDialog
import com.playlists.app.ui.components.PlaybackSongMedia
import com.playlists.app.ui.components.NumaButtons
import com.playlists.app.ui.components.PlaybackStage
import com.playlists.app.util.AppPrefs
import com.playlists.app.util.ChartDraftStore
import com.playlists.app.util.FileStamp
import com.playlists.app.util.SongAnnotate
import com.playlists.app.util.SongShare
import com.playlists.app.util.SongStoragePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongViewScreen(
    songId: Long,
    viewModel: PlaylistsViewModel,
    onBack: () -> Unit,
    onNewKey: (Long) -> Unit,
) {
    var song by remember { mutableStateOf<Song?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var annotateSongId by remember { mutableStateOf<Long?>(null) }
    var fileStamp by remember { mutableStateOf(FileStamp(0L, 0L)) }
    var deleteTarget by remember { mutableStateOf<SongDeletePrompt?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(songId) {
        song = viewModel.getSong(songId)
        viewModel.recordSongView(songId)
    }

    val loaded = song
    if (loaded == null) return

    val file = SongStoragePaths.resolve(loaded.filePath)
    if (!file.exists()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    LaunchedEffect(loaded.filePath) {
        fileStamp = SongAnnotate.stampOf(file)
    }

    val fileType = runCatching { FileType.valueOf(loaded.fileType) }.getOrDefault(FileType.IMAGE)
    val hasChartSource = ChartDraftStore.hasChart(loaded.filePath)
    var pageCount by remember(file, fileStamp) { mutableIntStateOf(1) }
    var pageIndex by rememberSaveable(songId) { mutableIntStateOf(0) }

    LaunchedEffect(file, fileType, fileStamp) {
        pageCount = when (fileType) {
            FileType.IMAGE -> 1
            FileType.PDF -> withContext(Dispatchers.IO) {
                PdfHelper.pageCount(file).coerceAtLeast(1)
            }
        }
    }

    LaunchedEffect(songId, pageCount) {
        pageIndex = pageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    }

    if (showEdit) {
        EditSongDialog(
            song = loaded,
            hasChartSource = hasChartSource,
            onDismiss = { showEdit = false },
            onSave = { title, key, notes, programs ->
                val pending = viewModel.updateSong(loaded.id, title, key, notes, programs)
                showEdit = false
                scope.launch {
                    pending.join()
                    song = viewModel.getSong(songId)
                }
            },
            onDelete = {
                showEdit = false
                scope.launch {
                    deleteTarget = viewModel.prepareSongDelete(loaded.id)
                }
            },
            onNewKey = { onNewKey(loaded.id) },
            onAnnotate = { annotateSongId = loaded.id },
        )
    }

    AnnotateHost(
        songId = annotateSongId,
        viewModel = viewModel,
        onFinished = { updated ->
            annotateSongId = null
            if (updated != null) {
                song = updated
                fileStamp = SongAnnotate.stampOf(SongStoragePaths.resolve(updated.filePath))
            }
        },
    )

    deleteTarget?.let { prompt ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.delete_song)) },
            text = {
                Text(
                    if (prompt.playlistNames.isEmpty()) {
                        stringResource(R.string.delete_song_confirm, prompt.song.title)
                    } else {
                        stringResource(
                            R.string.delete_song_confirm_in_playlists,
                            prompt.song.title,
                            prompt.playlistNames.joinToString(", "),
                        )
                    },
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    viewModel.deleteSong(prompt.song.id)
                    deleteTarget = null
                    onBack()
                }) {
                    Text(stringResource(R.string.delete_song))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            SongTitleWithKey(
                                title = loaded.title,
                                keySignature = loaded.keySignature,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                            )
                            if (pageCount > 1) {
                                Text(
                                    text = stringResource(
                                        R.string.playback_page_indicator,
                                        pageIndex + 1,
                                        pageCount,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                        }
                    },
                    actions = {
                        if (!AppPrefs.isHideSongShareEnabled(context)) {
                            IconButton(onClick = {
                                SongShare.share(context, file, loaded.title, fileType)
                            }) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.share_song))
                            }
                        }
                        IconButton(onClick = { showEdit = true }) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_song))
                        }
                    },
                )
                NumaButtons(loaded)
            }
        },
    ) { padding ->
        PlaybackStage(
            contentKey = Triple(songId, pageIndex, fileStamp),
            canGoPrev = pageIndex > 0,
            canGoNext = pageIndex < pageCount - 1,
            onPrev = { if (pageIndex > 0) pageIndex-- },
            onNext = { if (pageIndex < pageCount - 1) pageIndex++ },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .focusable(),
        ) {
            PlaybackSongMedia(
                file = file,
                fileType = fileType,
                pageIndex = pageIndex,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
