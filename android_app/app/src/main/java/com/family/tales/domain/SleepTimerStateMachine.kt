package com.family.tales.domain

enum class SleepTimerPreset(val label: String, val durationMs: Long?) {
    OFF("关闭", null),
    MIN_15("15 分钟", 15L * 60_000L),
    MIN_30("30 分钟", 30L * 60_000L),
    MIN_45("45 分钟", 45L * 60_000L),
    END_OF_CHAPTER("播完本章", null),
}

data class SleepTimerState(
    val preset: SleepTimerPreset = SleepTimerPreset.OFF,
    val remainingMs: Long = 0L,
    val volumeMultiplier: Float = 1.0f,
    val isFading: Boolean = false,
) {
    val isActive: Boolean get() = preset != SleepTimerPreset.OFF
}

data class SleepTimerTickResult(
    val state: SleepTimerState,
    val shouldPauseAndReset: Boolean,
)

object SleepTimerStateMachine {
    const val FADE_WINDOW_MS: Long = 15_000L

    fun start(preset: SleepTimerPreset): SleepTimerState = when (preset) {
        SleepTimerPreset.OFF -> SleepTimerState()
        SleepTimerPreset.END_OF_CHAPTER -> SleepTimerState(
            preset = SleepTimerPreset.END_OF_CHAPTER,
            remainingMs = 0L,
            volumeMultiplier = 1.0f,
            isFading = false,
        )
        else -> SleepTimerState(
            preset = preset,
            remainingMs = preset.durationMs ?: 0L,
            volumeMultiplier = 1.0f,
            isFading = false,
        )
    }

    fun computeFadeVolume(remainingMs: Long, fadeWindowMs: Long = FADE_WINDOW_MS): Float {
        if (fadeWindowMs <= 0L) return if (remainingMs <= 0L) 0f else 1f
        if (remainingMs >= fadeWindowMs) return 1.0f
        if (remainingMs <= 0L) return 0.0f
        return (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Advance countdown timer or chapter-end fade logic.
     * In END_OF_CHAPTER mode, pass current chapter remaining duration so the last 15s smoothly fade out.
     */
    fun tick(
        current: SleepTimerState,
        elapsedMs: Long,
        chapterRemainingMs: Long = Long.MAX_VALUE,
        chapterEnded: Boolean = false,
    ): SleepTimerTickResult {
        if (!current.isActive) {
            return SleepTimerTickResult(current, shouldPauseAndReset = false)
        }

        if (current.preset == SleepTimerPreset.END_OF_CHAPTER) {
            if (chapterEnded) {
                return SleepTimerTickResult(SleepTimerState(), shouldPauseAndReset = true)
            }
            val safeRem = chapterRemainingMs.coerceAtLeast(0L)
            val vol = computeFadeVolume(safeRem)
            return SleepTimerTickResult(
                state = current.copy(
                    remainingMs = safeRem,
                    volumeMultiplier = vol,
                    isFading = safeRem in 1L..FADE_WINDOW_MS,
                ),
                shouldPauseAndReset = false,
            )
        }

        val nextRemaining = (current.remainingMs - elapsedMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        if (nextRemaining == 0L) {
            return SleepTimerTickResult(
                state = SleepTimerState(),
                shouldPauseAndReset = true,
            )
        }
        val vol = computeFadeVolume(nextRemaining)
        return SleepTimerTickResult(
            state = current.copy(
                remainingMs = nextRemaining,
                volumeMultiplier = vol,
                isFading = nextRemaining <= FADE_WINDOW_MS,
            ),
            shouldPauseAndReset = false,
        )
    }
}
