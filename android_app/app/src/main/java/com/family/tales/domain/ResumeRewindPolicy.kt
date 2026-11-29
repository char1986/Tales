package com.family.tales.domain

object ResumeRewindPolicy {
    const val DEFAULT_REWIND_MS: Long = 3_000L

    /**
     * Rewind slightly when resuming after pause so navigation voice or distractions
     * never cause a child to miss the previous sentence.
     */
    fun computeResumePositionMs(
        savedPositionMs: Long,
        rewindMs: Long = DEFAULT_REWIND_MS,
        enabled: Boolean = true,
    ): Long {
        val safePos = savedPositionMs.coerceAtLeast(0L)
        if (!enabled || safePos == 0L) return safePos
        return (safePos - rewindMs.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    fun formatDurationMs(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L)) / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun formatDurationSec(durationSec: Int): String = formatDurationMs(durationSec.coerceAtLeast(0) * 1000L)
}
