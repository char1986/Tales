package com.family.tales.data

import android.content.Context
import android.net.Uri
import com.family.tales.domain.ChapterDurationInfo
import com.family.tales.domain.LibraryMerger
import com.family.tales.domain.PlaybackProgressSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class BookShelfItem(
    val book: BookEntity,
    val progress: PlaybackProgressEntity?,
    val progressRatio: Float,
)

data class ScanSummary(
    val bookCount: Int,
    val chapterCount: Int,
    val warnings: List<String>,
)

class TalesRepository(
    private val context: Context,
    private val database: TalesDatabase,
) {
    private val dao = database.dao()

    val settingsFlow: Flow<AppSettingsEntity> =
        dao.observeSettings().map { it ?: AppSettingsEntity() }

    val bookshelfFlow: Flow<List<BookShelfItem>> = combine(
        dao.observeBooks(),
        dao.observeAllChapters(),
        dao.observeAllProgress(),
    ) { books, chapters, progresses ->
        val chaptersByBook = chapters.groupBy { it.bookId }
        val progressByBook = progresses.associateBy { it.bookId }
        books.map { book ->
            val chInfos = chaptersByBook[book.bookId].orEmpty().map {
                ChapterDurationInfo(it.chapterId, it.index, it.durationSec)
            }
            val prog = progressByBook[book.bookId]
            val snap = prog?.let {
                PlaybackProgressSnapshot(it.bookId, it.chapterId, it.chapterIndex, it.positionMs, it.updatedAtMs)
            }
            BookShelfItem(
                book = book,
                progress = prog,
                progressRatio = LibraryMerger.computeBookProgressRatio(chInfos, snap),
            )
        }
    }

    fun observeChapters(bookId: String): Flow<List<ChapterEntity>> = dao.observeChapters(bookId)

    suspend fun getBook(bookId: String): BookEntity? = dao.getBook(bookId)

    suspend fun getChapters(bookId: String): List<ChapterEntity> = dao.getChapters(bookId)

    suspend fun getProgress(bookId: String): PlaybackProgressEntity? = dao.getProgress(bookId)

    suspend fun getMostRecentProgress(): PlaybackProgressEntity? = dao.getMostRecentProgress()

    suspend fun getSettings(): AppSettingsEntity = dao.getSettings() ?: AppSettingsEntity()

    suspend fun saveProgress(
        bookId: String,
        chapterId: String,
        chapterIndex: Int,
        positionMs: Long,
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.upsertProgress(
            PlaybackProgressEntity(
                bookId = bookId,
                chapterId = chapterId,
                chapterIndex = chapterIndex,
                positionMs = positionMs.coerceAtLeast(0L),
                updatedAtMs = now,
            )
        )
        val cur = getSettings()
        if (cur.lastBookId != bookId) {
            dao.upsertSettings(cur.copy(lastBookId = bookId))
        }
    }

    suspend fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) =
        withContext(Dispatchers.IO) {
            val updated = transform(getSettings())
            dao.upsertSettings(updated)
        }

    suspend fun scanLibrary(overrideTreeUri: Uri? = null, displayName: String? = null): ScanSummary =
        withContext(Dispatchers.IO) {
            val currentSettings = getSettings()
            val effectiveUri = overrideTreeUri ?: currentSettings.libraryTreeUri?.let(Uri::parse)
            if (overrideTreeUri != null) {
                dao.upsertSettings(
                    currentSettings.copy(
                        libraryTreeUri = overrideTreeUri.toString(),
                        libraryDisplayName = displayName ?: overrideTreeUri.lastPathSegment.orEmpty(),
                    )
                )
            }

            val scanner = SafBookScanner(context, effectiveUri)
            val outcome = scanner.scanBooks()

            val existingIds = dao.getAllBooks().map { it.bookId }.toSet()
            val existingProgress = dao.getAllProgress().associate {
                it.bookId to PlaybackProgressSnapshot(
                    it.bookId,
                    it.chapterId,
                    it.chapterIndex,
                    it.positionMs,
                    it.updatedAtMs,
                )
            }

            val mergePlan = LibraryMerger.merge(
                existingBookIds = existingIds,
                existingProgress = existingProgress,
                scannedBooks = outcome.books.map { it.spec },
            )

            val preservedEntities = mergePlan.preservedProgress.values.map {
                PlaybackProgressEntity(
                    bookId = it.bookId,
                    chapterId = it.chapterId,
                    chapterIndex = it.chapterIndex,
                    positionMs = it.positionMs,
                    updatedAtMs = it.updatedAtMs,
                )
            }

            dao.applyScannedLibrary(
                books = outcome.books.map { it.book },
                chapters = outcome.books.flatMap { it.chapters },
                bookIdsToDelete = mergePlan.bookIdsToDelete.toList(),
                preservedProgress = preservedEntities,
            )

            ScanSummary(
                bookCount = outcome.books.size,
                chapterCount = outcome.books.sumOf { it.chapters.size },
                warnings = outcome.warnings,
            )
        }
}
