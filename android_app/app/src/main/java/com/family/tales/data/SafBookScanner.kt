package com.family.tales.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.family.tales.domain.BookContractParser
import com.family.tales.domain.ChapterDurationInfo
import com.family.tales.domain.ContractParseResult
import com.family.tales.domain.ScannedBookSpec
import java.io.File

data class ScannedBookPayload(
    val book: BookEntity,
    val chapters: List<ChapterEntity>,
    val spec: ScannedBookSpec,
)

data class LibraryScanOutcome(
    val books: List<ScannedBookPayload>,
    val warnings: List<String>,
)

/**
 * Abstraction for book sources (M3 uses local SAF Books/; future versions can add Audiobookshelf LAN).
 */
interface BookSource {
    suspend fun scanBooks(): LibraryScanOutcome
}

class SafBookScanner(
    private val context: Context,
    private val treeUri: Uri?,
) : BookSource {

    override suspend fun scanBooks(): LibraryScanOutcome {
        val books = mutableListOf<ScannedBookPayload>()
        val warnings = mutableListOf<String>()

        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.exists() || !root.isDirectory) {
                warnings += "无法读取已授权的书库目录，请重新选择 Books 文件夹"
            } else {
                // Support selecting either Books/ parent OR a single book folder directly
                val candidateDirs = if (root.findFile("book.json") != null) {
                    listOf(root)
                } else {
                    root.listFiles().filter { it.isDirectory }
                }
                for (dir in candidateDirs) {
                    parseSafBookDir(dir, books, warnings)
                }
            }
        }

        // Also scan app-private external Books/ folder if present (handy for ADB push / direct file copy)
        val localBooksDir = context.getExternalFilesDir("Books")
        if (localBooksDir != null && localBooksDir.exists()) {
            val seenIds = books.map { it.book.bookId }.toMutableSet()
            val candidateDirs = if (File(localBooksDir, "book.json").exists()) {
                listOf(localBooksDir)
            } else {
                localBooksDir.listFiles()?.filter { it.isDirectory }.orEmpty()
            }
            for (dir in candidateDirs) {
                parseLocalFileBookDir(dir, seenIds, books, warnings)
            }
        }

        return LibraryScanOutcome(books = books, warnings = warnings)
    }

    private fun parseSafBookDir(
        dir: DocumentFile,
        outBooks: MutableList<ScannedBookPayload>,
        warnings: MutableList<String>,
    ) {
        val manifestFile = dir.findFile("book.json") ?: return
        val rawJson = try {
            context.contentResolver.openInputStream(manifestFile.uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }
        } catch (e: Exception) {
            warnings += "${dir.name}: 无法读取 book.json (${e.message})"
            null
        } ?: return

        val parsed = BookContractParser.parseAndValidate(rawJson)
        if (parsed is ContractParseResult.Invalid) {
            warnings += "${dir.name}: ${parsed.errors.joinToString("; ")}"
            return
        }
        val manifest = (parsed as ContractParseResult.Valid).manifest

        // Cache cover.jpg locally for instant UI rendering and Bluetooth CoverContentProvider
        val cachedCover = CoverContentProvider.coverFileForBook(context.filesDir, manifest.bookId)
        val coverDoc = dir.findFile(manifest.coverFile)
        if (coverDoc != null) {
            copyUriToFileAtomic(coverDoc.uri, cachedCover)
        }

        val chapterEntities = mutableListOf<ChapterEntity>()
        val durationSpecs = mutableListOf<ChapterDurationInfo>()
        for (ch in manifest.chapters) {
            val audioDoc = dir.findFile(ch.audioFile)
            if (audioDoc == null) {
                warnings += "${manifest.title}: 缺少音频 ${ch.audioFile}"
                continue
            }
            chapterEntities += ChapterEntity(
                bookId = manifest.bookId,
                chapterId = ch.chapterId,
                index = ch.index,
                title = ch.title,
                audioUri = audioDoc.uri.toString(),
                durationSec = ch.durationSec,
                introText = ch.introText,
            )
            durationSpecs += ChapterDurationInfo(ch.chapterId, ch.index, ch.durationSec)
        }

        if (chapterEntities.isEmpty()) {
            warnings += "${manifest.title}: 未找到可播放章节音频"
            return
        }

        outBooks += ScannedBookPayload(
            book = BookEntity(
                bookId = manifest.bookId,
                title = manifest.title,
                author = manifest.author,
                category = manifest.category,
                language = manifest.language,
                ageRange = manifest.ageRange,
                narrator = manifest.narrator,
                coverCachePath = if (cachedCover.exists()) cachedCover.absolutePath else "",
                chapterCount = chapterEntities.size,
                totalDurationSec = chapterEntities.sumOf { it.durationSec },
            ),
            chapters = chapterEntities,
            spec = ScannedBookSpec(manifest.bookId, durationSpecs),
        )
    }

    private fun parseLocalFileBookDir(
        dir: File,
        seenIds: MutableSet<String>,
        outBooks: MutableList<ScannedBookPayload>,
        warnings: MutableList<String>,
    ) {
        val manifestFile = File(dir, "book.json")
        if (!manifestFile.exists()) return
        val rawJson = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrNull() ?: return
        val parsed = BookContractParser.parseAndValidate(rawJson)
        if (parsed is ContractParseResult.Invalid) {
            warnings += "${dir.name}: ${parsed.errors.joinToString("; ")}"
            return
        }
        val manifest = (parsed as ContractParseResult.Valid).manifest
        if (!seenIds.add(manifest.bookId)) return

        val cachedCover = CoverContentProvider.coverFileForBook(context.filesDir, manifest.bookId)
        val localCover = File(dir, manifest.coverFile)
        if (localCover.exists()) {
            val tmp = File(cachedCover.parentFile, "${cachedCover.name}.tmp")
            localCover.copyTo(tmp, overwrite = true)
            tmp.renameTo(cachedCover)
        }

        val chapterEntities = mutableListOf<ChapterEntity>()
        val durationSpecs = mutableListOf<ChapterDurationInfo>()
        for (ch in manifest.chapters) {
            val audioFile = File(dir, ch.audioFile)
            if (!audioFile.exists()) continue
            chapterEntities += ChapterEntity(
                bookId = manifest.bookId,
                chapterId = ch.chapterId,
                index = ch.index,
                title = ch.title,
                audioUri = Uri.fromFile(audioFile).toString(),
                durationSec = ch.durationSec,
                introText = ch.introText,
            )
            durationSpecs += ChapterDurationInfo(ch.chapterId, ch.index, ch.durationSec)
        }
        if (chapterEntities.isEmpty()) return

        outBooks += ScannedBookPayload(
            book = BookEntity(
                bookId = manifest.bookId,
                title = manifest.title,
                author = manifest.author,
                category = manifest.category,
                language = manifest.language,
                ageRange = manifest.ageRange,
                narrator = manifest.narrator,
                coverCachePath = if (cachedCover.exists()) cachedCover.absolutePath else "",
                chapterCount = chapterEntities.size,
                totalDurationSec = chapterEntities.sumOf { it.durationSec },
            ),
            chapters = chapterEntities,
            spec = ScannedBookSpec(manifest.bookId, durationSpecs),
        )
    }

    private fun copyUriToFileAtomic(sourceUri: Uri, target: File) {
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (tmp.exists() && tmp.length() > 0) {
                tmp.renameTo(target)
            }
        }
    }
}
