package com.family.tales.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SUPPORTED_SCHEMA_VERSION = "1.0"

@Serializable
data class BookManifestDto(
    @SerialName("schema_version") val schemaVersion: String,
    @SerialName("book_id") val bookId: String,
    val title: String,
    val author: String,
    val category: String = "",
    val language: String = "zh-CN",
    @SerialName("age_range") val ageRange: String = "8-12",
    val narrator: String = "",
    @SerialName("cover_file") val coverFile: String = "cover.jpg",
    val chapters: List<ChapterManifestDto> = emptyList(),
)

@Serializable
data class ChapterManifestDto(
    val index: Int,
    @SerialName("chapter_id") val chapterId: String,
    val title: String,
    @SerialName("audio_file") val audioFile: String,
    @SerialName("duration_sec") val durationSec: Int,
    @SerialName("intro_text") val introText: String = "",
)

sealed interface ContractParseResult {
    data class Valid(val manifest: BookManifestDto) : ContractParseResult
    data class Invalid(val errors: List<String>) : ContractParseResult
}

object BookContractParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseAndValidate(rawJson: String): ContractParseResult {
        val manifest = try {
            json.decodeFromString<BookManifestDto>(rawJson)
        } catch (e: Exception) {
            return ContractParseResult.Invalid(listOf("book.json 解析失败: ${e.message ?: "格式错误"}"))
        }

        val errors = mutableListOf<String>()
        if (manifest.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            errors += "不支持的 schema_version: ${manifest.schemaVersion}"
        }
        if (manifest.bookId.isBlank()) errors += "book_id 不能为空"
        if (manifest.title.isBlank()) errors += "title 不能为空"
        if (manifest.author.isBlank()) errors += "author 不能为空"
        if (manifest.coverFile.isBlank()) errors += "cover_file 不能为空"
        if (manifest.chapters.isEmpty()) {
            errors += "chapters 不能为空"
        } else {
            val seenIds = mutableSetOf<String>()
            manifest.chapters.forEachIndexed { pos, ch ->
                val expectedIdx = pos + 1
                if (ch.index != expectedIdx) {
                    errors += "chapters[$pos].index 期望 $expectedIdx，实际 ${ch.index}"
                }
                if (ch.chapterId.isBlank()) {
                    errors += "chapters[$pos].chapter_id 不能为空"
                } else if (!seenIds.add(ch.chapterId)) {
                    errors += "重复的 chapter_id: ${ch.chapterId}"
                }
                if (ch.title.isBlank()) errors += "chapters[$pos].title 不能为空"
                if (ch.audioFile.isBlank()) errors += "chapters[$pos].audio_file 不能为空"
                if (ch.durationSec <= 0) errors += "chapters[$pos].duration_sec 必须 > 0"
            }
        }

        return if (errors.isEmpty()) {
            ContractParseResult.Valid(manifest)
        } else {
            ContractParseResult.Invalid(errors)
        }
    }
}
