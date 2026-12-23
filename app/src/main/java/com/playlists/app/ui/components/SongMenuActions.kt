package com.playlists.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.playlists.app.R
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.util.AppPrefs
import com.playlists.app.util.CaptureImageContract
import com.playlists.app.util.CaptureImageStore
import com.playlists.app.util.CapturePageStart
import com.playlists.app.util.LocalFileImport
import com.playlists.app.util.PendingPageAdjust
import com.playlists.app.util.ScanImportOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

typealias SongMenuActions = @Composable (dismiss: () -> Unit) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSongMenuActions(
    viewModel: PlaylistsViewModel,
    chartSearchReady: Boolean,
    onAiSearch: () -> Unit,
): SongMenuActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var readingScanTitle by remember { mutableStateOf(false) }
    val latestChartSearchReady by rememberUpdatedState(chartSearchReady)
    val canTakePhoto = remember(context) { CaptureImageStore.hasCameraApp(context) }

    fun applyScanOutcome(outcome: ScanImportOutcome) {
        val pending = outcome.pending
        if (pending == null) {
            Toast.makeText(context, R.string.import_file_failed, Toast.LENGTH_LONG).show()
            return
        }
        if (outcome.ocrFailed) {
            Toast.makeText(context, R.string.scan_image_ocr_failed, Toast.LENGTH_SHORT).show()
        }
        viewModel.setPendingImport(pending)
    }

    fun importScanned(load: () -> ScanImportOutcome) {
        scope.launch {
            if (latestChartSearchReady) readingScanTitle = true
            try {
                applyScanOutcome(withContext(Dispatchers.IO) { load() })
            } finally {
                readingScanTitle = false
            }
        }
    }

    val scanImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importScanned { LocalFileImport.fromGalleryImage(context, uri) }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        CaptureImageContract(),
    ) { success ->
        if (!success) return@rememberLauncherForActivityResult
        scope.launch {
            val adjustEnabled = AppPrefs.isAdjustPageEnabled(context)
            if (!adjustEnabled && latestChartSearchReady) readingScanTitle = true
            try {
                when (
                    val start = withContext(Dispatchers.IO) {
                        LocalFileImport.beginCapturedPage(
                            context,
                            CaptureImageStore.pendingFile(context),
                        )
                    }
                ) {
                    CapturePageStart.Failed -> {
                        Toast.makeText(context, R.string.import_file_failed, Toast.LENGTH_LONG).show()
                    }
                    is CapturePageStart.NeedsAdjust -> {
                        viewModel.setPendingPageAdjust(
                            PendingPageAdjust(start.stored.absolutePath, existingImport = null),
                        )
                    }
                    is CapturePageStart.Ready -> applyScanOutcome(start.outcome)
                }
            } finally {
                readingScanTitle = false
            }
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val pending = withContext(Dispatchers.IO) {
                LocalFileImport.fromDocument(context, uri)
            }
            if (pending == null) {
                Toast.makeText(context, R.string.import_file_failed, Toast.LENGTH_LONG).show()
            } else {
                viewModel.setPendingImport(pending)
            }
        }
    }

    if (readingScanTitle) {
        BasicAlertDialog(onDismissRequest = {}) {
            Surface(shape = MaterialTheme.shapes.large) {
                Row(
                    modifier = Modifier.padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                    Text(
                        stringResource(R.string.scan_image_reading_title),
                    )
                }
            }
        }
    }

    return { dismiss ->
        if (chartSearchReady) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_ai_song_search)) },
                leadingIcon = { Icon(Icons.Default.Bolt, contentDescription = null) },
                onClick = {
                    dismiss()
                    onAiSearch()
                },
            )
        }
        if (canTakePhoto) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_import_from_camera)) },
                leadingIcon = {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                },
                onClick = {
                    dismiss()
                    val launched = runCatching {
                        takePictureLauncher.launch(
                            CaptureImageStore.prepareNewCapture(context),
                        )
                    }.isSuccess
                    if (!launched) {
                        Toast.makeText(
                            context,
                            R.string.scan_image_camera_failed,
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                },
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.menu_import_from_gallery)) },
            leadingIcon = {
                Icon(Icons.Default.PhotoLibrary, contentDescription = null)
            },
            onClick = {
                dismiss()
                scanImageLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.menu_import_from_storage)) },
            leadingIcon = {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
            },
            onClick = {
                dismiss()
                importFileLauncher.launch(arrayOf("image/*", "application/pdf"))
            },
        )
    }
}

@Composable
fun TwoColumnsMenuItem(checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.menu_two_columns)) },
        leadingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
        onClick = onClick,
    )
    HorizontalDivider()
}
