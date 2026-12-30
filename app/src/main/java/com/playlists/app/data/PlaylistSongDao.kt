package com.playlists.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistSongDao {
    @Query(
        """
        SELECT playlistId, COUNT(*) AS songCount
        FROM playlist_songs
        GROUP BY playlistId
        """
    )
    fun observeSongCounts(): Flow<List<PlaylistSongCount>>

    @Query(
        """
        SELECT ps.id, ps.playlistId, ps.songId, ps.position, ps.colorArgb,
               s.title, s.keySignature, s.notes, s.filePath, s.fileType,
               s.numaProgram1, s.numaProgram2, s.numaProgram3
        FROM playlist_songs ps
        INNER JOIN songs s ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.position ASC
        """
    )
    fun observeForPlaylist(playlistId: Long): Flow<List<PlaylistSongWithDetails>>

    @Query(
        """
        SELECT ps.id, ps.playlistId, ps.songId, ps.position, ps.colorArgb,
               s.title, s.keySignature, s.notes, s.filePath, s.fileType,
               s.numaProgram1, s.numaProgram2, s.numaProgram3
        FROM playlist_songs ps
        INNER JOIN songs s ON s.id = ps.songId
        WHERE ps.playlistId = :playlistId
        ORDER BY ps.position ASC
        """
    )
    suspend fun getForPlaylist(playlistId: Long): List<PlaylistSongWithDetails>

    @Insert
    suspend fun insert(entry: PlaylistSong): Long

    @Query("SELECT songId FROM playlist_songs WHERE id = :entryId")
    suspend fun getSongId(entryId: Long): Long?

    @Query(
        """
        UPDATE playlist_songs SET songId = :replacementId
        WHERE id = :entryId AND songId = :originalSongId
          AND EXISTS (SELECT 1 FROM songs WHERE id = :replacementId)
        """
    )
    suspend fun replaceSong(entryId: Long, originalSongId: Long, replacementId: Long): Int

    @Query("UPDATE playlist_songs SET colorArgb = :colorArgb WHERE id = :entryId")
    suspend fun setSongColor(entryId: Long, colorArgb: Int?)

    @Query("DELETE FROM playlist_songs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun deleteAllForPlaylist(playlistId: Long)

    @Query("DELETE FROM playlist_songs WHERE songId = :songId")
    suspend fun deleteAllForSong(songId: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query("UPDATE playlist_songs SET position = :position WHERE id = :entryId AND playlistId = :playlistId")
    suspend fun updatePosition(playlistId: Long, entryId: Long, position: Int)

    @Query(
        """
        SELECT p.name FROM playlists p
        INNER JOIN playlist_songs ps ON ps.playlistId = p.id
        WHERE ps.songId = :songId
        ORDER BY p.sortOrder ASC, p.id ASC
        """
    )
    suspend fun playlistNamesForSong(songId: Long): List<String>

    @Transaction
    suspend fun replaceOrder(playlistId: Long, entryIdsInOrder: List<Long>) {
        entryIdsInOrder.forEachIndexed { index, entryId ->
            updatePosition(playlistId, entryId, -(index + 1))
        }
        entryIdsInOrder.forEachIndexed { index, entryId ->
            updatePosition(playlistId, entryId, index)
        }
    }
}
