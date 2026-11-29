package com.family.tales.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.family.tales.MainActivity
import com.family.tales.TalesApplication
import com.family.tales.data.BookEntity
import com.family.tales.data.ChapterEntity
import com.family.tales.data.CoverContentProvider
import com.family.tales.data.TalesRepository
import com.family.tales.domain.PlaybackConstants
import com.family.tales.domain.ResumeRewindPolicy
import com.family.tales.domain.SleepTimerPreset
import com.family.tales.domain.SleepTimerState
import com.family.tales.domain.SleepTimerStateMachine
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Shared process-local controller bridge for Sleep Timer & live runtime flags between UI and Service.
 */
object TalesPlayerRuntime {
    const val EXTRA_BOOK_ID = "tales_book_id"
    const val EXTRA_CHAPTER_ID = "tales_chapter_id"
    const val EXTRA_CHAPTER_INDEX = "tales_chapter_index"

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    @Volatile
    var rewindOnResumeEnabled: Boolean = true

    @Volatile
    var steeringWheelSeekMode: Boolean = false

    fun setSleepTimer(preset: SleepTimerPreset) {
        _sleepTimerState.value = SleepTimerStateMachine.start(preset)
    }

    internal fun updateSleepTimerState(state: SleepTimerState) {
        _sleepTimerState.value = state
    }

    fun buildChapterMediaItem(book: BookEntity, chapter: ChapterEntity): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_BOOK_ID, book.bookId)
            putString(EXTRA_CHAPTER_ID, chapter.chapterId)
            putInt(EXTRA_CHAPTER_INDEX, chapter.index)
        }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(chapter.title)
            .setAlbumTitle(book.title)
            .setArtist(book.narrator.ifBlank { book.author })
            .setMediaType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK)
            .setExtras(extras)

        if (book.coverCachePath.isNotBlank()) {
            metadataBuilder.setArtworkUri(CoverContentProvider.buildCoverUri(book.bookId))
        }

        return MediaItem.Builder()
            .setMediaId("${book.bookId}:${chapter.chapterId}")
            .setUri(Uri.parse(chapter.audioUri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }
}

@OptIn(UnstableApi::class)
private class TalesForwardingPlayer(
    private val delegate: ExoPlayer,
) : ForwardingPlayer(delegate) {

    @Volatile
    private var pausedAtPositionMs: Long? = null

    fun markPausedIfNeeded() {
        val pos = delegate.currentPosition
        if (pos > 0L) {
            pausedAtPositionMs = pos
        }
    }

    override fun play() {
        val savedPausePos = pausedAtPositionMs
        if (savedPausePos != null && !delegate.isPlaying && TalesPlayerRuntime.rewindOnResumeEnabled) {
            val rewound = ResumeRewindPolicy.computeResumePositionMs(
                savedPositionMs = savedPausePos,
                enabled = true,
            )
            delegate.seekTo(rewound)
        }
        pausedAtPositionMs = null
        super.play()
    }

    override fun pause() {
        markPausedIfNeeded()
        super.pause()
    }

    override fun seekToNext() {
        if (TalesPlayerRuntime.steeringWheelSeekMode) {
            delegate.seekTo((delegate.currentPosition + PlaybackConstants.SEEK_FORWARD_MS).coerceAtLeast(0L))
        } else {
            super.seekToNext()
        }
    }

    override fun seekToPrevious() {
        if (TalesPlayerRuntime.steeringWheelSeekMode) {
            delegate.seekTo((delegate.currentPosition - PlaybackConstants.SEEK_BACK_MS).coerceAtLeast(0L))
        } else {
            super.seekToPrevious()
        }
    }

    override fun seekToNextMediaItem() {
        if (TalesPlayerRuntime.steeringWheelSeekMode) {
            delegate.seekTo((delegate.currentPosition + PlaybackConstants.SEEK_FORWARD_MS).coerceAtLeast(0L))
        } else {
            super.seekToNextMediaItem()
        }
    }

    override fun seekToPreviousMediaItem() {
        if (TalesPlayerRuntime.steeringWheelSeekMode) {
            delegate.seekTo((delegate.currentPosition - PlaybackConstants.SEEK_BACK_MS).coerceAtLeast(0L))
        } else {
            super.seekToPreviousMediaItem()
        }
    }
}

