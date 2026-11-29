package com.family.tales.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url") val downloadUrl: String,
    val size: Long = 0L,
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String,
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubAssetDto> = emptyList(),
)

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
)

object AppVersionComparator {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseReleaseJson(rawJson: String): GitHubReleaseDto =
        json.decodeFromString<GitHubReleaseDto>(rawJson)

    fun selectApkAsset(release: GitHubReleaseDto): GitHubAssetDto? {
        val apks = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        return apks.firstOrNull { it.name.contains("release", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    /**
     * Compare SemVer-like strings such as "1.0.0", "v1.0.1", "0.3.0-m3".
     * Returns true strictly when remoteVersion > currentVersion.
     */
    fun isNewerVersion(currentVersion: String, remoteVersion: String): Boolean {
        val cur = parseParts(currentVersion)
        val rem = parseParts(remoteVersion)
        val maxCore = maxOf(cur.core.size, rem.core.size)
        for (i in 0 until maxCore) {
            val c = cur.core.getOrElse(i) { 0 }
            val r = rem.core.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        // Same core numbers: stable release (empty preRelease) > pre-release (e.g. 1.0.0 > 1.0.0-m3)
        if (cur.preRelease.isNotEmpty() && rem.preRelease.isEmpty()) return true
        if (cur.preRelease.isEmpty() && rem.preRelease.isNotEmpty()) return false
        return rem.preRelease > cur.preRelease
    }

    private data class ParsedVer(val core: List<Int>, val preRelease: String)

    private fun parseParts(raw: String): ParsedVer {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val dashIdx = cleaned.indexOf('-')
        val corePart = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val prePart = if (dashIdx >= 0) cleaned.substring(dashIdx + 1) else ""
        val nums = corePart.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        return ParsedVer(nums, prePart)
    }
}
