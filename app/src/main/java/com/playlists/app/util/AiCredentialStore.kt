package com.playlists.app.util

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.playlists.app.ai.OpenAiClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class AiProvider { Off, OpenAI, Modal }

object AiCredentialStore {
    const val DEFAULT_MODAL_MODEL = "Qwen/Qwen4-35B-A3B"
    const val SETUP_MESSAGE = "Enable and configure an AI provider in Settings"

    private const val PREFS = "ai_credentials"
    private const val KEY_OPENAI = "openai_api_key"
    private const val KEY_OPENAI_VALIDATED = "openai_api_key_validated"

    private const val KEY_PROVIDER = "ai_provider"
    private const val KEY_MODAL_URL = "modal_base_url"
    private const val KEY_MODAL_API_KEY = "modal_api_key"
    private const val KEY_MODAL_MODEL = "modal_model"
    private const val KEY_MODAL_VALIDATED = "modal_credentials_validated"

    private fun prefs(context: Context) = EncryptedSharedPreferences.create(
        context.applicationContext,
        PREFS,
        MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun selectedProvider(context: Context): AiProvider = selectedProvider(prefs(context))

    private fun selectedProvider(p: SharedPreferences): AiProvider =
        when (p.getString(KEY_PROVIDER, null)) {
            AiProvider.OpenAI.name -> AiProvider.OpenAI
            AiProvider.Modal.name -> AiProvider.Modal
            null -> if (p.getString(KEY_OPENAI, null).isNullOrBlank()) AiProvider.Off else AiProvider.OpenAI
            else -> AiProvider.Off
        }

    fun setProviderEnabled(context: Context, provider: AiProvider, enabled: Boolean): AiProvider {
        val p = prefs(context)
        val current = selectedProvider(p)
        val selected = if (enabled) provider else if (current == provider) AiProvider.Off else current
        p.edit().putString(KEY_PROVIDER, selected.name).apply()
        return selected
    }

    fun getOpenAiApiKey(context: Context): String? =
        prefs(context).getString(KEY_OPENAI, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setOpenAiApiKey(context: Context, key: String) {
        val p = prefs(context)
        if (key.trim() == p.getString(KEY_OPENAI, null).orEmpty()) return
        p.edit()
            .putString(KEY_PROVIDER, selectedProvider(p).name)
            .putString(KEY_OPENAI, key.trim())
            .putBoolean(KEY_OPENAI_VALIDATED, false)
            .apply()
    }

    fun isOpenAiKeyValidated(context: Context, allowLegacy: Boolean = false): Boolean =
        prefs(context).getBoolean(KEY_OPENAI_VALIDATED, allowLegacy)

    fun setOpenAiKeyValidated(context: Context, validated: Boolean) {
        prefs(context).edit().putBoolean(KEY_OPENAI_VALIDATED, validated).apply()
    }

    fun getModalBaseUrl(context: Context): String =
        prefs(context).getString(KEY_MODAL_URL, "").orEmpty()

    fun setModalBaseUrl(context: Context, value: String) {
        val p = prefs(context)
        val url = value.trim()
        if (url == p.getString(KEY_MODAL_URL, "")) return
        p.edit().putString(KEY_MODAL_URL, url).remove(KEY_MODAL_VALIDATED).apply()
    }

    fun getModalApiKey(context: Context): String =
        prefs(context).getString(KEY_MODAL_API_KEY, "").orEmpty()

    fun setModalApiKey(context: Context, value: String) {
        val p = prefs(context)
        val key = value.trim()
        if (key == p.getString(KEY_MODAL_API_KEY, "")) return
        p.edit().putString(KEY_MODAL_API_KEY, key).remove(KEY_MODAL_VALIDATED).apply()
    }

    fun areModalCredentialsValidated(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MODAL_VALIDATED, false)

    fun setModalCredentialsValidated(context: Context, validated: Boolean) {
        prefs(context).edit().putBoolean(KEY_MODAL_VALIDATED, validated).apply()
    }

    fun getModalModel(context: Context): String =
        prefs(context).getString(KEY_MODAL_MODEL, "").orEmpty()

    fun setModalModel(context: Context, value: String) {
        prefs(context).edit().putString(KEY_MODAL_MODEL, value.trim()).apply()
    }

    fun modalApiBase(value: String): String? {
        val url = value.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.query != null || url.fragment != null ||
            url.username.isNotEmpty() || url.password.isNotEmpty()
        ) return null
        return if (url.pathSegments.last() == "v1") url.toString()
        else url.newBuilder().addPathSegment("v1").build().toString()
    }

    fun isReady(context: Context): Boolean =
        when (selectedProvider(context)) {
            AiProvider.Off -> false
            AiProvider.OpenAI -> getOpenAiApiKey(context) != null && isOpenAiKeyValidated(context, allowLegacy = true)
            AiProvider.Modal -> modalApiBase(getModalBaseUrl(context)) != null && getModalApiKey(context).isNotBlank()
        }

    fun activeClient(context: Context, diagnostic: (String) -> Unit = {}): OpenAiClient? {
        val p = prefs(context)
        val provider = selectedProvider(p)
        val isSelected = { selectedProvider(p) == provider }
        return when (provider) {
            AiProvider.Off -> null
            AiProvider.OpenAI -> p.getString(KEY_OPENAI, null)
                ?.takeIf { it.isNotBlank() }
                ?.let { OpenAiClient(it, diagnostic = diagnostic, isSelected = isSelected) }
            AiProvider.Modal -> {
                val base = modalApiBase(p.getString(KEY_MODAL_URL, "").orEmpty()) ?: return null
                val key = p.getString(KEY_MODAL_API_KEY, "").orEmpty().ifBlank { return null }
                OpenAiClient(
                    apiKey = key,
                    diagnostic = diagnostic,
                    apiBase = base,
                    chatModel = p.getString(KEY_MODAL_MODEL, "").orEmpty().ifBlank { DEFAULT_MODAL_MODEL },
                    providerName = "Modal",
                    isSelected = isSelected,
                )
            }
        }
    }
}
