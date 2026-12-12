package com.playlists.app.util

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playlists.app.remote.RemoteChartSearch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiCredentialStoreTest {
    private val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("test_$name", mode)
    }

    @Test
    fun selectingEitherProviderDisablesTheOtherAndTurningItOffBlocksAiWithKeysSaved() {
        val remote = RemoteChartSearch(
            search = { _, _ -> error("Search should not run") },
            extract = { _, _ -> error("AI extraction should not run") },
            render = { error("Rendering should not run") },
            save = { _, _, _, _ -> error("Saving should not run") },
            available = { AiCredentialStore.isReady(context) },
            playlistExists = { true },
        )
        try {
            AiCredentialStore.setProviderEnabled(context, AiProvider.Off, true)
            AiCredentialStore.setOpenAiApiKey(context, "sk-test")
            AiCredentialStore.setOpenAiKeyValidated(context, true)
            AiCredentialStore.setModalBaseUrl(context, "https://example.invalid/v1/")
            AiCredentialStore.setModalApiKey(context, "modal-test")
            assertAiOff(remote)

            AiCredentialStore.setProviderEnabled(context, AiProvider.OpenAI, true)
            assertEquals(AiProvider.OpenAI, AiCredentialStore.selectedProvider(context))
            val openAi = requireNotNull(AiCredentialStore.activeClient(context))
            assertTrue(remote.request(1, "available", JSONObject()).getBoolean("available"))

            AiCredentialStore.setProviderEnabled(context, AiProvider.Modal, true)
            assertEquals(AiProvider.Modal, AiCredentialStore.selectedProvider(context))
            val modal = requireNotNull(AiCredentialStore.activeClient(context))
            assertThrows(IllegalStateException::class.java) { openAi.validateApiKey() }

            AiCredentialStore.setModalBaseUrl(context, "")
            assertNull(AiCredentialStore.activeClient(context))
            AiCredentialStore.setModalBaseUrl(context, "https://example.invalid/v1/")

            AiCredentialStore.setProviderEnabled(context, AiProvider.OpenAI, true)
            assertEquals(AiProvider.OpenAI, AiCredentialStore.selectedProvider(context))
            assertThrows(IllegalStateException::class.java) { modal.validateApiKey() }
            assertNotNull(AiCredentialStore.activeClient(context))

            AiCredentialStore.setProviderEnabled(context, AiProvider.OpenAI, false)
            assertAiOff(remote)
            assertEquals("sk-test", AiCredentialStore.getOpenAiApiKey(context))
            assertEquals("modal-test", AiCredentialStore.getModalApiKey(context))

            AiCredentialStore.setProviderEnabled(context, AiProvider.Modal, true)
            AiCredentialStore.setProviderEnabled(context, AiProvider.Modal, false)
            assertAiOff(remote)
        } finally {
            AiCredentialStore.setProviderEnabled(context, AiProvider.Off, true)
            AiCredentialStore.setOpenAiApiKey(context, "")
            AiCredentialStore.setModalApiKey(context, "")
            AiCredentialStore.setModalBaseUrl(context, "")
            remote.close()
        }
    }

    @Test
    fun verificationPersistsForBothProvidersAndModalEditsClearOnlyItsCheck() {
        try {
            AiCredentialStore.setOpenAiApiKey(context, "sk-test")
            AiCredentialStore.setOpenAiKeyValidated(context, true)
            AiCredentialStore.setModalBaseUrl(context, "https://example.invalid/v1")
            AiCredentialStore.setModalApiKey(context, "modal-test")
            assertFalse(AiCredentialStore.areModalCredentialsValidated(context))

            AiCredentialStore.setProviderEnabled(context, AiProvider.Modal, true)
            AiCredentialStore.setModalCredentialsValidated(context, true)
            AiCredentialStore.setProviderEnabled(context, AiProvider.OpenAI, true)
            assertEquals(AiProvider.OpenAI, AiCredentialStore.selectedProvider(context))
            assertTrue(AiCredentialStore.isOpenAiKeyValidated(context))
            assertTrue(AiCredentialStore.areModalCredentialsValidated(context))

            AiCredentialStore.setModalBaseUrl(context, "https://other.example.invalid/v1")
            assertFalse(AiCredentialStore.areModalCredentialsValidated(context))
            assertTrue(AiCredentialStore.isOpenAiKeyValidated(context))

            AiCredentialStore.setModalCredentialsValidated(context, true)
            AiCredentialStore.setModalApiKey(context, "different-modal-test")
            assertFalse(AiCredentialStore.areModalCredentialsValidated(context))
            assertTrue(AiCredentialStore.isOpenAiKeyValidated(context))
        } finally {
            AiCredentialStore.setProviderEnabled(context, AiProvider.Off, true)
            AiCredentialStore.setOpenAiApiKey(context, "")
            AiCredentialStore.setModalApiKey(context, "")
            AiCredentialStore.setModalBaseUrl(context, "")
        }
    }

    private fun assertAiOff(remote: RemoteChartSearch) {
        assertEquals(AiProvider.Off, AiCredentialStore.selectedProvider(context))
        assertNull(AiCredentialStore.activeClient(context))
        assertFalse(remote.request(1, "available", JSONObject()).getBoolean("available"))
        assertThrows(IllegalStateException::class.java) { remote.request(1, "start", JSONObject()) }
    }
}
