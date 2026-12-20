package com.sabr.livelyrics

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

data class TrackInfo(
    val title: String,
    val artist: String,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = true,
    val updatedAtElapsedMs: Long = 0L
)
