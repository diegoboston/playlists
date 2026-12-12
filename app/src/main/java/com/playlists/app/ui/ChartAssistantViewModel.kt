package com.playlists.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.playlists.app.PlaylistsApp
import com.playlists.app.ai.ChartAssistantException
import com.playlists.app.ai.ChartAssistantService
import com.playlists.app.ai.ChartDraft
import com.playlists.app.ai.ChartIntent
import com.playlists.app.ai.ChartSearchMode
import com.playlists.app.ai.OpenAiException
import com.playlists.app.ai.PlaylistNameResolver
import com.playlists.app.ai.AiJsonHelper
import com.playlists.app.find.WebSearchService
import com.playlists.app.data.FileType
import com.playlists.app.data.Playlist
import com.playlists.app.data.Song
import com.playlists.app.find.SearchResult
import com.playlists.app.util.AiCredentialStore
import com.playlists.app.util.AiProvider
import com.playlists.app.util.AudioRecorder
import com.playlists.app.render.ChartPdfRenderer
import com.playlists.app.render.ChartPdfLayout
import com.playlists.app.render.AccidentalSpelling
import com.playlists.app.render.ChordTransposer
import com.playlists.app.util.ChartDraftStore
import com.playlists.app.util.FileStorage
import com.playlists.app.util.SongStoragePaths
import com.playlists.app.ui.PdfHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

sealed class ChartAssistantUiState {
    data object Idle : ChartAssistantUiState()
    data object Recording : ChartAssistantUiState()
    data object Processing : ChartAssistantUiState()
    data class IntentReady(
        val intent: ChartIntent,
        val playlist: Playlist?,
    ) : ChartAssistantUiState()
    data class SearchResults(
        val intent: ChartIntent,
        val playlist: Playlist?,
        val results: List<SearchResult>,
        val errorMessage: String? = null,
    ) : ChartAssistantUiState()
    data class Preview(
        val intent: ChartIntent,
        val playlist: Playlist?,
        val sourceDraft: ChartDraft,
        val draft: ChartDraft,
        val semitoneOffset: Int = 0,
        val pdfFile: File,
        val transposeNote: String?,
        val previewRevision: Int = 0,
        val spellingPreference: AccidentalSpelling = AccidentalSpelling.Auto,
        val chartKeyGuessed: Boolean = false,
        val bodyTextSize: Float? = null,
        val remainingResults: List<SearchResult> = emptyList(),
        val sourceResult: SearchResult? = null,
        val nextSearchOffset: Int = 5,
    ) : ChartAssistantUiState()
    data class Error(val message: String) : ChartAssistantUiState()
}

