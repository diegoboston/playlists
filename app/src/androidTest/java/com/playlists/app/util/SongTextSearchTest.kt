package com.playlists.app.util

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.playlists.app.ai.ChartDraft
import com.playlists.app.ai.ChartSection
import com.playlists.app.data.FileType
import com.playlists.app.data.Song
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class SongTextSearchTest {
    @Test
    fun matchesChartLyricsAndSelectablePdfTextAcrossLines() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context)
        val songsDir = Files.createTempDirectory(context.cacheDir.toPath(), "lyric-search").toFile()
        StageManagerStorage.setSongsDirForTests(songsDir)
        try {
            val chartSong = song(1, "Chart", "chart.pdf")
            val pdfSong = song(2, "PDF", "text.pdf")
            val chart = ChartDraft(
                title = "Chart",
                artist = null,
                sourceKey = null,
                key = null,
                capo = null,
                columns = 1,
                sections = listOf(ChartSection("", listOf("<Am> A golden lantern", "burns brightly"))),
                notes = null,
                sourceUrl = null,
            )
            ChartDraftStore.save(chart, chartSong.filePath)
            File(songsDir, "text.pdf").writeBytes(
                com.playlists.app.render.ChartPdfRenderer.render(
                    chart.copy(title = "PDF", sections = listOf(ChartSection("", listOf("Travel home", "by moonlight")))),
                )
            )

            val search = SongTextSearch()
            val songs = listOf(chartSong, pdfSong)
            assertEquals(listOf(chartSong), search.findMatches(songs, "GOLDEN LANTERN burns"))
            assertEquals(listOf(pdfSong), search.findMatches(songs, "home by moonlight"))
            assertTrue(search.findMatches(songs, "Am A golden").isEmpty())
        } finally {
            StageManagerStorage.setSongsDirForTests(null)
            songsDir.deleteRecursively()
        }
    }

    private fun song(id: Long, title: String, fileName: String) = Song(
        id = id,
        title = title,
        keySignature = "",
        notes = "",
        filePath = SongStoragePaths.normalizeStoredPath(fileName),
        fileType = FileType.PDF.name,
    )
}
