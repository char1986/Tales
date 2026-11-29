package com.family.tales.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalesDomainTests {

    private val validXiyoujiJson = """
        {
          "schema_version": "1.0",
          "book_id": "xiyouji",
          "title": "西游记（少年畅听版）",
          "author": "吴承恩",
          "category": "中国名著",
          "language": "zh-CN",
          "age_range": "8-12",
          "narrator": "多角色广播剧 (Qwen3-TTS)",
          "cover_file": "cover.jpg",
          "chapters": [
            {
              "index": 1,
              "chapter_id": "ch_001",
              "title": "第1回 石猴出世，漂洋过海拜师父",
              "audio_file": "001_石猴出世，漂洋过海拜师父.mp3",
              "duration_sec": 659,
              "intro_text": "欢迎来到《西游记》的第一集！"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parseValidBookJsonMatchesPipelineContract() {
        val result = BookContractParser.parseAndValidate(validXiyoujiJson)
        assertTrue(result is ContractParseResult.Valid)
        val manifest = (result as ContractParseResult.Valid).manifest
        assertEquals("1.0", manifest.schemaVersion)
        assertEquals("xiyouji", manifest.bookId)
        assertEquals(1, manifest.chapters.size)
        assertEquals(659, manifest.chapters[0].durationSec)
    }

    @Test
    fun parseRejectsWrongSchemaAndNonContiguousChapters() {
        val badJson = """
            {
              "schema_version": "2.0",
              "book_id": "xiyouji",
              "title": "西游记",
              "author": "吴承恩",
              "cover_file": "cover.jpg",
              "chapters": [
                {
                  "index": 2,
                  "chapter_id": "ch_002",
                  "title": "第2回",
                  "audio_file": "002.mp3",
                  "duration_sec": 0
                }
              ]
            }
        """.trimIndent()
        val result = BookContractParser.parseAndValidate(badJson)
        assertTrue(result is ContractParseResult.Invalid)
        val errors = (result as ContractParseResult.Invalid).errors
        assertTrue(errors.any { it.contains("schema_version") })
        assertTrue(errors.any { it.contains("index") })
        assertTrue(errors.any { it.contains("duration_sec") })
    }

    @Test
    fun resumeRewindSubtractsThreeSecondsAndClampsToZero() {
        assertEquals(42_000L, ResumeRewindPolicy.computeResumePositionMs(45_000L))
        assertEquals(0L, ResumeRewindPolicy.computeResumePositionMs(1_500L))
        assertEquals(0L, ResumeRewindPolicy.computeResumePositionMs(0L))
        assertEquals(45_000L, ResumeRewindPolicy.computeResumePositionMs(45_000L, enabled = false))
        assertEquals("10:59", ResumeRewindPolicy.formatDurationSec(659))
        assertEquals("1:01:05", ResumeRewindPolicy.formatDurationSec(3665))
    }

    @Test
    fun sleepTimerFadesSmoothlyInLast15SecondsAndPausesAtZero() {
        var state = SleepTimerStateMachine.start(SleepTimerPreset.MIN_15)
        assertTrue(state.isActive)
        assertEquals(15L * 60_000L, state.remainingMs)
        assertEquals(1.0f, state.volumeMultiplier, 0.001f)

        // Advance to 10s left -> inside 15s fade window
        val tickFade = SleepTimerStateMachine.tick(state, elapsedMs = 15L * 60_000L - 10_000L)
        assertFalse(tickFade.shouldPauseAndReset)
        assertTrue(tickFade.state.isFading)
        assertEquals(10f / 15f, tickFade.state.volumeMultiplier, 0.01f)

        // Advance final 10s -> trigger pause & reset
        val tickEnd = SleepTimerStateMachine.tick(tickFade.state, elapsedMs = 10_000L)
        assertTrue(tickEnd.shouldPauseAndReset)
        assertFalse(tickEnd.state.isActive)
    }

    @Test
    fun sleepTimerEndOfChapterFadesAndStopsOnChapterEnd() {
        val state = SleepTimerStateMachine.start(SleepTimerPreset.END_OF_CHAPTER)
        val fading = SleepTimerStateMachine.tick(state, elapsedMs = 1000L, chapterRemainingMs = 7_500L)
        assertFalse(fading.shouldPauseAndReset)
        assertTrue(fading.state.isFading)
        assertEquals(0.5f, fading.state.volumeMultiplier, 0.01f)

        val ended = SleepTimerStateMachine.tick(fading.state, elapsedMs = 1000L, chapterEnded = true)
        assertTrue(ended.shouldPauseAndReset)
        assertFalse(ended.state.isActive)
    }

    @Test
    fun libraryMergerPreservesProgressAndComputesWeightedRatio() {
        val existingProgress = mapOf(
            "xiyouji" to PlaybackProgressSnapshot("xiyouji", "ch_002", 2, 150_000L, 1000L),
            "deleted_book" to PlaybackProgressSnapshot("deleted_book", "ch_001", 1, 50_000L, 900L),
        )
        val chapters = listOf(
            ChapterDurationInfo("ch_001", 1, 600),
            ChapterDurationInfo("ch_002", 2, 600),
        )
        val plan = LibraryMerger.merge(
            existingBookIds = setOf("xiyouji", "deleted_book"),
            existingProgress = existingProgress,
            scannedBooks = listOf(ScannedBookSpec("xiyouji", chapters)),
        )
        assertEquals(setOf("deleted_book"), plan.bookIdsToDelete)
        assertEquals(150_000L, plan.preservedProgress["xiyouji"]?.positionMs)

        // 600s (ch1) + 150s (ch2) = 750s / 1200s = 0.625
        val ratio = LibraryMerger.computeBookProgressRatio(chapters, plan.preservedProgress["xiyouji"])
        assertEquals(0.625f, ratio, 0.001f)
    }

    @Test
    fun zipImportValidatorBlocksZipSlipAndMergesChaptersIncrementally() {
        assertEquals(null, ZipImportValidator.sanitizeEntryPath("../evil.mp3"))
        assertEquals(null, ZipImportValidator.sanitizeEntryPath("xiyouji/../../evil.mp3"))
        assertEquals(null, ZipImportValidator.sanitizeEntryPath("/etc/passwd"))
        assertEquals(null, ZipImportValidator.sanitizeEntryPath("C:\\Windows\\evil.exe"))
        assertEquals("xiyouji/book.json", ZipImportValidator.sanitizeEntryPath("xiyouji\\book.json"))

        val existing = BookManifestDto(
            schemaVersion = "1.0",
            bookId = "xiyouji",
            title = "西游记",
            author = "吴承恩",
            coverFile = "cover.jpg",
            chapters = listOf(
                ChapterManifestDto(1, "ch_001", "第1回", "001.mp3", 659, "intro1"),
            ),
        )
        val incoming = BookManifestDto(
            schemaVersion = "1.0",
            bookId = "xiyouji",
            title = "西游记（少年畅听版）",
            author = "吴承恩",
            coverFile = "cover.jpg",
            chapters = listOf(
                ChapterManifestDto(2, "ch_002", "第2回", "002.mp3", 520, "intro2"),
            ),
        )
        val merged = ZipImportValidator.mergeManifests(existing, incoming)
        assertEquals(2, merged.chapters.size)
        assertEquals("ch_001", merged.chapters[0].chapterId)
        assertEquals("ch_002", merged.chapters[1].chapterId)
        assertEquals(2, merged.chapters[1].index)
    }

    @Test
    fun appVersionComparatorParsesGithubReleaseAndSemVer() {
        assertTrue(AppVersionComparator.isNewerVersion("0.3.0-m3", "v1.0.0"))
        assertTrue(AppVersionComparator.isNewerVersion("1.0.0", "v1.0.1"))
        assertTrue(AppVersionComparator.isNewerVersion("1.0.9", "v1.1.0"))
        assertFalse(AppVersionComparator.isNewerVersion("1.0.0", "v1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("1.1.0", "v1.0.5"))

        val releaseJson = """
            {
              "tag_name": "v1.1.0",
              "name": "Tales v1.1.0",
              "body": "支持一键导入 .zip 书包",
              "html_url": "https://github.com/char1986/Tales/releases/tag/v1.1.0",
              "assets": [
                {"name": "checksums.txt", "browser_download_url": "https://example.com/c.txt", "size": 100},
                {"name": "Tales-v1.1.0-release.apk", "browser_download_url": "https://example.com/t.apk", "size": 20000000}
              ]
            }
        """.trimIndent()
        val dto = AppVersionComparator.parseReleaseJson(releaseJson)
        val apk = AppVersionComparator.selectApkAsset(dto)
        assertEquals("Tales-v1.1.0-release.apk", apk?.name)
    }
}
