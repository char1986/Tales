package com.family.tales.data

import android.content.Context
import android.net.Uri
import com.family.tales.domain.BookContractParser
import com.family.tales.domain.BookManifestDto
import com.family.tales.domain.ContractParseResult
import com.family.tales.domain.ZipImportValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.ZipInputStream

data class ZipImportResult(
    val bookId: String,
    val bookTitle: String,
    val importedChapterCount: Int,
    val totalChapterCount: Int,
)

class ZipBookImporter(private val context: Context) {

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun importZip(zipUri: Uri): ZipImportResult = withContext(Dispatchers.IO) {
        val stagingRoot = File(context.cacheDir, "zip_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            extractSafely(zipUri, stagingRoot)
            val sourceBookDir = locateBookDir(stagingRoot)
                ?: throw IllegalArgumentException("压缩包内未找到 book.json，请确认是 Tales 标准书包 .zip")

            val rawManifest = File(sourceBookDir, "book.json").readText(Charsets.UTF_8)
            val parsed = BookContractParser.parseAndValidate(rawManifest)
            if (parsed is ContractParseResult.Invalid) {
                throw IllegalArgumentException("book.json 校验失败：${parsed.errors.joinToString("; ")}")
            }
            val incoming = (parsed as ContractParseResult.Valid).manifest

            // Verify book_id safety & chapter audio files exist in archive
            val safeBookId = ZipImportValidator.sanitizeEntryPath(incoming.bookId)
                ?: throw IllegalArgumentException("非法的 book_id: ${incoming.bookId}")
            if (safeBookId.contains('/')) {
                throw IllegalArgumentException("book_id 不能包含路径分隔符: ${incoming.bookId}")
            }

            for (ch in incoming.chapters) {
                val safeAudio = ZipImportValidator.sanitizeEntryPath(ch.audioFile)
                    ?: throw IllegalArgumentException("非法音频文件名: ${ch.audioFile}")
                val audioFile = File(sourceBookDir, safeAudio)
                if (!audioFile.exists() || audioFile.length() == 0L) {
                    throw IllegalArgumentException("书包缺少章节音频文件：${ch.audioFile}")
                }
            }

            val booksRoot = context.getExternalFilesDir("Books")
                ?: throw IllegalStateException("无法访问应用外部存储 Books 目录")
            val targetBookDir = File(booksRoot, safeBookId).apply { mkdirs() }

            // Check if this book_id already exists locally for incremental chapter merge
            val existingManifest: BookManifestDto? = File(targetBookDir, "book.json")
                .takeIf { it.exists() }
                ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
                ?.let { BookContractParser.parseAndValidate(it) }
                ?.let { (it as? ContractParseResult.Valid)?.manifest }

            val merged = ZipImportValidator.mergeManifests(existingManifest, incoming)

            // Copy cover and chapter MP3s atomically into targetBookDir
            val safeCover = ZipImportValidator.sanitizeEntryPath(incoming.coverFile)
            if (safeCover != null) {
                val srcCover = File(sourceBookDir, safeCover)
                if (srcCover.exists()) {
                    copyFileAtomic(srcCover, File(targetBookDir, srcCover.name))
                }
            }
            for (ch in incoming.chapters) {
                val srcAudio = File(sourceBookDir, ch.audioFile)
                copyFileAtomic(srcAudio, File(targetBookDir, ch.audioFile))
            }

            // Write merged book.json atomically
            val mergedJson = prettyJson.encodeToString(merged)
            val tmpManifest = File(targetBookDir, "book.json.tmp")
            tmpManifest.writeText(mergedJson, Charsets.UTF_8)
            val finalManifest = File(targetBookDir, "book.json")
            if (finalManifest.exists()) finalManifest.delete()
            if (!tmpManifest.renameTo(finalManifest)) {
                tmpManifest.copyTo(finalManifest, overwrite = true)
                tmpManifest.delete()
            }

            ZipImportResult(
                bookId = merged.bookId,
                bookTitle = merged.title,
                importedChapterCount = incoming.chapters.size,
                totalChapterCount = merged.chapters.size,
            )
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    private fun extractSafely(zipUri: Uri, stagingRoot: File) {
        val canonicalRoot = stagingRoot.canonicalPath + File.separator
        var totalBytes = 0L
        val maxTotalBytes = 2L * 1024L * 1024L * 1024L // 2 GB safety cap

        val inputStream = context.contentResolver.openInputStream(zipUri)
            ?: throw IllegalArgumentException("无法打开选中的 .zip 文件")

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            val buffer = ByteArray(16 * 1024)
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val safeRel = ZipImportValidator.sanitizeEntryPath(entry.name)
                        ?: throw SecurityException("检测到不安全的压缩包路径（防 Zip Slip 拦截）：${entry.name}")
                    val outFile = File(stagingRoot, safeRel)
                    if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("压缩包路径越界拦截：${entry.name}")
                    }
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > maxTotalBytes) {
                                throw IllegalArgumentException("压缩包解压体积超过 2GB 安全上限")
                            }
                            fos.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun locateBookDir(stagingRoot: File): File? {
        if (File(stagingRoot, "book.json").exists()) return stagingRoot
        val subdirs = stagingRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith("__MACOSX") }.orEmpty()
        for (sub in subdirs) {
            if (File(sub, "book.json").exists()) return sub
            // Support Books/<book_id>/book.json nested layout too
            val nested = sub.listFiles()?.firstOrNull { it.isDirectory && File(it, "book.json").exists() }
            if (nested != null) return nested
        }
        return null
    }

    private fun copyFileAtomic(src: File, dst: File) {
        dst.parentFile?.mkdirs()
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        src.inputStream().use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (dst.exists()) dst.delete()
        if (!tmp.renameTo(dst)) {
            tmp.copyTo(dst, overwrite = true)
            tmp.delete()
        }
    }
}
