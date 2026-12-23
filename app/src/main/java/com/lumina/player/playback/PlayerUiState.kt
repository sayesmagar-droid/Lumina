package com.lumina.player.playback

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import com.lumina.player.data.Track

/**
 * A snapshot of everything the screens need to know about playback.
 * The queue is stored in PLAYBACK ORDER: the song after [index] is always what plays next,
 * and the song before it is always what "previous" goes back to. (Shuffle simply re-orders the queue.)
 * That is what keeps swipes, buttons, the queue list and the player perfectly in sync.
 */
@Immutable
data class PlayerUiState(
    /** True once the player connection is up and the last session has been restored. */
    val ready: Boolean = false,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    /** What the Play/Pause button should show (the user's intent). */
    val playWhenReady: Boolean = false,
    /** True while sound is actually coming out. */
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    /** e.g. "Liked songs", an album or playlist name. */
    val source: String = "",
    /** Wall-clock time (ms) when the sleep timer fires, or 0 when it is off. */
    val sleepEndsAtMs: Long = 0L,
) {
    val current: Track? get() = queue.getOrNull(index)

    fun trackAt(i: Int): Track? = queue.getOrNull(i)

    /**
     * Index of the neighbouring song [step] positions away from [from] (usually +1 or -1),
     * or -1 when there is none. With "repeat all" the queue wraps around.
     */
    fun neighborIndex(step: Int, from: Int = index): Int {
        val n = queue.size
        if (n < 2 || from < 0) return -1
        val t = from + step
        return when {
            t in 0 until n -> t
            repeat == Player.REPEAT_MODE_ALL -> ((t % n) + n) % n
            else -> -1
        }
    }
}
