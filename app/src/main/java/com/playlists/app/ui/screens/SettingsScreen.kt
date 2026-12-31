package com.playlists.app.ui.screens

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.playlists.app.R
import com.playlists.app.remote.TunnelRedirectClient
import com.playlists.app.ui.AppUpdateUiState
import com.playlists.app.ui.PlaylistsViewModel
import com.playlists.app.util.AiCredentialStore
import com.playlists.app.util.AiProvider
import com.playlists.app.util.AppIcon
import com.playlists.app.util.AppIconManager
import com.playlists.app.util.AppPrefs
import com.playlists.app.util.AppUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.playlists.app.util.StageManagerStorage

private sealed interface FieldValidationStatus {
    data object Unknown : FieldValidationStatus
    data object Testing : FieldValidationStatus
    data object Valid : FieldValidationStatus
    data class Invalid(val message: String) : FieldValidationStatus
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: PlaylistsViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val updateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
    val versionName = remember { AppUpdate.installedVersionName(context) }
    val updateInProgress = updateState is AppUpdateUiState.Checking ||
        updateState is AppUpdateUiState.Downloading
    var codeText by remember {
        mutableStateOf(AppPrefs.getRemoteCode(context).toString())
    }
    var workersSubdomainText by remember {
        mutableStateOf(AppPrefs.getTunnelRedirectSubdomain(context).orEmpty())
    }
    var writeSecretText by remember {
        mutableStateOf(AppPrefs.getTunnelRedirectSecret(context).orEmpty())
    }
    var writeSecretVisible by remember { mutableStateOf(false) }
    var writeSecretStatus by remember { mutableStateOf<FieldValidationStatus>(FieldValidationStatus.Unknown) }
    var librarySizeLabel by remember { mutableStateOf<String?>(null) }
    var selectedAppIcon by remember { mutableStateOf(AppIconManager.getSelected(context)) }
    var adjustPageEnabled by remember { mutableStateOf(AppPrefs.isAdjustPageEnabled(context)) }
    var hideSongShareEnabled by remember { mutableStateOf(AppPrefs.isHideSongShareEnabled(context)) }
    var advancedExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        librarySizeLabel = withContext(Dispatchers.IO) {
            Formatter.formatFileSize(context, StageManagerStorage.librarySizeBytes())
        }
    }

    LaunchedEffect(codeText) {
        if (AppPrefs.isValidRemoteCode(codeText)) {
            AppPrefs.setRemoteCode(context, codeText.toInt())
        }
    }

    LaunchedEffect(workersSubdomainText, writeSecretText) {
        val subdomain = workersSubdomainText.trim()
        val secret = writeSecretText.trim()
        delay(400)
        if (workersSubdomainText.trim() != subdomain || writeSecretText.trim() != secret) {
            return@LaunchedEffect
        }
        if (subdomain.isEmpty() || AppPrefs.isValidWorkersSubdomain(subdomain)) {
            AppPrefs.setTunnelRedirect(
                context,
                subdomain = subdomain,
                secret = secret,
            )
        }
        if (secret.isEmpty() || !AppPrefs.isValidWorkersSubdomain(subdomain)) {
            writeSecretStatus = FieldValidationStatus.Unknown
            AppPrefs.setStableRedirectValidated(context, false)
            return@LaunchedEffect
        }
        writeSecretStatus = FieldValidationStatus.Testing
        val workerBase = TunnelRedirectClient.buildWorkerBaseUrl(subdomain)
        val status = withContext(Dispatchers.IO) {
            TunnelRedirectClient.validateWriteSecret(workerBase, secret)
                .fold(
                    onSuccess = { FieldValidationStatus.Valid },
                    onFailure = { FieldValidationStatus.Invalid(it.message ?: "Failed") },
                )
        }
        if (workersSubdomainText.trim() == subdomain && writeSecretText.trim() == secret) {
            writeSecretStatus = status
            AppPrefs.setStableRedirectValidated(
                context,
                status is FieldValidationStatus.Valid,
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_remote_pin),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                OutlinedTextField(
                    value = codeText,
                    onValueChange = { codeText = it.filter { ch -> ch.isDigit() }.take(5) },
                    modifier = Modifier.width(96.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Text(
                text = stringResource(R.string.settings_remote_pin_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_adjust_page),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Switch(
                    checked = adjustPageEnabled,
                    onCheckedChange = { enabled ->
                        adjustPageEnabled = enabled
                        AppPrefs.setAdjustPageEnabled(context, enabled)
                    },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_hide_song_share),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Switch(
                    checked = hideSongShareEnabled,
                    onCheckedChange = { enabled ->
                        hideSongShareEnabled = enabled
                        AppPrefs.setHideSongShareEnabled(context, enabled)
                    },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_app_icon),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(end = 12.dp),
                )
                AppIconPicker(
                    selected = selectedAppIcon,
                    onSelect = { icon ->
                        if (icon == selectedAppIcon) return@AppIconPicker
                        AppIconManager.setSelected(context, icon)
                        selectedAppIcon = icon
                        Toast.makeText(context, R.string.settings_app_icon_changed, Toast.LENGTH_SHORT).show()
                    },
                )
            }
            SettingsAdvancedPanel(
                expanded = advancedExpanded,
                onToggleExpanded = { advancedExpanded = !advancedExpanded },
                workersSubdomainText = workersSubdomainText,
                onWorkersSubdomainChange = {
                    workersSubdomainText = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '-' }
                },
                writeSecretText = writeSecretText,
                onWriteSecretChange = { writeSecretText = it },
                writeSecretVisible = writeSecretVisible,
                onToggleWriteSecretVisible = { writeSecretVisible = !writeSecretVisible },
                writeSecretStatus = writeSecretStatus,
            )
            SettingsStatusCard(
                versionName = versionName,
                librarySizeLabel = librarySizeLabel,
                updateState = updateState,
                updateInProgress = updateInProgress,
                onCheckForUpdates = { viewModel.startAppUpdateDownload(context) },
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun SettingsAdvancedPanel(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    workersSubdomainText: String,
    onWorkersSubdomainChange: (String) -> Unit,
    writeSecretText: String,
    onWriteSecretChange: (String) -> Unit,
    writeSecretVisible: Boolean,
    onToggleWriteSecretVisible: () -> Unit,
    writeSecretStatus: FieldValidationStatus,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.settings_advanced),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(
                if (expanded) R.string.settings_advanced_collapse else R.string.settings_advanced_expand,
            ),
        )
    }
    AnimatedVisibility(visible = expanded) {
        Column {
            Text(
                text = stringResource(R.string.settings_stable_redirect),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            OutlinedTextField(
                value = workersSubdomainText,
                onValueChange = onWorkersSubdomainChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.settings_stable_subdomain)) },
                placeholder = { Text(stringResource(R.string.settings_stable_subdomain_hint)) },
                supportingText = { Text(stringResource(R.string.settings_stable_subdomain_supporting)) },
            )
            OutlinedTextField(
                value = writeSecretText,
                onValueChange = onWriteSecretChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                singleLine = true,
                visualTransformation = if (writeSecretVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                label = { Text(stringResource(R.string.settings_stable_secret)) },
                placeholder = { Text(stringResource(R.string.settings_stable_secret_hint)) },
                trailingIcon = {
                    SensitiveFieldTrailing(
                        visible = writeSecretVisible,
                        onToggleVisibility = onToggleWriteSecretVisible,
                        status = writeSecretStatus,
                        validContentDescription = stringResource(R.string.settings_stable_secret_valid),
                        invalidContentDescription = stringResource(R.string.settings_stable_secret_invalid),
                    )
                },
            )
            SecretFieldStatusMessage(writeSecretStatus)
            AiProviderSettings()
        }
    }
}

