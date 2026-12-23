package com.playlists.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.playlists.app.R

@Composable
fun PlaylistActionsMenu(
    onRename: () -> Unit,
    onColor: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = Color.Unspecified,
    iconSize: Dp = 24.dp,
    twoColumns: Boolean = false,
    onToggleColumns: (() -> Unit)? = null,
    exportEnabled: Boolean = true,
    showPushToServer: Boolean = false,
    pushToServerEnabled: Boolean = true,
    onPushToServer: () -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        IconButton(onClick = { expanded = true }) {
            Icon(
                Icons.Default.Menu,
                contentDescription = stringResource(R.string.playlist_actions),
                tint = iconTint,
                modifier = Modifier.size(iconSize),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (onToggleColumns != null) {
                TwoColumnsMenuItem(twoColumns) {
                    expanded = false
                    onToggleColumns()
                }
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.rename_playlist)) },
                leadingIcon = {
                    Icon(Icons.Default.Edit, contentDescription = null)
                },
                onClick = {
                    expanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.playlist_color)) },
                leadingIcon = {
                    Icon(Icons.Default.Palette, contentDescription = null)
                },
                onClick = {
                    expanded = false
                    onColor()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.delete_playlist)) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null)
                },
                onClick = {
                    expanded = false
                    onDelete()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.duplicate)) },
                leadingIcon = {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                },
                onClick = {
                    expanded = false
                    onDuplicate()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.export_playlist)) },
                leadingIcon = {
                    Icon(Icons.Default.Download, contentDescription = null)
                },
                enabled = exportEnabled,
                onClick = {
                    expanded = false
                    onExport()
                },
            )
            if (showPushToServer) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.push_playlist_to_server)) },
                    leadingIcon = {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = null)
                    },
                    enabled = pushToServerEnabled,
                    onClick = {
                        expanded = false
                        onPushToServer()
                    },
                )
            }
        }
    }
}

@Composable
fun PlaylistAddMenu(onAddFromArchive: () -> Unit, songActions: SongMenuActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_song))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.add_from_archive)) },
                leadingIcon = { Icon(Icons.Default.LibraryMusic, contentDescription = null) },
                onClick = {
                    expanded = false
                    onAddFromArchive()
                },
            )
            songActions { expanded = false }
        }
    }
}
