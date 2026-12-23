package com.lumina.player.data

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: String = id,
)

data class Session(
    val ids: List<String>,
    val index: Int,
    val positionMs: Long,
    val source: String,
    val shuffle: Boolean,
    val original: List<String>,
)

data class PlayerUiState(
    val ready: Boolean = false,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = 0,
    val speed: Float = 1f,
    val source: String = "",
    val sleepEndsAtMs: Long = 0L,
) {
    val current: Track? get() = queue.getOrNull(index)
}