@Composable
private fun AiProviderSettings() {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var provider by remember { mutableStateOf(AiCredentialStore.selectedProvider(context)) }
    var openAiKey by remember { mutableStateOf(AiCredentialStore.getOpenAiApiKey(context).orEmpty()) }
    var openAiKeyVisible by remember { mutableStateOf(false) }
    var openAiStatus by remember { mutableStateOf<FieldValidationStatus>(FieldValidationStatus.Unknown) }
    var modalUrl by remember { mutableStateOf(AiCredentialStore.getModalBaseUrl(context)) }
    var modalUrlFocused by remember { mutableStateOf(false) }
    var modalKey by remember { mutableStateOf(AiCredentialStore.getModalApiKey(context)) }
    var modalKeyVisible by remember { mutableStateOf(false) }
    var modalStatus by remember { mutableStateOf<FieldValidationStatus>(FieldValidationStatus.Unknown) }
    val modalValidationError = stringResource(R.string.settings_modal_validation_error)
    var modalModel by remember {
        mutableStateOf(AiCredentialStore.getModalModel(context).ifBlank { AiCredentialStore.DEFAULT_MODAL_MODEL })
    }

    LaunchedEffect(provider, openAiKey) {
        val key = openAiKey.trim()
        val validated = key.isNotEmpty() && AiCredentialStore.isOpenAiKeyValidated(context)
        openAiStatus = if (validated) FieldValidationStatus.Valid else FieldValidationStatus.Unknown
        if (provider != AiProvider.OpenAI || key.isEmpty()) return@LaunchedEffect

        delay(400)
        if (provider != AiProvider.OpenAI || openAiKey.trim() != key) return@LaunchedEffect
        val client = AiCredentialStore.activeClient(context) ?: return@LaunchedEffect
        if (!validated) openAiStatus = FieldValidationStatus.Testing
        val status = withContext(Dispatchers.IO) {
            runCatching { client.validateApiKey() }.fold(
                onSuccess = { FieldValidationStatus.Valid },
                onFailure = { FieldValidationStatus.Invalid(it.message ?: "Failed") },
            )
        }
        if (provider == AiProvider.OpenAI && openAiKey.trim() == key) {
            openAiStatus = status
            AiCredentialStore.setOpenAiKeyValidated(context, status is FieldValidationStatus.Valid)
        }
    }

    LaunchedEffect(provider, modalUrl, modalKey, modalUrlFocused) {
        val url = modalUrl.trim()
        val key = modalKey.trim()
        val validated = AiCredentialStore.areModalCredentialsValidated(context)
        modalStatus = if (validated) FieldValidationStatus.Valid else FieldValidationStatus.Unknown
        if (provider != AiProvider.Modal || modalUrlFocused || key.isEmpty() ||
            AiCredentialStore.modalApiBase(url) == null
        ) return@LaunchedEffect

        delay(400)
        if (provider != AiProvider.Modal || modalUrlFocused || modalUrl.trim() != url || modalKey.trim() != key) {
            return@LaunchedEffect
        }
        val client = AiCredentialStore.activeClient(context) ?: return@LaunchedEffect
        if (!validated) modalStatus = FieldValidationStatus.Testing
        val status = withContext(Dispatchers.IO) {
            runCatching { client.validateApiKey() }.fold(
                onSuccess = { FieldValidationStatus.Valid },
                onFailure = { FieldValidationStatus.Invalid(modalValidationError) },
            )
        }
        if (provider == AiProvider.Modal && modalUrl.trim() == url && modalKey.trim() == key) {
            modalStatus = status
            AiCredentialStore.setModalCredentialsValidated(context, status is FieldValidationStatus.Valid)
        }
    }

    Text(
        text = stringResource(R.string.settings_ai_assistant),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 24.dp),
    )
    AiProviderSwitch(stringResource(R.string.settings_openai), provider == AiProvider.OpenAI) {
        provider = AiCredentialStore.setProviderEnabled(context, AiProvider.OpenAI, it)
    }
    OutlinedTextField(
        value = openAiKey,
        onValueChange = {
            openAiKey = it
            AiCredentialStore.setOpenAiApiKey(context, it)
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.settings_ai_api_key)) },
        placeholder = { Text(stringResource(R.string.settings_openai_api_key_hint)) },
        visualTransformation = if (openAiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            SensitiveFieldTrailing(
                visible = openAiKeyVisible,
                onToggleVisibility = { openAiKeyVisible = !openAiKeyVisible },
                status = openAiStatus,
                validContentDescription = stringResource(R.string.settings_openai_key_valid),
                invalidContentDescription = stringResource(R.string.settings_openai_key_invalid),
            )
        },
    )
    SecretFieldStatusMessage(openAiStatus, stringResource(R.string.settings_openai_key_testing))

    AiProviderSwitch(stringResource(R.string.settings_modal), provider == AiProvider.Modal) {
        provider = AiCredentialStore.setProviderEnabled(context, AiProvider.Modal, it)
    }
    OutlinedTextField(
        value = modalUrl,
        onValueChange = {
            modalUrl = it
            AiCredentialStore.setModalBaseUrl(context, it)
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged { modalUrlFocused = it.isFocused },
        singleLine = true,
        label = { Text(stringResource(R.string.settings_modal_base_url)) },
        placeholder = { Text("https://…/v1") },
        isError = modalUrl.isNotBlank() && AiCredentialStore.modalApiBase(modalUrl) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
    OutlinedTextField(
        value = modalKey,
        onValueChange = {
            modalKey = it
            AiCredentialStore.setModalApiKey(context, it)
        },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        singleLine = true,
        label = { Text(stringResource(R.string.settings_ai_api_key)) },
        visualTransformation = if (modalKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            SensitiveFieldTrailing(
                visible = modalKeyVisible,
                onToggleVisibility = { modalKeyVisible = !modalKeyVisible },
                status = modalStatus,
                validContentDescription = stringResource(R.string.settings_modal_credentials_valid),
                invalidContentDescription = stringResource(R.string.settings_modal_credentials_invalid),
            )
        },
    )
    SecretFieldStatusMessage(modalStatus, stringResource(R.string.settings_modal_credentials_testing))
    OutlinedTextField(
        value = modalModel,
        onValueChange = {
            modalModel = it
            AiCredentialStore.setModalModel(context, it)
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .onFocusChanged {
                if (!it.isFocused && modalModel.isBlank()) {
                    modalModel = AiCredentialStore.DEFAULT_MODAL_MODEL
                }
            },
        singleLine = true,
        label = { Text(stringResource(R.string.settings_modal_model)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

@Composable
private fun AiProviderSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun SecretFieldStatusMessage(
    status: FieldValidationStatus,
    testingMessage: String = stringResource(R.string.settings_stable_secret_testing),
) {
    when (status) {
        is FieldValidationStatus.Invalid -> {
            Text(
                text = status.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        FieldValidationStatus.Valid -> Unit
        FieldValidationStatus.Testing -> {
            Text(
                text = testingMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        FieldValidationStatus.Unknown -> Unit
    }
}

@Composable
private fun SettingsStatusCard(
    versionName: String,
    librarySizeLabel: String?,
    updateState: AppUpdateUiState?,
    updateInProgress: Boolean,
    onCheckForUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            SettingsStatusRow(
                label = stringResource(R.string.settings_app_version),
                value = stringResource(R.string.settings_app_version_value, versionName),
            )
            SettingsStatusRow(
                label = stringResource(R.string.settings_updates),
                modifier = Modifier.padding(top = 12.dp),
                trailing = {
                    Column(horizontalAlignment = Alignment.End) {
                        OutlinedButton(
                            onClick = onCheckForUpdates,
                            enabled = !updateInProgress,
                        ) {
                            if (updateInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.settings_check_for_updates))
                            }
                        }
                        updateStatusDetail(updateState)?.let { detail ->
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                },
            )
            SettingsStatusRow(
                label = stringResource(R.string.settings_storage),
                value = librarySizeLabel ?: stringResource(R.string.settings_storage_calculating),
                valueColor = if (librarySizeLabel == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun updateStatusDetail(updateState: AppUpdateUiState?): String? =
    when (updateState) {
        is AppUpdateUiState.Checking -> stringResource(R.string.update_app_checking)
        is AppUpdateUiState.Downloading -> {
            val progress = updateState.progress
            if (progress != null) {
                stringResource(R.string.update_app_downloading_percent, (progress * 100).toInt())
            } else {
                stringResource(R.string.update_app_downloading)
            }
        }
        is AppUpdateUiState.UpToDate -> stringResource(
            R.string.update_app_up_to_date,
            updateState.versionName,
        )
        is AppUpdateUiState.ReadyToInstall -> stringResource(
            R.string.update_app_ready,
            updateState.versionName,
        )
        is AppUpdateUiState.Failed -> stringResource(
            R.string.update_app_failed,
            updateState.message,
        )
        null -> null
    }

@Composable
private fun SettingsStatusRow(
    label: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(end = 12.dp),
        )
        when {
            trailing != null -> {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    trailing()
                }
            }
            value != null -> {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = valueColor,
                )
            }
        }
    }
}

@Composable
private fun AppIconPicker(
    selected: AppIcon,
    onSelect: (AppIcon) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconOption(
            label = stringResource(R.string.settings_app_icon_default),
            previewRes = R.drawable.ic_launcher_foreground,
            selected = selected == AppIcon.Default,
            onClick = { onSelect(AppIcon.Default) },
        )
        AppIconOption(
            label = stringResource(R.string.settings_app_icon_alt),
            previewRes = R.drawable.ic_launcher_alt_foreground,
            selected = selected == AppIcon.Alt,
            onClick = { onSelect(AppIcon.Alt) },
        )
        AppIconOption(
            label = stringResource(R.string.settings_app_icon_miguidi),
            previewRes = R.drawable.ic_launcher_miguidi,
            selected = selected == AppIcon.Miguidi,
            onClick = { onSelect(AppIcon.Miguidi) },
        )
    }
}

@Composable
private fun AppIconOption(
    label: String,
    previewRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier = Modifier
            .size(48.dp)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = borderColor,
                shape = shape,
            )
            .clip(shape)
            .background(Color.White)
            .clickable(onClick = onClick),
    ) {
        Image(
            painter = painterResource(previewRes),
            contentDescription = label,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun SensitiveFieldTrailing(
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    status: FieldValidationStatus,
    validContentDescription: String,
    invalidContentDescription: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FieldValidationStatusIcon(
            status = status,
            validContentDescription = validContentDescription,
            invalidContentDescription = invalidContentDescription,
        )
        IconButton(onClick = onToggleVisibility) {
            Icon(
                imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                contentDescription = stringResource(
                    if (visible) R.string.settings_hide_secret else R.string.settings_show_secret,
                ),
            )
        }
    }
}

@Composable
private fun FieldValidationStatusIcon(
    status: FieldValidationStatus,
    validContentDescription: String,
    invalidContentDescription: String,
) {
    when (status) {
        FieldValidationStatus.Testing -> {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.dp,
            )
        }
        FieldValidationStatus.Valid -> {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = validContentDescription,
                tint = Color(0xFF2E7D32),
            )
        }
        is FieldValidationStatus.Invalid -> {
            Icon(
                Icons.Default.Error,
                contentDescription = invalidContentDescription,
                tint = MaterialTheme.colorScheme.error,
            )
        }
        FieldValidationStatus.Unknown -> Unit
    }
}
