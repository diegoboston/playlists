package com.playlists.app.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.playlists.app.util.NumaNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.playlists.app.R
import com.playlists.app.data.Song

@Composable
fun EditSongDialog(
    song: Song,
    hasChartSource: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, key: String, notes: String, programs: List<Int?>) -> Unit,
    onDelete: () -> Unit,
    onNewKey: (() -> Unit)? = null,
    onAnnotate: (() -> Unit)? = null,
) {
    var title by remember(song.id) { mutableStateOf(song.title) }
    var key by remember(song.id) { mutableStateOf(song.keySignature) }
    var notes by remember(song.id) { mutableStateOf(song.notes) }
    var programs by remember(song.id) {
        mutableStateOf(listOf(song.numaProgram1, song.numaProgram2, song.numaProgram3).map { it?.toString().orEmpty() })
    }
    val valid = programs.all { it.isBlank() || it.toIntOrNull() in 1..99 }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var names by remember(context) { mutableStateOf(NumaNames.load(context)) }
    var showSnapshot by remember(context) { mutableStateOf(NumaNames.canRestore(context)) }
    val importBank = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { NumaNames.importBank(context, uri) }
            }
            result.onSuccess {
                names = it
                showSnapshot = NumaNames.canRestore(context)
            }
            val message = if (result.isSuccess) R.string.numa_imported else R.string.numa_invalid
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val lyricsOnly = song.isAiLyrics()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_song)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.title_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!lyricsOnly) {
                    OutlinedTextField(
                        value = key,
                        onValueChange = { key = it },
                        label = { Text(stringResource(R.string.key_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.notes_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.numa_programs))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    programs.forEachIndexed { index, value ->
                        OutlinedTextField(
                            value = value,
                            onValueChange = { input ->
                                programs = programs.toMutableList().apply { set(index, input.trim()) }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text("#${index + 1}") },
                            isError = value.isNotBlank() && value.toIntOrNull() !in 1..99,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                    }
                }
                val previews = programs.mapNotNull { value ->
                    val slot = value.toIntOrNull()?.takeIf { it in 1..99 } ?: return@mapNotNull null
                    names.getOrNull(slot - 1)?.takeIf { it.isNotBlank() }?.let { "P$slot · $it" }
                }
                if (previews.isNotEmpty()) {
                    Text(stringResource(R.string.numa_exported, previews.joinToString("\n")))
                }
                TextButton(onClick = { importBank.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.numa_import))
                }
                if (showSnapshot) {
                    TextButton(onClick = {
                        names = NumaNames.useSnapshot(context)
                        showSnapshot = false
                    }) {
                        Text(stringResource(R.string.numa_snapshot))
                    }
                }
                if (hasChartSource && onNewKey != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onNewKey()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(
                                if (lyricsOnly) R.string.song_reformat else R.string.song_new_key,
                            ),
                        )
                    }
                }
                if (onAnnotate != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onAnnotate()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.annotate))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .size(18.dp),
                        )
                        Text(stringResource(R.string.delete_song))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title, key, notes, programs.map { it.toIntOrNull() }) },
                enabled = valid && title.trim().isNotEmpty(),
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
