package com.playlists.app.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistSongActionsTest {
    @Test
    fun replaceKeepsEntryPositionAndColorWithoutChangingTheArchive() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val songs = db.songDao()
            val entries = db.playlistSongDao()
            val playlists = PlaylistRepository(db.playlistDao(), entries)
            val playlistId = playlists.create("Set")
            val originalId = songs.insert(song("First"))
            val secondId = songs.insert(song("Second"))
            val replacementId = songs.insert(song("Replacement"))
            playlists.addSong(playlistId, originalId)
            playlists.addSong(playlistId, secondId)
            val entry = playlists.getSongs(playlistId).first()
            val highlight = 0xFFFFF176.toInt()
            playlists.setSongColor(entry.id, highlight)

            assertTrue(playlists.replaceSong(entry.id, originalId, replacementId))
            val updated = playlists.getSongs(playlistId)
            assertEquals(listOf(replacementId, secondId), updated.map { it.songId })
            assertEquals(entry.id, updated.first().id)
            assertEquals(entry.position, updated.first().position)
            assertEquals(highlight, updated.first().colorArgb)
            assertNotNull(songs.getById(originalId))
            assertFalse(playlists.replaceSong(entry.id, originalId, secondId))
            assertFalse(playlists.replaceSong(entry.id, replacementId, Long.MAX_VALUE))

            val copy = requireNotNull(playlists.duplicate(playlistId, "Set copy"))
            assertEquals(highlight, playlists.getSongs(copy).first().colorArgb)
            playlists.setSongColor(entry.id, null)
            assertNull(playlists.getSongs(playlistId).first().colorArgb)
            assertNull(playlists.removeSong(playlists.getSongs(copy).first().id))
            assertEquals(replacementId, playlists.getSongs(playlistId).first().songId)
        } finally {
            db.close()
        }
    }

    private fun song(title: String) = Song(
        title = title,
        keySignature = "",
        notes = "",
        filePath = "",
        fileType = FileType.PDF.name,
    )
}
