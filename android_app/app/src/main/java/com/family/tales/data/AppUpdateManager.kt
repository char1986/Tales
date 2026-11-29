package com.family.tales.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.family.tales.BuildConfig
import com.family.tales.domain.AppUpdateInfo
import com.family.tales.domain.AppVersionComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

class AppUpdateManager(
    private val context: Context,
    private val repoOwner: String = "char1986",
    private val repoName: String = "Tales",
) {
    private val latestReleaseApiUrl = "https://api.github.com/repos/$repoOwner/$repoName/releases/latest"

    suspend fun checkForUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(latestReleaseApiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Tales-Android/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("GitHub 返回状态码 $code，请稍后重试")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()

            val release = AppVersionComparator.parseReleaseJson(body)
            val apkAsset = AppVersionComparator.selectApkAsset(release)
                ?: return@withContext UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)

            if (AppVersionComparator.isNewerVersion(BuildConfig.VERSION_NAME, release.tagName)) {
                UpdateCheckResult.UpdateAvailable(
                    AppUpdateInfo(
                        latestVersion = release.tagName,
                        releaseTitle = release.name.ifBlank { release.tagName },
                        releaseNotes = release.body.trim(),
                        releasePageUrl = release.htmlUrl,
                        apkName = apkAsset.name,
                        apkDownloadUrl = apkAsset.downloadUrl,
                        apkSizeBytes = apkAsset.size,
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(BuildConfig.VERSION_NAME)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("检查更新失败：${e.message ?: "网络连接异常"}")
        }
    }

    suspend fun downloadApkAndBuildInstallIntent(
        info: AppUpdateInfo,
        onProgress: (Float) -> Unit,
    ): Intent = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val tmpApk = File(updatesDir, "Tales-update.apk.tmp")
        val finalApk = File(updatesDir, "Tales-update.apk")

        val conn = (URL(info.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Tales-Android/${BuildConfig.VERSION_NAME}")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("APK 下载失败（HTTP $code）")
        }

        val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
        var downloaded = 0L
        conn.inputStream.use { input ->
            tmpApk.outputStream().use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                    downloaded += n
                    if (total > 0L) {
                        onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        }
        conn.disconnect()

        if (finalApk.exists()) finalApk.delete()
        if (!tmpApk.renameTo(finalApk)) {
            tmpApk.copyTo(finalApk, overwrite = true)
            tmpApk.delete()
        }
        onProgress(1f)

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            finalApk,
        )
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
