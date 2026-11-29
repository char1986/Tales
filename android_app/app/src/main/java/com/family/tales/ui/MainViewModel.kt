package com.family.tales.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.family.tales.TalesApplication
import com.family.tales.data.AppSettingsEntity
import com.family.tales.data.AppUpdateManager
import com.family.tales.data.BookEntity
import com.family.tales.data.BookShelfItem
import com.family.tales.data.ChapterEntity
import com.family.tales.data.UpdateCheckResult
import com.family.tales.data.ZipBookImporter
import com.family.tales.domain.AppUpdateInfo
import com.family.tales.domain.PlaybackConstants
import com.family.tales.domain.ResumeRewindPolicy
import com.family.tales.domain.SleepTimerPreset
import com.family.tales.domain.SleepTimerState
import com.family.tales.player.TalesPlaybackService
import com.family.tales.player.TalesPlayerRuntime
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NowPlayingUiState(
    val bookId: String = "",
    val chapterId: String = "",
    val chapterIndex: Int = 0,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    val narrator: String = "",
    val coverCachePath: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val currentQueueIndex: Int = 0,
    val queueSize: Int = 0,
) {
    val hasActiveBook: Boolean get() = bookId.isNotBlank() && chapterId.isNotBlank()
    val hasPreviousChapter: Boolean get() = currentQueueIndex > 0
    val hasNextChapter: Boolean get() = queueSize > 0 && currentQueueIndex < queueSize - 1
}

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val availableUpdate: AppUpdateInfo? = null,
    val statusMessage: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as TalesApplication).repository
    private val zipImporter = ZipBookImporter(application)
    private val updateManager = AppUpdateManager(application)

    val bookshelf: StateFlow<List<BookShelfItem>> = repository.bookshelfFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val settings: StateFlow<AppSettingsEntity> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettingsEntity(),
    )

    val sleepTimer: StateFlow<SleepTimerState> = TalesPlayerRuntime.sleepTimerState

    private val _nowPlaying = MutableStateFlow(NowPlayingUiState())
    val nowPlaying: StateFlow<NowPlayingUiState> = _nowPlaying.asStateFlow()

    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage: StateFlow<String?> = _scanMessage.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _updateState = MutableStateFlow(AppUpdateUiState())
    val updateState: StateFlow<AppUpdateUiState> = _updateState.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    init {
        connectMediaController()
        restoreLastPlayedPreview()
        autoScanIfConfigured()
        startPositionPolling()
    }

    fun observeChapters(bookId: String): Flow<List<ChapterEntity>> = repository.observeChapters(bookId)

    private fun connectMediaController() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, TalesPlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching {
                    val ctrl = future.get()
                    controller = ctrl
                    ctrl.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            syncFromController()
                        }

                        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                            syncFromController()
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            syncFromController()
                        }
                    })
                    syncFromController()
                }
            },
            ContextCompat.getMainExecutor(ctx),
        )
    }

    private fun restoreLastPlayedPreview() {
        viewModelScope.launch {
            val recent = repository.getMostRecentProgress() ?: return@launch
            if (controller?.currentMediaItem != null) return@launch
            val book = repository.getBook(recent.bookId) ?: return@launch
            val chapters = repository.getChapters(book.bookId)
            val idx = chapters.indexOfFirst { it.chapterId == recent.chapterId }.coerceAtLeast(0)
            val ch = chapters.getOrNull(idx) ?: return@launch
            val curSettings = repository.getSettings()
            _nowPlaying.value = NowPlayingUiState(
                bookId = book.bookId,
                chapterId = ch.chapterId,
                chapterIndex = ch.index,
                bookTitle = book.title,
                chapterTitle = ch.title,
                narrator = book.narrator,
                coverCachePath = book.coverCachePath,
                isPlaying = false,
                positionMs = recent.positionMs,
                durationMs = ch.durationSec * 1000L,
                playbackSpeed = curSettings.playbackSpeed,
                currentQueueIndex = idx,
                queueSize = chapters.size,
            )
        }
    }

    private fun autoScanIfConfigured() {
        viewModelScope.launch {
            val cur = repository.getSettings()
            if (!cur.libraryTreeUri.isNullOrBlank() || getApplication<Application>().getExternalFilesDir("Books")?.listFiles()?.isNotEmpty() == true) {
                rescanLibrary(silent = true)
            }
        }
    }

    private fun startPositionPolling() {
        viewModelScope.launch {
            while (isActive) {
                delay(500L)
                if (controller != null && controller?.currentMediaItem != null) {
                    syncFromController()
                }
            }
        }
    }

    private fun syncFromController() {
        val ctrl = controller ?: return
        val item = ctrl.currentMediaItem ?: return
        val extras = item.mediaMetadata.extras
        val bookId = extras?.getString(TalesPlayerRuntime.EXTRA_BOOK_ID).orEmpty()
        val chapterId = extras?.getString(TalesPlayerRuntime.EXTRA_CHAPTER_ID).orEmpty()
        val chapterIndex = extras?.getInt(TalesPlayerRuntime.EXTRA_CHAPTER_INDEX, 1) ?: 1

        viewModelScope.launch {
            val existing = _nowPlaying.value
            val coverPath = if (existing.bookId == bookId && existing.coverCachePath.isNotBlank()) {
                existing.coverCachePath
            } else {
                repository.getBook(bookId)?.coverCachePath.orEmpty()
            }
            val dur = ctrl.duration.takeIf { it > 0L }
                ?: existing.durationMs.takeIf { existing.chapterId == chapterId && it > 0L }
                ?: 0L
            _nowPlaying.value = NowPlayingUiState(
                bookId = bookId,
                chapterId = chapterId,
                chapterIndex = chapterIndex,
                bookTitle = item.mediaMetadata.albumTitle?.toString().orEmpty(),
                chapterTitle = item.mediaMetadata.title?.toString().orEmpty(),
                narrator = item.mediaMetadata.artist?.toString().orEmpty(),
                coverCachePath = coverPath,
                isPlaying = ctrl.isPlaying,
                positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                durationMs = dur,
                playbackSpeed = ctrl.playbackParameters.speed,
                currentQueueIndex = ctrl.currentMediaItemIndex,
                queueSize = ctrl.mediaItemCount,
            )
        }
    }

    fun playBook(book: BookEntity, startChapterId: String? = null, resumeSavedPosition: Boolean = true) {
        viewModelScope.launch {
            val chapters = repository.getChapters(book.bookId)
            if (chapters.isEmpty()) return@launch
            val ctrl = controller ?: return@launch

            val saved = repository.getProgress(book.bookId)
            val targetChapterId = startChapterId ?: saved?.chapterId ?: chapters.first().chapterId
            val targetIndex = chapters.indexOfFirst { it.chapterId == targetChapterId }.coerceAtLeast(0)
            val targetChapter = chapters[targetIndex]

            val curSettings = repository.getSettings()
            val startPosMs = if (resumeSavedPosition && saved != null && saved.chapterId == targetChapter.chapterId) {
                ResumeRewindPolicy.computeResumePositionMs(
                    savedPositionMs = saved.positionMs,
                    enabled = curSettings.rewindOnResume,
                )
            } else {
                0L
            }

            val mediaItems = chapters.map { TalesPlayerRuntime.buildChapterMediaItem(book, it) }
            ctrl.setMediaItems(mediaItems, targetIndex, startPosMs)
            ctrl.setPlaybackSpeed(curSettings.playbackSpeed)
            ctrl.prepare()
            ctrl.play()

            repository.saveProgress(book.bookId, targetChapter.chapterId, targetChapter.index, startPosMs)
            syncFromController()
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.currentMediaItem == null) {
            val preview = _nowPlaying.value
            if (preview.hasActiveBook) {
                viewModelScope.launch {
                    val book = repository.getBook(preview.bookId) ?: return@launch
                    playBook(book, startChapterId = preview.chapterId, resumeSavedPosition = true)
                }
            }
            return
        }
        if (ctrl.isPlaying) {
            ctrl.pause()
        } else {
            ctrl.play()
        }
        syncFromController()
    }

    fun seekTo(positionMs: Long) {
        val ctrl = controller ?: return
        if (ctrl.currentMediaItem == null) return
        ctrl.seekTo(positionMs.coerceAtLeast(0L))
        syncFromController()
    }

    fun seekBy(deltaMs: Long) {
        val ctrl = controller ?: return
        if (ctrl.currentMediaItem == null) return
        val maxDur = ctrl.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (ctrl.currentPosition + deltaMs).coerceIn(0L, maxDur)
        ctrl.seekTo(target)
        syncFromController()
    }

    fun skipToPreviousChapter() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        if (idx > 0) {
            ctrl.seekToDefaultPosition(idx - 1)
            syncFromController()
        }
    }

    fun skipToNextChapter() {
        val ctrl = controller ?: return
        val idx = ctrl.currentMediaItemIndex
        if (idx + 1 < ctrl.mediaItemCount) {
            ctrl.seekToDefaultPosition(idx + 1)
            syncFromController()
        }
    }

    fun cyclePlaybackSpeed() {
        val speeds = PlaybackConstants.SUPPORTED_SPEEDS
        val current = settings.value.playbackSpeed
        val idx = speeds.indexOfFirst { kotlin.math.abs(it - current) < 0.02f }
        val next = speeds[(idx + 1) % speeds.size]
        controller?.setPlaybackSpeed(next)
        viewModelScope.launch {
            repository.updateSettings { it.copy(playbackSpeed = next) }
        }
        syncFromController()
    }

    fun setSleepTimer(preset: SleepTimerPreset) {
        TalesPlayerRuntime.setSleepTimer(preset)
    }

    fun onSafFolderPicked(uri: Uri, displayName: String) {
        viewModelScope.launch {
            _isScanning.value = true
            _scanMessage.value = null
            try {
                val summary = repository.scanLibrary(overrideTreeUri = uri, displayName = displayName)
                _scanMessage.value = buildScanBanner(summary.bookCount, summary.chapterCount, summary.warnings)
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun rescanLibrary(silent: Boolean = false) {
        viewModelScope.launch {
            _isScanning.value = true
            if (!silent) _scanMessage.value = null
            try {
                val summary = repository.scanLibrary()
                if (!silent || summary.warnings.isNotEmpty()) {
                    _scanMessage.value = buildScanBanner(summary.bookCount, summary.chapterCount, summary.warnings)
                }
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun dismissScanMessage() {
        _scanMessage.value = null
    }

    fun importZipBook(zipUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            _scanMessage.value = "正在校验并导入 .zip 书包..."
            try {
                val res = zipImporter.importZip(zipUri)
                repository.scanLibrary()
                _scanMessage.value =
                    "导入成功：《${res.bookTitle}》导入 ${res.importedChapterCount} 回（现共 ${res.totalChapterCount} 回，已有进度已保留）"
            } catch (e: Exception) {
                _scanMessage.value = "导入失败：${e.message ?: "压缩包格式有误"}"
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun checkForAppUpdate() {
        if (_updateState.value.isChecking || _updateState.value.isDownloading) return
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(
                isChecking = true,
                statusMessage = "正在查询 GitHub Releases 最新版本...",
            )
            when (val res = updateManager.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _updateState.value = AppUpdateUiState(
                        isChecking = false,
                        availableUpdate = res.info,
                        statusMessage = "发现新版本 ${res.info.latestVersion}！",
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _updateState.value = AppUpdateUiState(
                        isChecking = false,
                        statusMessage = "当前已是最新版本（v${res.currentVersion}）",
                    )
                }
                is UpdateCheckResult.Error -> {
                    _updateState.value = AppUpdateUiState(
                        isChecking = false,
                        statusMessage = res.message,
                    )
                }
            }
        }
    }

    fun downloadAndInstallUpdate(onInstallIntentReady: (Intent) -> Unit) {
        val info = _updateState.value.availableUpdate ?: return
        if (_updateState.value.isDownloading) return
        viewModelScope.launch {
            _updateState.value = _updateState.value.copy(
                isDownloading = true,
                downloadProgress = 0f,
                statusMessage = "正在下载 ${info.apkName}...",
            )
            try {
                val intent = updateManager.downloadApkAndBuildInstallIntent(info) { progress ->
                    _updateState.value = _updateState.value.copy(downloadProgress = progress)
                }
                _updateState.value = _updateState.value.copy(
                    isDownloading = false,
                    downloadProgress = 1f,
                    statusMessage = "下载完成，正在调起系统安装器...",
                )
                onInstallIntentReady(intent)
            } catch (e: Exception) {
                _updateState.value = _updateState.value.copy(
                    isDownloading = false,
                    statusMessage = "下载或安装失败：${e.message ?: "请稍后重试"}",
                )
            }
        }
    }

    fun setRewindOnResume(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(rewindOnResume = enabled) }
        }
    }

    fun setSteeringWheelSeekMode(seekMode: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(steeringWheelSeekMode = seekMode) }
        }
    }

    private fun buildScanBanner(books: Int, chapters: Int, warnings: List<String>): String =
        if (warnings.isEmpty()) {
            "书库已更新：共发现 $books 本书、$chapters 个章节"
        } else {
            "已扫描 $books 本书（$chapters 章），有 ${warnings.size} 条提示：${warnings.first()}"
        }

    override fun onCleared() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }
}
