package com.family.tales.domain

object ZipImportValidator {
    /**
     * Validate and normalize a ZIP entry path to prevent Zip Slip path traversal attacks.
     * Returns null if the entry is unsafe, absolute, or points outside target root.
     */
    fun sanitizeEntryPath(rawEntryName: String): String? {
        if (rawEntryName.isBlank() || rawEntryName.contains('\u0000')) return null
        val normalized = rawEntryName.replace('\\', '/').trim()
        if (normalized.startsWith("/") || normalized.startsWith("~")) return null
        if (normalized.length >= 2 && normalized[1] == ':') return null // Windows drive prefix like C:

        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        for (seg in segments) {
            if (seg == "." || seg == "..") return null
        }
        return segments.joinToString("/")
    }

    /**
     * Incrementally merge an incoming book.json into an existing local book.json for the same book_id:
     * - Existing chapters not present in incoming are retained.
     * - Incoming chapters overwrite matching chapter_id entries.
     * - Final chapter list is sorted by original index and re-indexed contiguously (1..N).
     */
    fun mergeManifests(existing: BookManifestDto?, incoming: BookManifestDto): BookManifestDto {
        if (existing == null || existing.bookId != incoming.bookId) {
            val sortedIncoming = incoming.chapters
                .sortedBy { it.index }
                .mapIndexed { pos, ch -> ch.copy(index = pos + 1) }
            return incoming.copy(chapters = sortedIncoming)
        }

        val byChapterId = LinkedHashMap<String, ChapterManifestDto>()
        for (ch in existing.chapters) {
            byChapterId[ch.chapterId] = ch
        }
        for (ch in incoming.chapters) {
            byChapterId[ch.chapterId] = ch
        }

        val mergedChapters = byChapterId.values
            .sortedWith(compareBy<ChapterManifestDto> { it.index }.thenBy { it.chapterId })
            .mapIndexed { pos, ch -> ch.copy(index = pos + 1) }

        return incoming.copy(
            schemaVersion = SUPPORTED_SCHEMA_VERSION,
            coverFile = incoming.coverFile.ifBlank { existing.coverFile },
            chapters = mergedChapters,
        )
    }
}
