package com.family.tales.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val bookId: String,
    val title: String,
    val author: String,
    val category: String,
    val language: String,
    val ageRange: String,
    val narrator: String,
    val coverCachePath: String,
    val chapterCount: Int,
    val totalDurationSec: Int,
)

@Entity(tableName = "chapters", primaryKeys = ["bookId", "chapterId"])
data class ChapterEntity(
    val bookId: String,
    val chapterId: String,
    val index: Int,
    val title: String,
    val audioUri: String,
    val durationSec: Int,
    val introText: String,
)

@Entity(tableName = "playback_progress")
data class PlaybackProgressEntity(
    @PrimaryKey val bookId: String,
    val chapterId: String,
    val chapterIndex: Int,
    val positionMs: Long,
    val updatedAtMs: Long,
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val libraryTreeUri: String? = null,
    val libraryDisplayName: String = "",
    val playbackSpeed: Float = 1.0f,
    val rewindOnResume: Boolean = true,
    val steeringWheelSeekMode: Boolean = false,
    val lastBookId: String? = null,
)

@Dao
interface TalesDao {
    @Query("SELECT * FROM books ORDER BY title ASC")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY title ASC")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE bookId = :bookId LIMIT 1")
    suspend fun getBook(bookId: String): BookEntity?

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY `index` ASC")
    fun observeChapters(bookId: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY `index` ASC")
    suspend fun getChapters(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters ORDER BY bookId ASC, `index` ASC")
    fun observeAllChapters(): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM playback_progress")
    fun observeAllProgress(): Flow<List<PlaybackProgressEntity>>

    @Query("SELECT * FROM playback_progress")
    suspend fun getAllProgress(): List<PlaybackProgressEntity>

    @Query("SELECT * FROM playback_progress WHERE bookId = :bookId LIMIT 1")
    suspend fun getProgress(bookId: String): PlaybackProgressEntity?

    @Query("SELECT * FROM playback_progress ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getMostRecentProgress(): PlaybackProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: PlaybackProgressEntity)

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettings(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapters(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId IN (:bookIds)")
    suspend fun deleteChaptersForBooks(bookIds: List<String>)

    @Query("DELETE FROM books WHERE bookId IN (:bookIds)")
    suspend fun deleteBooks(bookIds: List<String>)

    @Query("DELETE FROM playback_progress WHERE bookId IN (:bookIds)")
    suspend fun deleteProgressForBooks(bookIds: List<String>)

    @Transaction
    suspend fun applyScannedLibrary(
        books: List<BookEntity>,
        chapters: List<ChapterEntity>,
        bookIdsToDelete: List<String>,
        preservedProgress: List<PlaybackProgressEntity>,
    ) {
        if (bookIdsToDelete.isNotEmpty()) {
            deleteChaptersForBooks(bookIdsToDelete)
            deleteBooks(bookIdsToDelete)
            deleteProgressForBooks(bookIdsToDelete)
        }
        val scannedIds = books.map { it.bookId }
        if (scannedIds.isNotEmpty()) {
            deleteChaptersForBooks(scannedIds)
            upsertBooks(books)
            upsertChapters(chapters)
        }
        for (prog in preservedProgress) {
            upsertProgress(prog)
        }
    }
}

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        PlaybackProgressEntity::class,
        AppSettingsEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TalesDatabase : RoomDatabase() {
    abstract fun dao(): TalesDao

    companion object {
        @Volatile
        private var instance: TalesDatabase? = null

        fun getInstance(context: Context): TalesDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TalesDatabase::class.java,
                    "tales_library.db",
                ).build().also { instance = it }
            }
    }
}