class ChartAssistantViewModel(
    app: Application,
    private val playlistId: Long?,
) : AndroidViewModel(app) {
    private val playlistsApp = PlaylistsApp.from(app)
    private val playlistRepo = playlistsApp.playlistRepository
    private val songRepo = playlistsApp.songRepository
    private val audioRecorder = AudioRecorder(app)

    private val _uiState = MutableStateFlow<ChartAssistantUiState>(ChartAssistantUiState.Idle)
    val uiState: StateFlow<ChartAssistantUiState> = _uiState.asStateFlow()

    private val _savedSongId = MutableSharedFlow<Long>()
    val savedSongId: SharedFlow<Long> = _savedSongId.asSharedFlow()

    private val _diagnostics = MutableStateFlow<List<String>>(emptyList())
    val diagnostics: StateFlow<List<String>> = _diagnostics.asStateFlow()

    private var workJob: Job? = null
    private var pendingSearchMode: ChartSearchMode = ChartSearchMode.ChordsAndLyrics

    fun startRecording(searchMode: ChartSearchMode) {
        if (_uiState.value is ChartAssistantUiState.Recording) return
        if (AiCredentialStore.selectedProvider(getApplication()) != AiProvider.OpenAI) return
        pendingSearchMode = searchMode
        runCatching { audioRecorder.start() }
            .onSuccess { _uiState.value = ChartAssistantUiState.Recording }
            .onFailure { _uiState.value = ChartAssistantUiState.Error(it.message ?: "Mic failed") }
    }

    fun stopRecordingAndProcess() {
        if (_uiState.value !is ChartAssistantUiState.Recording) return
        val audioFile = audioRecorder.stop()
        if (audioFile == null) {
            _uiState.value = ChartAssistantUiState.Error("No audio recorded")
            return
        }
        _uiState.value = ChartAssistantUiState.Processing
        viewModelScope.launch {
            processAudio(audioFile, pendingSearchMode)
        }
    }

    fun cancelRecording() {
        audioRecorder.stop()
        _uiState.value = ChartAssistantUiState.Idle
    }

    fun searchFromText(text: String, searchMode: ChartSearchMode) {
        if (_uiState.value is ChartAssistantUiState.Processing ||
            _uiState.value is ChartAssistantUiState.Recording ||
            _uiState.value is ChartAssistantUiState.Preview
        ) {
            return
        }
        _uiState.value = ChartAssistantUiState.Processing
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val playlist = playlistId?.let { playlistRepo.getById(it) }
                    val intent = ChartIntent.fromTypedQuery(
                        text = text,
                        searchMode = searchMode,
                        playlistName = playlist?.name,
                    ) ?: throw ChartAssistantException("Enter a song title")
                    intent to playlist
                }
            }.onSuccess { (intent, playlist) ->
                searchForIntent(intent, playlist)
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.userMessage())
            }
        }
    }

    fun importPastedText(text: String, searchMode: ChartSearchMode) {
        if (_uiState.value != ChartAssistantUiState.Idle) return
        _diagnostics.value = emptyList()
        _uiState.value = ChartAssistantUiState.Processing
        launchWork {
            try {
                val preview = withContext(Dispatchers.IO) {
                    val context = getApplication<Application>()
                    val client = AiCredentialStore.activeClient(context) { message ->
                        _diagnostics.value = _diagnostics.value + message
                    } ?: throw ChartAssistantException(AiCredentialStore.SETUP_MESSAGE)
                    val playlist = playlistId?.let { playlistRepo.getById(it) }
                    if (playlistId != null && playlist == null) throw ChartAssistantException("Playlist not found")
                    val draft = client.extractPastedText(text, searchMode)
                        ?: throw ChartAssistantException("Could not extract a song from the pasted text")
                    val size = ChartPdfRenderer.resolvedBodyTextSize(draft)
                    val resolved = draft.copy(bodyTextSize = size)
                    val file = File.createTempFile("chart-preview-", ".pdf", context.cacheDir)
                    file.writeBytes(ChartPdfRenderer.render(resolved, size))
                    _diagnostics.value = _diagnostics.value + "PDF rendered: ${file.length()} bytes. Ready for preview."
                    ChartAssistantUiState.Preview(
                        intent = ChartIntent.fromTypedQuery(draft.title, searchMode)!!,
                        playlist = playlist, sourceDraft = resolved, draft = resolved,
                        pdfFile = file, transposeNote = null,
                        chartKeyGuessed = draft.isChartKeyGuessed(), bodyTextSize = size,
                    )
                }
                _uiState.value = preview
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _diagnostics.value = _diagnostics.value + "Import failed: ${error.javaClass.simpleName}"
                _uiState.value = ChartAssistantUiState.Error(error.userMessage())
            }
        }
    }

    fun retrySearch() {
        val state = _uiState.value
        if (state is ChartAssistantUiState.IntentReady) {
            searchForIntent(state.intent, state.playlist)
        }
    }

    fun tryNextResult() {
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        if (state.remainingResults.isEmpty()) {
            _uiState.value = ChartAssistantUiState.Error("No more search results")
            return
        }
        state.pdfFile.delete()
        _uiState.value = ChartAssistantUiState.Processing
        searchForIntent(state.intent, state.playlist, state.nextSearchOffset)
    }

    /**
     * Handle in-screen back. Returns true when the assistant should stay
     * (cancel in-flight work or leave an error). Preview and Cancel leave Find chart.
     */
    fun handleBack(): Boolean {
        val current = _uiState.value
        val next = chartAssistantStateAfterBack(
            state = current,
            workInFlight = workJob?.isActive == true,
        )
        when (current) {
            is ChartAssistantUiState.Preview -> current.pdfFile.delete()
            is ChartAssistantUiState.Processing -> workJob?.cancel()
            else -> Unit
        }
        if (next == null) {
            if (current is ChartAssistantUiState.Preview) {
                _uiState.value = ChartAssistantUiState.Idle
            }
            return false
        }
        _uiState.value = next
        return true
    }

    fun importSharedUrl(url: String, titleHint: String) {
        if (_uiState.value is ChartAssistantUiState.Processing ||
            _uiState.value is ChartAssistantUiState.Preview
        ) {
            return
        }
        viewModelScope.launch {
            val playlist = playlistId?.let { id -> playlistRepo.getById(id) }
            val intent = ChartIntent(
                action = "find_chart",
                songTitle = titleHint,
                artist = null,
                key = null,
                playlistName = playlist?.name,
            )
            _uiState.value = ChartAssistantUiState.Processing
            extractFromQueue(
                intent,
                playlist,
                listOf(SearchResult(title = titleHint, url = url, snippet = "")),
            )
        }
    }

    fun confirmSave() {
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        _uiState.value = ChartAssistantUiState.Processing
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    saveChart(state)
                }
            }.onSuccess { songId ->
                _savedSongId.emit(songId)
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Save failed")
            }
        }
    }

    fun dismissError() {
        _uiState.value = ChartAssistantUiState.Idle
    }

    fun cancelPreview() {
        val current = _uiState.value
        if (current is ChartAssistantUiState.Preview) {
            current.pdfFile.delete()
        }
        workJob?.cancel()
        _uiState.value = ChartAssistantUiState.Idle
    }

    fun nudgePreviewKey(semitones: Int) {
        if (semitones == 0) return
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val newOffset = state.semitoneOffset + semitones
                    renderPreviewState(
                        state = state,
                        semitoneOffset = newOffset,
                        spellingPreference = AccidentalSpelling.Auto,
                    )
                }
            }.onSuccess { updated ->
                _uiState.value = updated
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Transpose failed")
            }
        }
    }

    fun setChartKey(chartKey: String) {
        val trimmed = chartKey.trim()
        if (trimmed.isEmpty()) return
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        if (trimmed.equals(state.sourceDraft.chartKeyLabel(), ignoreCase = true)) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    renderPreviewState(
                        state = state.copy(
                            sourceDraft = state.sourceDraft.withChartKey(trimmed),
                            chartKeyGuessed = false,
                        ),
                        semitoneOffset = 0,
                        spellingPreference = AccidentalSpelling.Auto,
                    )
                }
            }.onSuccess { updated ->
                _uiState.value = updated
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Could not set chart key")
            }
        }
    }

    fun setSpellingPreference(spelling: AccidentalSpelling) {
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        if (state.spellingPreference == spelling) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    renderPreviewState(
                        state = state,
                        semitoneOffset = state.semitoneOffset,
                        spellingPreference = spelling,
                    )
                }
            }.onSuccess { updated ->
                _uiState.value = updated
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Transpose failed")
            }
        }
    }

    fun nudgeFontSize(delta: Int) {
        if (delta == 0) return
        val state = _uiState.value as? ChartAssistantUiState.Preview ?: return
        val current = state.bodyTextSize
            ?: ChartPdfRenderer.resolvedBodyTextSize(state.draft)
        val next = (current + delta).coerceIn(ChartPdfLayout.MIN_TEXT_SIZE, ChartPdfLayout.MAX_FONT_SIZE)
        if (next == current) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    renderPreviewState(
                        state = state,
                        semitoneOffset = state.semitoneOffset,
                        spellingPreference = state.spellingPreference,
                        bodyTextSize = next,
                    )
                }
            }.onSuccess { updated ->
                _uiState.value = updated
            }.onFailure {
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Could not change font")
            }
        }
    }

    private fun draftAtOffset(
        source: ChartDraft,
        offset: Int,
        spelling: AccidentalSpelling = AccidentalSpelling.Auto,
    ): ChartDraft = ChordTransposer.transposeBySemitones(source, offset, spelling)

    private fun renderPreviewState(
        state: ChartAssistantUiState.Preview,
        semitoneOffset: Int,
        spellingPreference: AccidentalSpelling,
        bodyTextSize: Float? = state.bodyTextSize,
    ): ChartAssistantUiState.Preview {
        val newDraft = draftAtOffset(state.sourceDraft, semitoneOffset, spellingPreference)
        val resolvedSize = ChartPdfRenderer.resolvedBodyTextSize(newDraft, bodyTextSize)
        val pdfBytes = ChartPdfRenderer.render(newDraft, resolvedSize)
        PdfHelper.invalidate(state.pdfFile)
        state.pdfFile.writeBytes(pdfBytes)
        return state.copy(
            draft = newDraft.copy(bodyTextSize = resolvedSize),
            semitoneOffset = semitoneOffset,
            spellingPreference = spellingPreference,
            bodyTextSize = resolvedSize,
            transposeNote = null,
            previewRevision = state.previewRevision + 1,
        )
    }

    private suspend fun processAudio(audioFile: File, searchMode: ChartSearchMode) {
        val context = getApplication<Application>()
        val client = AiCredentialStore.activeClient(context)
        if (client == null || AiCredentialStore.selectedProvider(context) != AiProvider.OpenAI) {
            _uiState.value = ChartAssistantUiState.Error("Voice search requires OpenAI")
            audioFile.delete()
            return
        }
        runCatching {
            withContext(Dispatchers.IO) {
                val playlists = playlistRepo.getAll()
                val transcript = client.transcribeAudio(audioFile)
                if (transcript.isBlank()) {
                    throw ChartAssistantException("Could not understand audio")
                }
                val intent = client.parseIntent(
                    transcript = transcript,
                    playlistsContextJson = AiJsonHelper.playlistsContext(
                        playlists.map { it.id to it.name },
                        playlistId,
                    ),
                    searchMode = searchMode,
                ) ?: throw ChartAssistantException("Could not parse command")
                val playlist = PlaylistNameResolver.resolve(
                    name = intent.playlistName,
                    playlists = playlists,
                    defaultPlaylistId = playlistId,
                )
                if (playlistId != null && playlist == null) {
                    throw ChartAssistantException("Playlist not found")
                }
                intent.copy(transcript = transcript, searchMode = searchMode) to playlist
            }
        }.onSuccess { (intent, playlist) ->
            audioFile.delete()
            _uiState.value = ChartAssistantUiState.IntentReady(intent, playlist)
            searchForIntent(intent, playlist)
        }.onFailure { error ->
            audioFile.delete()
            _uiState.value = ChartAssistantUiState.Error(error.userMessage())
        }
    }

    private fun searchForIntent(intent: ChartIntent, playlist: Playlist?, offset: Int = 0) {
        if (!AiCredentialStore.isReady(getApplication())) {
            _uiState.value = ChartAssistantUiState.Error(AiCredentialStore.SETUP_MESSAGE)
            return
        }
        _uiState.value = ChartAssistantUiState.Processing
        launchWork {
            val results = runCatching {
                withContext(Dispatchers.IO) {
                    WebSearchService.search(intent.searchQuery(), offset = offset)
                }
            }.getOrElse {
                if (it is CancellationException) throw it
                _uiState.value = ChartAssistantUiState.Error(it.message ?: "Search failed")
                return@launchWork
            }
            if (results.isEmpty()) {
                _uiState.value = ChartAssistantUiState.Error("No search results")
                return@launchWork
            }
            extractFromBatch(intent, playlist, results, offset)
        }
    }

    private suspend fun extractFromBatch(
        intent: ChartIntent,
        playlist: Playlist?,
        results: List<SearchResult>,
        offset: Int,
    ) {
        val context = getApplication<Application>()
        val client = AiCredentialStore.activeClient(context)
            ?: run {
                _uiState.value = ChartAssistantUiState.Error(AiCredentialStore.SETUP_MESSAGE)
                return
            }
        runCatching {
            withContext(Dispatchers.IO) {
                val service = ChartAssistantService(client)
                val draft = service.fetchAndExtractChartBatch(results, intent)
                val previewFile = File(context.cacheDir, "chart-preview-${System.currentTimeMillis()}.pdf")
                val resolvedSize = ChartPdfRenderer.resolvedBodyTextSize(draft)
                previewFile.writeBytes(ChartPdfRenderer.render(draft, resolvedSize))
                draft.copy(bodyTextSize = resolvedSize) to PreviewBundle(previewFile, resolvedSize)
            }
        }.onSuccess { (draft, bundle) ->
            _uiState.value = ChartAssistantUiState.Preview(
                intent = intent,
                playlist = playlist,
                sourceDraft = draft,
                draft = draft,
                pdfFile = bundle.file,
                transposeNote = null,
                chartKeyGuessed = draft.isChartKeyGuessed(),
                bodyTextSize = bundle.bodyTextSize,
                remainingResults = results.takeIf { it.size == 5 } ?: emptyList(),
                sourceResult = results.firstOrNull(),
                nextSearchOffset = offset + results.size,
            )
        }.onFailure {
            if (it is CancellationException) throw it
            _uiState.value = ChartAssistantUiState.Error(it.userMessage())
        }
    }

    private suspend fun extractFromQueue(
        intent: ChartIntent,
        playlist: Playlist?,
        queue: List<SearchResult>,
    ) {
        if (queue.isEmpty()) {
            _uiState.value = ChartAssistantUiState.Error("Could not extract chart from page")
            return
        }
        extractFromResult(intent, playlist, queue.first(), remaining = queue.drop(1))
    }

    private suspend fun extractFromResult(
        intent: ChartIntent,
        playlist: Playlist?,
        result: SearchResult,
        remaining: List<SearchResult>,
    ) {
        val context = getApplication<Application>()
        val client = AiCredentialStore.activeClient(context)
            ?: run {
                _uiState.value = ChartAssistantUiState.Error(AiCredentialStore.SETUP_MESSAGE)
                return
            }
        runCatching {
            withContext(Dispatchers.IO) {
                val service = ChartAssistantService(client)
                val draft = service.fetchAndExtractChart(result, intent)
                val previewFile = File(context.cacheDir, "chart-preview-${System.currentTimeMillis()}.pdf")
                val resolvedSize = ChartPdfRenderer.resolvedBodyTextSize(draft)
                previewFile.writeBytes(ChartPdfRenderer.render(draft, resolvedSize))
                draft.copy(bodyTextSize = resolvedSize) to PreviewBundle(previewFile, resolvedSize)
            }
        }.onSuccess { (draft, bundle) ->
            _uiState.value = ChartAssistantUiState.Preview(
                intent = intent,
                playlist = playlist,
                sourceDraft = draft,
                draft = draft,
                semitoneOffset = 0,
                pdfFile = bundle.file,
                transposeNote = null,
                chartKeyGuessed = draft.isChartKeyGuessed(),
                bodyTextSize = bundle.bodyTextSize,
                remainingResults = remaining,
                sourceResult = result,
            )
        }.onFailure {
            if (it is CancellationException) throw it
            if (remaining.isNotEmpty()) {
                extractFromQueue(intent, playlist, remaining)
            } else {
                _uiState.value = ChartAssistantUiState.Error(it.userMessage())
            }
        }
    }

    private fun launchWork(block: suspend () -> Unit) {
        workJob?.cancel()
        workJob = viewModelScope.launch { block() }
    }

    private suspend fun saveChart(state: ChartAssistantUiState.Preview): Long {
        val draft = state.draft
        val key = draft.key.orEmpty()
        val notes = buildNotes(draft, state.intent.searchMode)
        val storedFile = FileStorage.storeBytes(state.pdfFile.readBytes(), "pdf")
        val storedPath = SongStoragePaths.toStoredPath(storedFile)
        ChartDraftStore.save(
            state.sourceDraft.copy(bodyTextSize = state.bodyTextSize),
            storedPath,
        )
        state.pdfFile.delete()
        val songId = songRepo.insert(
            Song(
                title = draft.title,
                keySignature = key,
                notes = notes,
                filePath = storedPath,
                fileType = FileType.PDF.name,
            ),
        )
        state.playlist?.let { playlistRepo.addSong(it.id, songId) }
        return songId
    }

    private fun buildNotes(draft: ChartDraft, searchMode: ChartSearchMode): String {
        return buildList {
            add(if (searchMode == ChartSearchMode.LyricsOnly) Song.NOTES_AI_LYRICS else Song.NOTES_AI_CHART)
            draft.sourceUrl?.let { add(it) }
            draft.artist?.let { add(it) }
        }.joinToString(" · ")
    }

    private fun Throwable.userMessage(): String = when (this) {
        is OpenAiException -> message ?: "AI request failed"
        is ChartAssistantException -> message ?: "Chart assistant error"
        else -> message ?: "Something went wrong"
    }

    private data class PreviewBundle(val file: File, val bodyTextSize: Float)
}

/** Next UI state after in-screen back, or null to leave the assistant. */
internal fun chartAssistantStateAfterBack(
    state: ChartAssistantUiState,
    workInFlight: Boolean,
): ChartAssistantUiState? = when (state) {
    is ChartAssistantUiState.Preview -> null
    is ChartAssistantUiState.Processing ->
        ChartAssistantUiState.Idle.takeIf { workInFlight }
    is ChartAssistantUiState.Error -> ChartAssistantUiState.Idle
    else -> null
}
