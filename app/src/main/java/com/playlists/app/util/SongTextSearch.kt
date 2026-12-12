package com.playlists.app.util

import android.util.LruCache
import com.playlists.app.ai.lyricLines
import com.playlists.app.data.FileType
import com.playlists.app.data.Song
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

internal class SongTextSearch {
    private data class FileVersion(val path: String, val modified: Long, val length: Long)

    private val cachedText = object : LruCache<FileVersion, String>(1_000_000) {
        override fun sizeOf(key: FileVersion, value: String): Int = value.length.coerceAtLeast(1)
    }

    suspend fun findMatches(songs: List<Song>, query: String): List<Song> {
        val phrase = normalizeWhitespace(query)
        if (phrase.isEmpty()) return emptyList()
        return songs.filter { song ->
            currentCoroutineContext().ensureActive()
            songText(song).contains(phrase, ignoreCase = true)
        }
    }

    private fun songText(song: Song): String {
        if (song.filePath.isBlank() || song.fileType != FileType.PDF.name) return ""
        val chart = ChartDraftStore.resolveChartFile(song.filePath)
        if (chart.isFile) {
            val lyrics = readCached(chart) {
                ChartDraftStore.load(song.filePath)?.sections.orEmpty()
                    .flatMap { it.lyricLines() }
                    .joinToString(" ")
            }
            if (lyrics.isNotEmpty()) return lyrics
        }

        val pdf = SongStoragePaths.resolve(song.filePath)
        if (!pdf.isFile) return ""
        return readCached(pdf) {
            PDDocument.load(pdf, MemoryUsageSetting.setupMixed(8L * 1024 * 1024)).use { document ->
                PDFTextStripper().getText(document)
            }
        }
    }

    private fun readCached(file: File, readText: () -> String): String {
        val version = FileVersion(file.absolutePath, file.lastModified(), file.length())
        cachedText.get(version)?.let { return it }
        val text = runCatching { normalizeWhitespace(readText()) }.getOrDefault("")
        cachedText.put(version, text)
        return text
    }

    private fun normalizeWhitespace(text: String): String = text.replace(WHITESPACE, " ").trim()

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