@OptIn(UnstableApi::class)
class TalesPlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: TalesRepository
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var forwardingPlayer: TalesForwardingPlayer
    private var mediaSession: MediaSession? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        repository = (application as TalesApplication).repository

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(PlaybackConstants.SEEK_BACK_MS)
            .setSeekForwardIncrementMs(PlaybackConstants.SEEK_FORWARD_MS)
            .build()

        forwardingPlayer = TalesForwardingPlayer(exoPlayer)

        val sessionIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(sessionIntent)
            .setCallback(TalesSessionCallback())
            .build()

        // Observe settings to keep runtime toggles & playback speed live
        serviceScope.launch {
            repository.settingsFlow.collect { settings ->
                TalesPlayerRuntime.rewindOnResumeEnabled = settings.rewindOnResume
                TalesPlayerRuntime.steeringWheelSeekMode = settings.steeringWheelSeekMode
                if (exoPlayer.playbackParameters.speed != settings.playbackSpeed) {
                    exoPlayer.setPlaybackSpeed(settings.playbackSpeed)
                }
            }
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    forwardingPlayer.markPausedIfNeeded()
                    persistCurrentPosition()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    TalesPlayerRuntime.sleepTimerState.value.preset == SleepTimerPreset.END_OF_CHAPTER
                ) {
                    // Chapter ended while "End of Chapter" sleep timer active -> stop gracefully
                    exoPlayer.pause()
                    exoPlayer.volume = 1.0f
                    TalesPlayerRuntime.updateSleepTimerState(SleepTimerState())
                }
                persistCurrentPosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    if (TalesPlayerRuntime.sleepTimerState.value.isActive) {
                        exoPlayer.volume = 1.0f
                        TalesPlayerRuntime.updateSleepTimerState(SleepTimerState())
                    }
                    persistCurrentPosition()
                }
            }
        })

        startProgressSaverLoop()
        startSleepTimerLoop()
    }

    private fun startProgressSaverLoop() {
        progressJob?.cancel()
        progressJob = serviceScope.launch {
            while (isActive) {
                delay(PlaybackConstants.PROGRESS_SAVE_INTERVAL_MS)
                if (exoPlayer.isPlaying) {
                    persistCurrentPosition()
                }
            }
        }
    }

    private fun startSleepTimerLoop() {
        sleepTimerJob?.cancel()
        sleepTimerJob = serviceScope.launch {
            val tickMs = 500L
            while (isActive) {
                delay(tickMs)
                val current = TalesPlayerRuntime.sleepTimerState.value
                if (!current.isActive) {
                    if (exoPlayer.volume < 0.99f) {
                        exoPlayer.volume = 1.0f
                    }
                    continue
                }
                if (!exoPlayer.isPlaying) continue

                val duration = exoPlayer.duration
                val chapterRemaining = if (duration > 0L) {
                    (duration - exoPlayer.currentPosition).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }

                val result = SleepTimerStateMachine.tick(
                    current = current,
                    elapsedMs = tickMs,
                    chapterRemainingMs = chapterRemaining,
                    chapterEnded = false,
                )
                TalesPlayerRuntime.updateSleepTimerState(result.state)

                if (result.shouldPauseAndReset) {
                    exoPlayer.volume = 0.0f
                    exoPlayer.pause()
                    persistCurrentPosition()
                    exoPlayer.volume = 1.0f
                } else {
                    exoPlayer.volume = result.state.volumeMultiplier
                }
            }
        }
    }

    private fun persistCurrentPosition() {
        val item = exoPlayer.currentMediaItem ?: return
        val extras = item.mediaMetadata.extras ?: return
        val bookId = extras.getString(TalesPlayerRuntime.EXTRA_BOOK_ID) ?: return
        val chapterId = extras.getString(TalesPlayerRuntime.EXTRA_CHAPTER_ID) ?: return
        val chapterIndex = extras.getInt(TalesPlayerRuntime.EXTRA_CHAPTER_INDEX, 1)
        val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        serviceScope.launch {
            repository.saveProgress(bookId, chapterId, chapterIndex, posMs)
        }
    }

    private inner class TalesSessionCallback : MediaSession.Callback {
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            serviceScope.future {
                val recent = repository.getMostRecentProgress()
                    ?: return@future MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                val book = repository.getBook(recent.bookId)
                    ?: return@future MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                val chapters = repository.getChapters(book.bookId)
                if (chapters.isEmpty()) {
                    return@future MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
                }
                val items = chapters.map { TalesPlayerRuntime.buildChapterMediaItem(book, it) }
                val startIndex = chapters.indexOfFirst { it.chapterId == recent.chapterId }.coerceAtLeast(0)
                val settings = repository.getSettings()
                val startPos = ResumeRewindPolicy.computeResumePositionMs(
                    savedPositionMs = recent.positionMs,
                    enabled = settings.rewindOnResume,
                )
                MediaSession.MediaItemsWithStartPosition(items, startIndex, startPos)
            }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistCurrentPosition()
        if (!exoPlayer.playWhenReady || exoPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        persistCurrentPosition()
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
