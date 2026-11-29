package com.family.tales.domain

enum class SteeringWheelMode {
    CHAPTER_SKIP,
    SEEK_15_30,
}

object PlaybackConstants {
    const val SEEK_BACK_MS: Long = 15_000L
    const val SEEK_FORWARD_MS: Long = 30_000L
    const val PROGRESS_SAVE_INTERVAL_MS: Long = 5_000L
    val SUPPORTED_SPEEDS: List<Float> = listOf(0.8f, 1.0f, 1.15f, 1.25f)
}
