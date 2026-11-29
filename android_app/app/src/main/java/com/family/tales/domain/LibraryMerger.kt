package com.family.tales.domain

data class ChapterDurationInfo(
    val chapterId: String,
    val index: Int,
    val durationSec: Int,
)

data class PlaybackProgressSnapshot(
    val bookId: String,
    val chapterId: String,
    val chapterIndex: Int,
    val positionMs: Long,
    val updatedAtMs: Long,
)

data class ScannedBookSpec(
    val bookId: String,
    val chapters: List<ChapterDurationInfo>,
)

data class LibraryMergePlan(
    val bookIdsToDelete: Set<String>,
    val preservedProgress: Map<String, PlaybackProgressSnapshot>,
)

object LibraryMerger {
    /**
     * Reconcile newly scanned SAF books against existing Room progress:
     * - Deleted books are flagged for removal.
     * - Existing books preserve exact progress if the chapter still exists, clamping position to chapter duration.
     */
    fun merge(
        existingBookIds: Set<String>,
        existingProgress: Map<String, PlaybackProgressSnapshot>,
        scannedBooks: List<ScannedBookSpec>,
    ): LibraryMergePlan {
        val scannedById = scannedBooks.associateBy { it.bookId }
        val toDelete = existingBookIds - scannedById.keys
        val preserved = mutableMapOf<String, PlaybackProgressSnapshot>()

        for ((bookId, spec) in scannedById) {
            val prev = existingProgress[bookId] ?: continue
            val matchedChapter = spec.chapters.firstOrNull { it.chapterId == prev.chapterId }
                ?: spec.chapters.firstOrNull { it.index == prev.chapterIndex }
                ?: continue
            val maxPosMs = matchedChapter.durationSec.coerceAtLeast(1) * 1000L
            preserved[bookId] = prev.copy(
                chapterId = matchedChapter.chapterId,
                chapterIndex = matchedChapter.index,
                positionMs = prev.positionMs.coerceIn(0L, maxPosMs),
            )
        }

        return LibraryMergePlan(
            bookIdsToDelete = toDelete,
            preservedProgress = preserved,
        )
    }

    /**
     * Compute overall book listening progress ratio (0f..1f) weighted by chapter duration.
     */
    fun computeBookProgressRatio(
        chapters: List<ChapterDurationInfo>,
        progress: PlaybackProgressSnapshot?,
    ): Float {
        if (chapters.isEmpty() || progress == null) return 0f
        val sorted = chapters.sortedBy { it.index }
        val totalMs = sorted.sumOf { it.durationSec.coerceAtLeast(1) * 1000L }
        if (totalMs <= 0L) return 0f

        var listenedMs = 0L
        for (ch in sorted) {
            val chMs = ch.durationSec.coerceAtLeast(1) * 1000L
            if (ch.chapterId == progress.chapterId) {
                listenedMs += progress.positionMs.coerceIn(0L, chMs)
                break
            } else if (ch.index < progress.chapterIndex) {
                listenedMs += chMs
            }
        }
        return (listenedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    }
}
