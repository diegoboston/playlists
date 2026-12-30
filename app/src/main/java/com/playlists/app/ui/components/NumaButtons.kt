package com.playlists.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.dp
import com.playlists.app.util.NumaNames
import com.playlists.app.util.NumaOutput
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.playlists.app.R
import com.playlists.app.data.Song

@Composable
internal fun NumaButtons(song: Song) {
    NumaButtons(song.id, song.numaProgram1, song.numaProgram2, song.numaProgram3)
}

@Composable
internal fun NumaButtons(songId: Long, first: Int?, second: Int?, third: Int?) {
    val programs = listOfNotNull(first, second, third).filter { it in 1..99 }
    if (programs.isEmpty()) return
    val context = LocalContext.current
    val names = remember(context) { NumaNames.load(context) }
    val output = remember(context) { NumaOutput(context) }
    DisposableEffect(output, songId, programs) {
        onDispose { output.close() }
    }
    var lastSent by remember(songId, programs) { mutableIntStateOf(-1) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        programs.forEachIndexed { index, program ->
            Button(
                onClick = { output.send(program) { lastSent = index } },
                modifier = Modifier.weight(1f).heightIn(min = 64.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                colors = if (lastSent == index) ButtonDefaults.buttonColors()
                    else ButtonDefaults.filledTonalButtonColors(),
            ) {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.numa_program, program), style = MaterialTheme.typography.headlineSmall)
                    val name = names.getOrNull(program - 1)
                    if (!name.isNullOrBlank()) {
                        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
