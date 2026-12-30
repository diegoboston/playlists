package com.playlists.app.data

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.playlists.app.ui.SongDisplay
import com.playlists.app.util.SongTitleMigration
import com.playlists.app.util.StageManagerStorage

@Database(
    entities = [Song::class, Playlist::class, PlaylistSong::class],
    version = 11,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun playlistSongDao(): PlaylistSongDao

    /** Merge WAL into playlists.db so a copied library folder is self-contained. */
    fun checkpointWal() {
        runCatching {
            openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
                if (!cursor.moveToFirst()) {
                    Log.w(TAG, "WAL checkpoint returned no row")
                    return@use
                }
                val busy = cursor.getInt(0)
                val logFrames = cursor.getInt(1)
                val checkpointed = cursor.getInt(2)
                if (busy != 0) {
                    Log.w(
                        TAG,
                        "WAL checkpoint busy=$busy log=$logFrames checkpointed=$checkpointed",
                    )
                } else {
                    Log.i(TAG, "WAL checkpoint log=$logFrames checkpointed=$checkpointed")
                }
            }
        }.onFailure { Log.w(TAG, "WAL checkpoint failed", it) }
    }

    companion object {
        private const val TAG = "AppDatabase"

        @Volatile
        private var instance: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN deletedAt INTEGER")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE playlists ADD COLUMN colorArgb INTEGER")
                db.execSQL(
                    """
                    UPDATE playlists SET sortOrder = (
                        SELECT COUNT(*) FROM playlists AS p2
                        WHERE p2.createdAt > playlists.createdAt
                           OR (p2.createdAt = playlists.createdAt AND p2.id > playlists.id)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE songs SET sortOrder = (
                        SELECT COUNT(*) FROM songs AS s2
                        WHERE s2.createdAt > songs.createdAt
                           OR (s2.createdAt = songs.createdAt AND s2.id > songs.id)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN lastViewedAt INTEGER")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE songs ADD COLUMN isPlaceholder INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM playlist_songs
                    WHERE songId IN (SELECT id FROM songs WHERE deletedAt IS NOT NULL)
                    """.trimIndent(),
                )
                db.execSQL("DELETE FROM songs WHERE deletedAt IS NOT NULL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS songs_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        keySignature TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        filePath TEXT NOT NULL,
                        fileType TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        lastViewedAt INTEGER,
                        isPlaceholder INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO songs_new (
                        id, title, keySignature, notes, filePath, fileType, mimeType,
                        createdAt, sortOrder, lastViewedAt, isPlaceholder
                    )
                    SELECT
                        id, title, keySignature, notes, filePath, fileType, mimeType,
                        createdAt, sortOrder, lastViewedAt, isPlaceholder
                    FROM songs
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE songs")
                db.execSQL("ALTER TABLE songs_new RENAME TO songs")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val marker = SongDisplay.PLACEHOLDER_MARKER
                db.execSQL(
                    """
                    UPDATE songs
                    SET title = title || ?,
                        notes = CASE
                            WHEN trim(notes) = '' THEN 'placeholder'
                            WHEN lower(notes) LIKE '%placeholder%' THEN notes
                            ELSE notes || ' placeholder'
                        END
                    WHERE isPlaceholder = 1
                    """.trimIndent(),
                    arrayOf(marker),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS songs_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        keySignature TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        filePath TEXT NOT NULL,
                        fileType TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        lastViewedAt INTEGER
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO songs_new (
                        id, title, keySignature, notes, filePath, fileType,
                        createdAt, sortOrder, lastViewedAt
                    )
                    SELECT
                        id, title, keySignature, notes, filePath, fileType,
                        createdAt, sortOrder, lastViewedAt
                    FROM songs
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE songs")
                db.execSQL("ALTER TABLE songs_new RENAME TO songs")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.query("SELECT id, title, keySignature, notes FROM songs").use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow("id")
                    val titleIdx = cursor.getColumnIndexOrThrow("title")
                    val keyIdx = cursor.getColumnIndexOrThrow("keySignature")
                    val notesIdx = cursor.getColumnIndexOrThrow("notes")
                    while (cursor.moveToNext()) {
                        val parsed = SongTitleMigration.parse(
                            title = cursor.getString(titleIdx).orEmpty(),
                            existingKey = cursor.getString(keyIdx).orEmpty(),
                            existingNotes = cursor.getString(notesIdx).orEmpty(),
                        )
                        db.execSQL(
                            "UPDATE songs SET title = ?, keySignature = ?, notes = ? WHERE id = ?",
                            arrayOf(
                                parsed.title,
                                parsed.keySignature,
                                parsed.notes,
                                cursor.getLong(idIdx),
                            ),
                        )
                    }
                }
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlist_songs ADD COLUMN colorArgb INTEGER")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (slot in 1..3) {
                    db.execSQL("ALTER TABLE songs ADD COLUMN numaProgram$slot INTEGER")
                }
            }
        }

        fun get(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    StageManagerStorage.dbFile().absolutePath,
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                    )
                    .build().also { instance = it }
            }
        }
    }
}
