package com.playlists.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.playlists.app.util.AiCredentialStore
import com.playlists.app.util.AiProvider

/** Refreshes the configured provider when returning from Settings. */
@Composable
fun rememberActiveAiProvider(): AiProvider? {
    val context = LocalContext.current
    fun readyProvider() = AiCredentialStore.selectedProvider(context)
        .takeIf { AiCredentialStore.isReady(context) }
    var provider by remember { mutableStateOf(readyProvider()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        fun refresh() {
            provider = readyProvider()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        refresh()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    return provider
}
